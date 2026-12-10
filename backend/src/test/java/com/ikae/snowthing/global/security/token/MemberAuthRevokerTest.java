package com.ikae.snowthing.global.security.token;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.util.ReflectionTestUtils;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.global.config.websocket.ChatConnectionRegistry;
import com.ikae.snowthing.global.exception.CustomException;

/** 강제 로그아웃의 순서와 실패 격리(IKA-138 리뷰). 리프레시 삭제가 먼저이고, 채팅 끊기 실패가 삭제를 막지 않는다. */
class MemberAuthRevokerTest {

    private static final String PUBLIC_ID = "member-public-1";

    private RefreshTokenStore store;
    private TokenAuthProperties properties;
    private MemberRepository memberRepository;
    private ChatConnectionRegistry chat;
    private MemberAuthRevoker revoker;

    @BeforeEach
    void setUp() {
        store = mock(RefreshTokenStore.class);
        properties = mock(TokenAuthProperties.class);
        given(properties.enabled()).willReturn(true);
        memberRepository = mock(MemberRepository.class);
        chat = mock(ChatConnectionRegistry.class);
        revoker = new MemberAuthRevoker(store, properties, memberRepository, chat);
    }

    private void memberExists(long id) {
        Member member = Member.builder().publicId(PUBLIC_ID).email("a@b.c").nickname("n").build();
        ReflectionTestUtils.setField(member, "id", id);
        given(memberRepository.findByPublicId(PUBLIC_ID)).willReturn(Optional.of(member));
    }

    @Test
    @DisplayName("리프레시 family를 먼저 지우고 그다음 채팅을 회원 기준으로 끊는다")
    void deletesFamiliesBeforeChat() {
        memberExists(7L);

        revoker.revokeAll(PUBLIC_ID);

        InOrder order = inOrder(store, chat);
        order.verify(store).deleteAllForMember(PUBLIC_ID);
        order.verify(chat).disconnectMember(7L);
    }

    @Test
    @DisplayName("회원 조회가 실패해도 리프레시 family는 지우고 예외를 던지지 않는다")
    void chatFailure_DoesNotSkipFamilyDeletion() {
        willThrow(new DataAccessResourceFailureException("db down"))
                .given(memberRepository)
                .findByPublicId(PUBLIC_ID);

        assertThatCode(() -> revoker.revokeAll(PUBLIC_ID)).doesNotThrowAnyException();
        assertThatCode(() -> revoker.revokeAllOrThrow(PUBLIC_ID)).doesNotThrowAnyException();

        verify(store, org.mockito.Mockito.times(2)).deleteAllForMember(PUBLIC_ID);
        verify(chat, never()).disconnectMember(anyLong());
    }

    @Test
    @DisplayName("비밀번호 변경 경로는 Redis 삭제가 실패하면 503이고 채팅은 건드리지 않는다")
    void strictRevoke_RedisDown_Throws() {
        memberExists(7L);
        willThrow(new RedisConnectionFailureException("down"))
                .given(store)
                .deleteAllForMember(PUBLIC_ID);

        assertThatThrownBy(() -> revoker.revokeAllOrThrow(PUBLIC_ID))
                .isInstanceOf(CustomException.class);
        verify(chat, never()).disconnectMember(anyLong());
    }
}
