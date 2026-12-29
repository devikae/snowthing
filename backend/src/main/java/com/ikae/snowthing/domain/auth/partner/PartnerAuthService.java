package com.ikae.snowthing.domain.auth.partner;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import com.ikae.snowthing.domain.auth.app.Pkce;
import com.ikae.snowthing.domain.auth.partner.PartnerAuthorizationStore.IssuedCode;
import com.ikae.snowthing.domain.auth.partner.PartnerAuthorizationStore.PendingRequest;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerConnectionRepository;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerConnectionRepository.ActiveConnection;
import com.ikae.snowthing.domain.auth.partner.repository.PartnerWebhookOutboxRepository;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;

import lombok.RequiredArgsConstructor;

/**
 * 다른 앱(파트너)이 눈팅 계정으로 로그인하는 흐름. OAuth2 인가 코드 + PKCE(S256)이고, 앱 로그인(IKA-148)의 1회용 코드 방식을 따른다.
 *
 * <ol>
 *   <li>파트너 앱이 시스템 브라우저로 {@code /authorize}를 연다. 클라이언트와 반환 주소는 설정 허용 목록에서만 받고, 요청을 Redis에 둔 뒤 동의
 *       화면({@code /partner/authorize?request=})으로 보낸다. 로그인하지 않았으면 동의 화면이 로그인 화면을 거쳐 돌아온다.
 *   <li>회원이 동의하면 동의 기록을 남기고 60초 1회용 코드를 반환 주소로 보낸다.
 *   <li>파트너 서버가 클라이언트 비밀값, 코드, verifier로 {@code /token}을 불러 가명 ID와 닉네임만 받는다. 눈팅 토큰은 주지 않는다.
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class PartnerAuthService {

    /** 파트너 앱에서 쓴 설질 제보를 회원 이름으로 올린다(IKA-234). 이 항목 전에 연결한 회원은 다시 연결해야 한다. */
    public static final String SCOPE_RESORT_REPORT = "resort_report";

    /** 동의 화면이 보여 주는 항목. 바꾸면 동의 화면 문구와 함께 바꾼다. */
    static final String SCOPE = "nickname member_id " + SCOPE_RESORT_REPORT;

    /** IKA-234 전 동의 화면이 보여 주던 항목. 새 항목을 보지 못한 화면(배포 전에 연 탭 등)의 동의는 이것만 남긴다. */
    static final String LEGACY_SCOPE = "nickname member_id";

    public static final String EVENT_MEMBER_DELETED = "MEMBER_DELETED";
    public static final String EVENT_CONNECTION_REVOKED = "CONNECTION_REVOKED";
    static final String REVOKE_USER = "USER";
    static final String REVOKE_WITHDRAWN = "WITHDRAWN";

    /** OAuth state는 그대로 돌려주는 값이다. 줄바꿈이나 주소를 깨는 글자가 들어가지 않게 URL 안전 글자만 받는다. */
    private static final Pattern STATE = Pattern.compile("^[A-Za-z0-9._~-]{8,256}$");

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final PartnerAuthProperties properties;
    private final PartnerAuthorizationStore store;
    private final PartnerConnectionRepository connections;
    private final PartnerWebhookOutboxRepository webhookOutbox;
    private final MemberRepository memberRepository;
    private final PartnerRequestLimiter requestLimiter;
    private final Clock clock;

    /** 클라이언트와 반환 주소를 확인한다. 둘 중 하나라도 틀리면 그 주소로 보내지 않는다(오픈 리다이렉트 금지). */
    public PartnerAuthProperties.Client requireClient(String clientId, String redirectUri) {
        PartnerAuthProperties.Client client =
                properties
                        .client(clientId)
                        .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_CLIENT_INVALID));
        if (!client.allowsRedirect(redirectUri)) {
            throw new CustomException(ErrorCode.PARTNER_REDIRECT_NOT_ALLOWED);
        }
        return client;
    }

    /**
     * 클라이언트와 반환 주소를 이미 확인한 요청의 나머지 값을 검사하고 Redis에 둔다.
     *
     * @return 동의 화면에 넘길 요청 ID
     */
    public String start(
            String clientId,
            String redirectUri,
            String codeChallenge,
            String codeChallengeMethod,
            String state) {
        if (!Pkce.METHOD_S256.equals(codeChallengeMethod)
                || !Pkce.isValidChallenge(codeChallenge)
                || !isValidState(state)) {
            throw new CustomException(ErrorCode.PARTNER_REQUEST_INVALID);
        }
        return store.saveRequest(new PendingRequest(clientId, redirectUri, codeChallenge, state));
    }

    public static boolean isValidState(String state) {
        return state != null && STATE.matcher(state).matches();
    }

    /** 동의 화면에 보일 내용. 요청을 지우지 않는다. */
    public ConsentScreen describe(String requestId, Member member) {
        PendingRequest request = pendingRequest(requestId, false);
        return new ConsentScreen(
                request.clientId(),
                properties.displayName(request.clientId()),
                SCOPE,
                connections.findActiveSubject(member.getId(), request.clientId()).isPresent());
    }

    /** 동의를 남기고 1회용 코드를 붙인 반환 주소를 준다. 요청은 한 번만 쓴다. */
    @Transactional
    public String approve(String requestId, Member sessionMember, String displayedScope) {
        // 탈퇴와 같은 회원 행 잠금을 잡는다. 탈퇴가 먼저면 여기서 탈퇴 상태를 보고 거절하고, 동의가 먼저면 탈퇴가 이 연결까지 끊는다.
        Member member =
                memberRepository
                        .findByIdForUpdate(sessionMember.getId())
                        .orElseThrow(() -> new CustomException(ErrorCode.LOGIN_REQUIRED));
        requireActive(member);
        PendingRequest request = pendingRequest(requestId, true);
        // 동의 화면을 띄운 사이 설정에서 빠진 클라이언트나 주소로는 보내지 않는다.
        requireClient(request.clientId(), request.redirectUri());
        LocalDateTime now = now();
        connections.upsertConsent(
                member.getId(),
                request.clientId(),
                PartnerSubjects.subject(
                        properties.pairwiseSecret(), member.getId(), request.clientId()),
                SCOPE.equals(displayedScope) ? SCOPE : LEGACY_SCOPE,
                now);
        // 다시 연결하면 아직 못 보낸 이전 해제 알림을 취소한다. 늦게 도착해 새 연결을 끊지 않게 한다.
        connections
                .findActiveSubject(member.getId(), request.clientId())
                .ifPresent(subject -> webhookOutbox.supersede(request.clientId(), subject, now));
        String code =
                store.issueCode(request.clientId(), request.codeChallenge(), member.getPublicId());
        return UriComponentsBuilder.fromUriString(request.redirectUri())
                .queryParam("code", code)
                .queryParam("state", request.state())
                .encode()
                .build()
                .toUriString();
    }

    /** 거절하면 요청을 지우고 {@code error=access_denied}로 돌려보낸다. */
    public String deny(String requestId) {
        PendingRequest request = pendingRequest(requestId, true);
        requireClient(request.clientId(), request.redirectUri());
        return errorRedirect(request.redirectUri(), "access_denied", request.state());
    }

    /** OAuth 오류를 반환 주소에 붙인다. 확인한 반환 주소에만 쓴다. */
    public static String errorRedirect(String redirectUri, String error, String state) {
        UriComponentsBuilder builder =
                UriComponentsBuilder.fromUriString(redirectUri).queryParam("error", error);
        if (isValidState(state)) {
            builder.queryParam("state", state);
        }
        return builder.encode().build().toUriString();
    }

    /**
     * 파트너 서버가 코드를 가명 ID와 닉네임으로 바꾼다. 코드를 먼저 꺼내(지워) verifier가 틀려도 같은 코드로 다시 시도할 수 없다. 동의를 끊었거나 탈퇴한
     * 회원의 코드는 받지 않는다.
     */
    @Transactional(readOnly = true)
    public PartnerIdentity exchange(
            String clientId, String clientSecret, String code, String codeVerifier) {
        requireClientSecret(clientId, clientSecret);
        // 클라이언트 전체 한도는 비밀값을 확인한 뒤에 센다. 비밀값 없이 보낸 요청으로 파트너의 한도를 바닥내지 못하게 한다.
        requestLimiter.checkClient(clientId);
        IssuedCode issued =
                store.consumeCode(code)
                        .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_CODE_INVALID));
        if (!issued.clientId().equals(clientId)
                || !Pkce.matches(codeVerifier, issued.codeChallenge())) {
            throw new CustomException(ErrorCode.PARTNER_CODE_INVALID);
        }
        Member member =
                memberRepository
                        .findByPublicId(issued.publicId())
                        .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                        .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_CODE_INVALID));
        ActiveConnection connection =
                connections
                        .findActive(member.getId(), clientId)
                        .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_CODE_INVALID));
        return new PartnerIdentity(
                connection.subject(), member.getNickname(), epochMillis(connection.consentedAt()));
    }

    /** 서버끼리 부르는 요청의 클라이언트 ID와 비밀값을 확인한다. 어느 쪽이 틀렸는지 나누지 않는다. */
    public void requireClientSecret(String clientId, String clientSecret) {
        PartnerAuthProperties.Client client =
                properties
                        .client(clientId)
                        .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_CLIENT_INVALID));
        if (!secretMatches(client.clientSecret(), clientSecret)) {
            throw new CustomException(ErrorCode.PARTNER_CLIENT_INVALID);
        }
    }

    /**
     * 파트너가 회원 대신 쓰는 요청의 회원(IKA-234). 클라이언트를 확인한 뒤에 부른다. 연결 중이고 활성 회원이며 그 항목에 동의했어야 한다.
     *
     * @param item 동의 항목. 예: {@link #SCOPE_RESORT_REPORT}
     */
    @Transactional(readOnly = true)
    public Member requireConnectedMember(String clientId, String subject, String item) {
        if (subject == null || subject.isBlank() || subject.length() > 64) {
            throw new CustomException(ErrorCode.PARTNER_MEMBER_NOT_CONNECTED);
        }
        PartnerConnectionRepository.SubjectConnection connection =
                connections
                        .findActiveBySubject(clientId, subject)
                        .orElseThrow(
                                () -> new CustomException(ErrorCode.PARTNER_MEMBER_NOT_CONNECTED));
        Member member =
                memberRepository
                        .findById(connection.memberId())
                        .filter(found -> found.getStatus() == MemberStatus.ACTIVE)
                        .orElseThrow(
                                () -> new CustomException(ErrorCode.PARTNER_MEMBER_NOT_CONNECTED));
        if (!connection.allows(item)) {
            throw new CustomException(ErrorCode.PARTNER_SCOPE_REQUIRED);
        }
        return member;
    }

    /** 마이페이지의 연결된 앱 목록. */
    @Transactional(readOnly = true)
    public List<ConnectedApp> connectedApps(long memberId) {
        return connections.findActive(memberId).stream()
                .map(
                        connection ->
                                new ConnectedApp(
                                        connection.clientId(),
                                        properties.displayName(connection.clientId()),
                                        connection.consentedAt()))
                .toList();
    }

    /** 마이페이지에서 연결을 끊는다. 파트너에 알림을 보내 파트너도 연결을 끊게 한다. */
    @Transactional
    public void disconnect(long memberId, String clientId) {
        List<ActiveConnection> active =
                connections.lockActive(memberId).stream()
                        .filter(connection -> connection.clientId().equals(clientId))
                        .toList();
        if (active.isEmpty()) {
            throw new CustomException(ErrorCode.PARTNER_CONNECTION_NOT_FOUND);
        }
        revoke(active, REVOKE_USER, EVENT_CONNECTION_REVOKED);
    }

    /** 탈퇴 트랜잭션 안에서 부른다. 연결을 모두 끊고 파트너마다 탈퇴 알림을 쌓는다. */
    @Transactional
    public void revokeAllOnWithdrawal(long memberId) {
        revoke(connections.lockActive(memberId), REVOKE_WITHDRAWN, EVENT_MEMBER_DELETED);
    }

    private void revoke(List<ActiveConnection> active, String reason, String eventType) {
        LocalDateTime now = now();
        for (ActiveConnection connection : active) {
            if (connections.revoke(connection.id(), reason, now) == 0) {
                continue;
            }
            // 알림 주소가 없는 클라이언트(꺼졌거나 설정 전)는 쌓지 않는다. 쌓아 두면 보낼 곳 없이 남는다.
            boolean notify =
                    properties.clients().containsKey(connection.clientId())
                            && properties.clients().get(connection.clientId()).webhookEnabled();
            if (notify) {
                webhookOutbox.insert(
                        UUID.randomUUID().toString(),
                        connection.clientId(),
                        eventType,
                        connection.subject(),
                        connection.consentedAt(),
                        now);
            }
        }
    }

    private PendingRequest pendingRequest(String requestId, boolean consume) {
        return (consume ? store.consumeRequest(requestId) : store.peekRequest(requestId))
                .orElseThrow(() -> new CustomException(ErrorCode.PARTNER_REQUEST_EXPIRED));
    }

    private static void requireActive(Member member) {
        if (member.getStatus() != MemberStatus.ACTIVE) {
            throw new CustomException(ErrorCode.LOGIN_REQUIRED);
        }
    }

    private static boolean secretMatches(String expected, String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(KST)).truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * @param alreadyConnected 이미 동의한 회원이면 true. 화면 문구만 바꾸고 동의는 다시 받는다
     */
    public record ConsentScreen(
            String clientId, String clientName, String scope, boolean alreadyConnected) {}

    /** 동의 시각(KST)을 epoch 밀리초로. 교환 응답과 알림 본문의 connectedAt이 같은 값이 되게 한 곳에서 바꾼다. */
    public static long epochMillis(LocalDateTime kst) {
        return kst.atZone(KST).toInstant().toEpochMilli();
    }

    /**
     * @param connectedAt 이 연결의 동의 시각(epoch 밀리초). 다시 연결하면 커진다. 파트너는 이보다 오래된 해제 알림을 무시한다
     */
    public record PartnerIdentity(String snowthingUserId, String nickname, long connectedAt) {}

    public record ConnectedApp(String clientId, String name, LocalDateTime connectedAt) {}
}
