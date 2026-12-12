package com.ikae.snowthing.domain.contentreport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.ikae.snowthing.domain.comment.repository.CommentRepository;
import com.ikae.snowthing.domain.contentreport.dto.ContentReportCreateRequest;
import com.ikae.snowthing.domain.contentreport.entity.ReportReason;
import com.ikae.snowthing.domain.contentreport.entity.ReportTargetType;
import com.ikae.snowthing.domain.contentreport.repository.ContentReportRepository;
import com.ikae.snowthing.domain.contentreport.service.ContentReportService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.member.entity.Role;
import com.ikae.snowthing.domain.member.repository.MemberRepository;
import com.ikae.snowthing.domain.message.entity.DirectMessage;
import com.ikae.snowthing.domain.message.repository.DirectMessageRepository;
import com.ikae.snowthing.domain.post.repository.PostRepository;
import com.ikae.snowthing.global.notification.DiscordNotifier;
import com.ikae.snowthing.global.security.CustomUserDetails;

/** 신고가 접수되면 운영자에게 Discord로 대상과 사유를 알린다. 신고자와 본문은 보내지 않는다 (IKA-151). */
class ContentReportOperatorAlertTest {

    private final ContentReportRepository reports = mock(ContentReportRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final DirectMessageRepository messages = mock(DirectMessageRepository.class);
    private final DiscordNotifier notifier = mock(DiscordNotifier.class);
    private final ContentReportService service =
            new ContentReportService(
                    reports,
                    mock(PostRepository.class),
                    mock(CommentRepository.class),
                    members,
                    messages,
                    Clock.systemDefaultZone(),
                    notifier);

    @Test
    @DisplayName("트랜잭션 밖에서 접수하면 바로 운영자에게 알린다")
    void alertsOperators() {
        Member reporter =
                Member.builder()
                        .email("reporter@example.com")
                        .nickname("신고한회원")
                        .role(Role.ROLE_USER)
                        .build();
        ReflectionTestUtils.setField(reporter, "id", 7L);
        given(members.findByEmail("reporter@example.com")).willReturn(Optional.of(reporter));
        DirectMessage message = mock(DirectMessage.class);
        given(message.getId()).willReturn(99L);
        given(message.isReceiver(7L)).willReturn(true);
        given(message.isVisibleTo(7L)).willReturn(true);
        given(messages.findById(99L)).willReturn(Optional.of(message));
        given(
                        reports.findByTargetTypeAndTargetIdAndReporter_Id(
                                eq(ReportTargetType.MESSAGE), anyLong(), eq(7L)))
                .willReturn(Optional.empty());
        given(reports.saveAndFlush(any())).willAnswer(invocation -> invocation.getArgument(0));

        service.create(
                new ContentReportCreateRequest(
                        ReportTargetType.MESSAGE, "99", ReportReason.SPAM, "비밀스러운 내용"),
                new CustomUserDetails(reporter),
                "1.2.3.4");

        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(notifier).event(sent.capture());
        assertThat(sent.getValue())
                .contains("신고 접수", "MESSAGE", "99", "SPAM")
                .doesNotContain("신고한회원", "비밀스러운 내용", "1.2.3.4");
    }
}
