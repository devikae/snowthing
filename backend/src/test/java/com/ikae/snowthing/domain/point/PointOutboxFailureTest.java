package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.point.repository.PointOutboxRepository;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 적립 요청 INSERT가 실패하면 댓글도 저장되지 않는다 (IKA-130). 둘이 한 트랜잭션이라는 증거다. 설계상 의도한 동작이다. outbox에 쓰지 못하면 댓글 작성도
 * 실패로 돌려, 적립 요청 없이 공개된 댓글이 생기지 않게 한다.
 */
@AutoConfigureMockMvc
class PointOutboxFailureTest extends PointOutboxTestSupport {

    @Autowired private MockMvc mockMvc;
    @MockitoSpyBean private PointOutboxRepository outbox;

    private Member writerMember;
    private String postPublicId;

    @BeforeEach
    void setUp() {
        writerMember = member("pf");
        postPublicId = post(writerMember);
    }

    @AfterEach
    void resetSpy() {
        reset(outbox);
    }

    @Test
    @DisplayName("outbox INSERT가 실패하면 API는 500을 주고 댓글, 댓글 수, 적립 요청 모두 남지 않는다")
    void outboxFailureRollsBackComment() throws Exception {
        doThrow(new DataAccessResourceFailureException("point outbox down"))
                .when(outbox)
                .insertIfAbsent(anyString(), anyString(), anyLong(), anyLong(), anyInt(), any());

        mockMvc.perform(
                        MockMvcRequestBuilders.post("/api/v1/posts/" + postPublicId + "/comments")
                                .with(user(new CustomUserDetails(writerMember)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"content\":\"저장되면 안 되는 댓글\",\"isAnonymous\":false}"))
                .andExpect(status().isInternalServerError());

        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM comment c JOIN post p ON p.post_id = c.post_id"
                                        + " WHERE p.public_id = ?",
                                Integer.class,
                                postPublicId))
                .isZero();
        assertThat(commentCount(postPublicId)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox WHERE member_id = ?",
                                Integer.class,
                                writerMember.getId()))
                .isZero();
    }

    @Test
    @DisplayName("같은 상황에서 outbox가 정상이면 API는 201이고 댓글과 적립 요청이 함께 남는다")
    void sameRequestSucceedsWhenOutboxWorks() throws Exception {
        mockMvc.perform(
                        MockMvcRequestBuilders.post("/api/v1/posts/" + postPublicId + "/comments")
                                .with(user(new CustomUserDetails(writerMember)))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"content\":\"저장되는 댓글\",\"isAnonymous\":false}"))
                .andExpect(status().isCreated());

        assertThat(commentCount(postPublicId)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox WHERE member_id = ?",
                                Integer.class,
                                writerMember.getId()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("댓글 하나를 쓰면 outbox INSERT는 정확히 한 번 나간다")
    void oneInsertPerComment() {
        long commentId = comment(postPublicId, writerMember, "한 번만 쓰기");

        verify(outbox, times(1))
                .insertIfAbsent(
                        eq(PointOutboxWriter.commentCreatedEventId(commentId)),
                        eq(PointOutboxWriter.COMMENT_CREATED),
                        eq(writerMember.getId()),
                        eq(commentId),
                        eq(PointOutboxWriter.PAYLOAD_VERSION),
                        any(LocalDateTime.class));
    }
}
