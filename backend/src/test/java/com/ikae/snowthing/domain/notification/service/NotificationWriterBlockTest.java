package com.ikae.snowthing.domain.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import com.ikae.snowthing.domain.comment.event.CommentCreatedEvent;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.MemberStatus;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberBlockRepository;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.notification.entity.Notification;
import com.ikae.snowthing.domain.notification.repository.NotificationRepository;

/** 댓글 쓴 회원을 차단한 회원에게는 알림(과 그 뒤 푸시)을 만들지 않는다 (IKA-151). */
class NotificationWriterBlockTest {

    private static final long POST_AUTHOR = 1L;
    private static final long PARENT_AUTHOR = 2L;
    private static final long ACTOR = 3L;

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberBlockRepository blocks = mock(MemberBlockRepository.class);
    private final NotificationWriter writer =
            new NotificationWriter(
                    notifications, members, blocks, mock(ApplicationEventPublisher.class));

    @Test
    @DisplayName("글쓴이가 댓글 쓴 회원을 차단했으면 글쓴이만 빼고 답글 대상에게는 보낸다")
    @SuppressWarnings("unchecked")
    void skipsReceiversWhoBlockedTheActor() {
        given(members.findAllById(anyCollection()))
                .willReturn(List.of(member(POST_AUTHOR), member(PARENT_AUTHOR)));
        given(blocks.findBlockerIdsAmong(anyCollection(), eq(ACTOR)))
                .willReturn(List.of(POST_AUTHOR));

        int created = writer.createForComment(event());

        assertThat(created).isEqualTo(1);
        ArgumentCaptor<List<Notification>> saved = ArgumentCaptor.forClass(List.class);
        verify(notifications).saveAll(saved.capture());
        assertThat(saved.getValue())
                .extracting(notification -> notification.getReceiver().getId())
                .containsExactly(PARENT_AUTHOR);
    }

    private static CommentCreatedEvent event() {
        return new CommentCreatedEvent(
                10L,
                20L,
                "post-public-id",
                "FREE",
                POST_AUTHOR,
                PARENT_AUTHOR,
                ACTOR,
                false,
                false,
                "댓글러",
                "미리보기");
    }

    private static Member member(long id) {
        Member member =
                Member.builder()
                        .email("writer-" + id + "@example.com")
                        .nickname("회원" + id)
                        .role(Role.ROLE_USER)
                        .status(MemberStatus.ACTIVE)
                        .build();
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }
}
