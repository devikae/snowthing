package com.ikae.snowthing.domain.operation.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ikae.snowthing.domain.admin.log.AdminActionLogger;
import com.ikae.snowthing.domain.admin.log.AdminActionType;
import com.ikae.snowthing.domain.admin.log.AdminTargetType;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Resort;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.member.repository.ResortRepository;
import com.ikae.snowthing.domain.operation.dto.FacilityOperationItem;
import com.ikae.snowthing.domain.operation.dto.ResortOperationBoardResponse;
import com.ikae.snowthing.domain.operation.dto.ResortOperationResponse;
import com.ikae.snowthing.domain.operation.dto.ResortOperationUpdateRequest;
import com.ikae.snowthing.domain.operation.entity.FacilityOperation;
import com.ikae.snowthing.domain.operation.entity.FacilityOperationHistory;
import com.ikae.snowthing.domain.operation.entity.FacilityType;
import com.ikae.snowthing.domain.operation.entity.Lift;
import com.ikae.snowthing.domain.operation.repository.FacilityOperationHistoryRepository;
import com.ikae.snowthing.domain.operation.repository.FacilityOperationRepository;
import com.ikae.snowthing.domain.operation.repository.LiftRepository;
import com.ikae.snowthing.domain.operation.repository.ResortLockRepository;
import com.ikae.snowthing.domain.slope.entity.Slope;
import com.ikae.snowthing.domain.slope.repository.SlopeRepository;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 국내 리프트와 슬로프 운행 상태 (IKA-233). 사람이 확인해서 넣는 값이다.
 *
 * <ul>
 *   <li>대상은 커뮤니티 리조트(활성, KR)다. 리프트와 슬로프 목록은 lift, slope 표 그대로다.
 *   <li>상태 줄이 없으면 UNKNOWN으로 보인다. 오늘(KST) 수정이 없으면 stale이다.
 *   <li>저장은 바뀐 시설만 현재 값과 이력에 쓴다. 같은 값을 다시 보내면 아무것도 남지 않는다.
 *   <li>저장은 리조트 줄을 잠가 줄 세운다. 두 관리자가 동시에 첫 줄을 만들어도 UNIQUE 충돌이 나지 않는다.
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResortOperationService {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String UNKNOWN = "UNKNOWN";

    private final ResortRepository resortRepository;
    private final ResortLockRepository resortLockRepository;
    private final SlopeRepository slopeRepository;
    private final LiftRepository liftRepository;
    private final FacilityOperationRepository operationRepository;
    private final FacilityOperationHistoryRepository historyRepository;
    private final MemberRepository memberRepository;
    private final AdminActionLogger actionLogger;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ResortOperationBoardResponse getBoard() {
        List<Resort> resorts = resortRepository.findServiceResorts();
        return new ResortOperationBoardResponse(
                OffsetDateTime.now(clock.withZone(KST)), build(resorts, false));
    }

    @Transactional(readOnly = true)
    public ResortOperationResponse getResort(String resortCode, boolean withAdmin) {
        return build(List.of(serviceResort(resortCode)), withAdmin).getFirst();
    }

    @Transactional
    public ResortOperationResponse update(String resortCode, ResortOperationUpdateRequest request) {
        Resort resort =
                resortLockRepository
                        .findByCodeForUpdate(resortCode)
                        .filter(Resort::isServiceTarget)
                        .orElseThrow(() -> new CustomException(ErrorCode.RESORT_NOT_FOUND));
        Set<Long> liftIds =
                liftRepository.findAllByResortIds(List.of(resort.getId())).stream()
                        .map(Lift::getId)
                        .collect(Collectors.toSet());
        Set<Long> slopeIds =
                slopeRepository.findAllByResortIdIn(List.of(resort.getId())).stream()
                        .map(Slope::getId)
                        .collect(Collectors.toSet());
        validate(request, liftIds, slopeIds);

        Map<Key, FacilityOperation> saved =
                operationRepository.findAllByResortIdIn(List.of(resort.getId())).stream()
                        .collect(Collectors.toMap(Key::of, Function.identity()));
        LocalDateTime now = LocalDateTime.now(clock.withZone(KST));
        Long actor = currentMemberId();
        int changed = 0;
        for (ResortOperationUpdateRequest.Change change : request.changes()) {
            Key key = new Key(change.facilityType(), change.facilityId());
            FacilityOperation operation =
                    saved.computeIfAbsent(
                            key, k -> new FacilityOperation(resort.getId(), k.type(), k.id()));
            if (operation.change(
                    change.dayStatus(),
                    change.nightStatus(),
                    reason(change.reason()),
                    now,
                    actor)) {
                operationRepository.save(operation);
                historyRepository.save(FacilityOperationHistory.of(operation));
                changed++;
            }
        }
        if (changed > 0) {
            actionLogger.record(
                    AdminActionType.RESORT_OPERATION_UPDATE,
                    AdminTargetType.RESORT_OPERATION,
                    resort.getCode(),
                    "바뀐 시설 " + changed + "개");
        }
        log.info(
                "Resort operation updated: resort={}, changed={}, by={}",
                resort.getCode(),
                changed,
                actor);
        return build(List.of(resort), true).getFirst();
    }

    private Resort serviceResort(String resortCode) {
        return resortRepository
                .findByCode(resortCode)
                .filter(Resort::isServiceTarget)
                .orElseThrow(() -> new CustomException(ErrorCode.RESORT_NOT_FOUND));
    }

    private static void validate(
            ResortOperationUpdateRequest request, Set<Long> liftIds, Set<Long> slopeIds) {
        Set<Key> seen = new HashSet<>();
        for (ResortOperationUpdateRequest.Change change : request.changes()) {
            Set<Long> allowed = change.facilityType() == FacilityType.LIFT ? liftIds : slopeIds;
            if (!allowed.contains(change.facilityId())
                    || !seen.add(new Key(change.facilityType(), change.facilityId()))) {
                throw new CustomException(ErrorCode.RESORT_OPERATION_TARGET_INVALID);
            }
        }
    }

    /** 쿼리 4번(슬로프, 리프트, 상태, 관리자 닉네임). 리조트 수와 상관없다. */
    private List<ResortOperationResponse> build(List<Resort> resorts, boolean withAdmin) {
        if (resorts.isEmpty()) {
            return List.of();
        }
        List<Long> resortIds = resorts.stream().map(Resort::getId).toList();
        Map<Long, List<Slope>> slopes =
                slopeRepository.findAllByResortIdIn(resortIds).stream()
                        .collect(Collectors.groupingBy(s -> s.getResort().getId()));
        Map<Long, List<Lift>> lifts =
                liftRepository.findAllByResortIds(resortIds).stream()
                        .collect(Collectors.groupingBy(l -> l.getResort().getId()));
        Map<Key, FacilityOperation> operations =
                operationRepository.findAllByResortIdIn(resortIds).stream()
                        .collect(Collectors.toMap(Key::of, Function.identity()));
        Map<Long, String> nicknames = withAdmin ? nicknames(operations.values()) : Map.of();
        LocalDate today = LocalDate.now(clock.withZone(KST));

        List<ResortOperationResponse> result = new ArrayList<>();
        for (Resort resort : resorts) {
            List<FacilityOperationItem> liftItems =
                    lifts.getOrDefault(resort.getId(), List.of()).stream()
                            .map(
                                    lift ->
                                            item(
                                                    lift.getId(),
                                                    lift.getName(),
                                                    null,
                                                    operations.get(
                                                            new Key(
                                                                    FacilityType.LIFT,
                                                                    lift.getId())),
                                                    today,
                                                    nicknames))
                            .toList();
            List<FacilityOperationItem> slopeItems =
                    slopes.getOrDefault(resort.getId(), List.of()).stream()
                            .map(
                                    slope ->
                                            item(
                                                    slope.getId(),
                                                    slope.getName(),
                                                    slope.getDifficulty().name(),
                                                    operations.get(
                                                            new Key(
                                                                    FacilityType.SLOPE,
                                                                    slope.getId())),
                                                    today,
                                                    nicknames))
                            .toList();
            LocalDateTime last =
                    operations.values().stream()
                            .filter(o -> o.getResortId().equals(resort.getId()))
                            .map(FacilityOperation::getUpdatedAt)
                            .max(Comparator.naturalOrder())
                            .orElse(null);
            result.add(
                    new ResortOperationResponse(
                            resort.getCode(),
                            resort.getName(),
                            resort.getRegionName(),
                            resort.getRouteLatitude(),
                            resort.getRouteLongitude(),
                            offset(last),
                            isStale(last, today),
                            countOpen(slopeItems),
                            slopeItems.size(),
                            countOpen(liftItems),
                            liftItems.size(),
                            liftItems,
                            slopeItems));
        }
        return result;
    }

    private static FacilityOperationItem item(
            Long id,
            String name,
            String difficulty,
            FacilityOperation operation,
            LocalDate today,
            Map<Long, String> nicknames) {
        if (operation == null) {
            return new FacilityOperationItem(
                    id, name, difficulty, UNKNOWN, UNKNOWN, null, null, true, null);
        }
        return new FacilityOperationItem(
                id,
                name,
                difficulty,
                operation.getDayStatus().name(),
                operation.getNightStatus() == null ? UNKNOWN : operation.getNightStatus().name(),
                operation.getReason(),
                offset(operation.getUpdatedAt()),
                isStale(operation.getUpdatedAt(), today),
                operation.getUpdatedByMemberId() == null
                        ? null
                        : nicknames.get(operation.getUpdatedByMemberId()));
    }

    private Map<Long, String> nicknames(Collection<FacilityOperation> operations) {
        Set<Long> ids =
                operations.stream()
                        .map(FacilityOperation::getUpdatedByMemberId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> result = new HashMap<>();
        for (Member member : memberRepository.findAllById(ids)) {
            result.put(member.getId(), member.getNickname());
        }
        return result;
    }

    private static int countOpen(List<FacilityOperationItem> items) {
        return (int) items.stream().filter(FacilityOperationItem::open).count();
    }

    static boolean isStale(LocalDateTime updatedAt, LocalDate today) {
        return updatedAt == null || updatedAt.toLocalDate().isBefore(today);
    }

    private static OffsetDateTime offset(LocalDateTime time) {
        return time == null ? null : time.atZone(KST).toOffsetDateTime();
    }

    private static String reason(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.strip();
    }

    private static Long currentMemberId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof CustomUserDetails user) {
            return user.getMemberId();
        }
        return null;
    }

    private record Key(FacilityType type, Long id) {
        static Key of(FacilityOperation operation) {
            return new Key(operation.getFacilityType(), operation.getFacilityId());
        }
    }
}
