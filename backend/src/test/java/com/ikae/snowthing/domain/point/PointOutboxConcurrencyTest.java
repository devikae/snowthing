package com.ikae.snowthing.domain.point;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;

import com.ikae.snowthing.domain.contentfilter.service.FilterHoldAdminService;
import com.ikae.snowthing.domain.member.entity.Member;
import com.ikae.snowthing.domain.point.service.PointOutboxWriter;
import com.ikae.snowthing.global.error.ErrorCode;
import com.ikae.snowthing.global.exception.CustomException;
import com.ikae.snowthing.global.security.CustomUserDetails;

/**
 * 포인트 outbox 동시성 테스트 (IKA-130). 시작 래치로 스레드를 한꺼번에 풀고, 모든 작업은 제한 시간 안에 끝나야 한다. 각 스레드는 서비스 메서드를 불러 자기
 * 트랜잭션에서 커밋한다.
 *
 * <p>실패는 "깔끔한 실패"만 허용한다. 늦게 온 쪽이 낙관적 잠금 충돌(댓글 version)이나 이미 처리된 보류(FILTER_HOLD_NOT_FOUND)로 끝나는 경우다.
 * 교착 상태(deadlock)나 그 밖의 예외는 실패로 본다.
 *
 * <p>댓글 커밋 뒤 알림 저장(REQUIRES_NEW)이 커넥션을 하나 더 잡으므로, 동시 작성 50건은 테스트 기본 풀(5개)로는 커넥션을 기다리다 시간 초과가 난다. 다른
 * 동시성 테스트처럼 concurrency 프로필의 큰 풀을 쓴다.
 */
@ActiveProfiles({"test", "concurrency"})
class PointOutboxConcurrencyTest extends PointOutboxTestSupport {

    private static final int ROUNDS = 10;
    private static final int WRITERS = 50;
    private static final long TIMEOUT_SECONDS = 60;

    @Autowired private FilterHoldAdminService filterHolds;

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(WRITERS);
        addBannedWord();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        assertThat(executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("관리자 공개와 작성자 수정 해제가 같은 보류 댓글에 동시에 오면 한쪽만 성공하고 행은 하나, 댓글 수도 한 번만 오른다")
    void adminReleaseAndEditReleaseRace() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Member writerMember = member("cw");
            String publicId = post(writerMember);
            long commentId = comment(publicId, writerMember, "이건 " + banned + " 입니다");
            long holdId = holdId(commentId);

            List<Throwable> outcomes =
                    race(
                            () -> {
                                filterHolds.release(holdId);
                                return null;
                            },
                            () -> {
                                edit(commentId, writerMember, "고쳤습니다 " + System.nanoTime());
                                return null;
                            });

            assertCleanOutcomes(outcomes);
            assertThat(outcomes).as("round %d", round).filteredOn(o -> o == null).hasSize(1);
            assertThat(isHeld(commentId)).as("round %d", round).isFalse();
            assertThat(rows(commentId)).as("round %d", round).hasSize(1);
            assertThat(commentCount(publicId)).as("round %d", round).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("관리자 공개와 작성자 삭제가 동시에 오면 한쪽만 성공한다. 공개가 이기면 행 하나, 삭제가 이기면 행이 없다")
    void adminReleaseAndAuthorDeleteRace() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Member writerMember = member("cx");
            String publicId = post(writerMember);
            long commentId = comment(publicId, writerMember, "이건 " + banned + " 입니다");
            long holdId = holdId(commentId);

            List<Throwable> outcomes =
                    race(
                            () -> {
                                filterHolds.release(holdId);
                                return null;
                            },
                            () -> {
                                commentService.deleteComment(
                                        commentId, null, new CustomUserDetails(writerMember));
                                return null;
                            });

            assertCleanOutcomes(outcomes);
            assertThat(outcomes).as("round %d", round).filteredOn(o -> o == null).hasSize(1);
            boolean released = outcomes.get(0) == null;
            assertThat(rows(commentId)).as("round %d", round).hasSize(released ? 1 : 0);
            assertThat(commentCount(publicId)).as("round %d", round).isEqualTo(released ? 1 : 0);
            assertThat(isHeld(commentId)).as("round %d", round).isFalse();
        }
    }

    @Test
    @DisplayName("관리자 두 명이 같은 보류를 동시에 공개하면 한쪽은 이미 처리됨으로 끝나고 행은 하나다")
    void doubleAdminReleaseRace() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Member writerMember = member("cd");
            String publicId = post(writerMember);
            long commentId = comment(publicId, writerMember, "이건 " + banned + " 입니다");
            long holdId = holdId(commentId);

            List<Throwable> outcomes =
                    race(
                            () -> {
                                filterHolds.release(holdId);
                                return null;
                            },
                            () -> {
                                filterHolds.release(holdId);
                                return null;
                            });

            assertCleanOutcomes(outcomes);
            assertThat(outcomes).as("round %d", round).filteredOn(o -> o == null).hasSize(1);
            assertThat(rows(commentId)).as("round %d", round).hasSize(1);
            assertThat(commentCount(publicId)).as("round %d", round).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("회원 50명이 같은 글에 동시에 댓글을 쓰면 댓글 수만큼 행이 생기고 eventId와 회원, 댓글 짝이 모두 맞다")
    void concurrentCreation() throws Exception {
        Member owner = member("co");
        String publicId = post(owner);
        List<Member> writers = new ArrayList<>();
        for (int i = 0; i < WRITERS; i++) {
            writers.add(member("cc" + i));
        }

        // 글 줄을 먼저 잠그기 전에는 댓글 INSERT의 외래 키 공유 잠금과 댓글 수 UPDATE가 엇갈려 50건 중 수 건이 교착으로 실패했다.
        List<Callable<Object>> tasks = new ArrayList<>();
        for (Member writerMember : writers) {
            tasks.add(() -> comment(publicId, writerMember, "동시 댓글 " + writerMember.getId()));
        }
        List<Throwable> outcomes = race(tasks);

        assertThat(outcomes).as("모든 스레드가 예외 없이 끝나야 한다").containsOnlyNulls();
        Long postId =
                jdbc.queryForObject(
                        "SELECT post_id FROM post WHERE public_id = ?", Long.class, publicId);
        List<Map<String, Object>> joined =
                jdbc.queryForList(
                        "SELECT c.comment_id, c.member_id AS comment_member, o.member_id AS"
                                + " outbox_member, o.event_id FROM comment c LEFT JOIN point_outbox o"
                                + " ON o.comment_id = c.comment_id WHERE c.post_id = ?",
                        postId);
        assertThat(joined).hasSize(WRITERS);
        Set<String> eventIds = new HashSet<>();
        Set<Object> memberIdsSeen = new HashSet<>();
        for (Map<String, Object> row : joined) {
            assertThat(row.get("event_id")).as("comment %s", row.get("comment_id")).isNotNull();
            assertThat(row.get("outbox_member")).isEqualTo(row.get("comment_member"));
            assertThat(row.get("event_id"))
                    .isEqualTo(
                            PointOutboxWriter.commentCreatedEventId(
                                    ((Number) row.get("comment_id")).longValue()));
            eventIds.add((String) row.get("event_id"));
            memberIdsSeen.add(row.get("comment_member"));
        }
        assertThat(eventIds).hasSize(WRITERS);
        assertThat(memberIdsSeen)
                .containsExactlyInAnyOrderElementsOf(
                        writers.stream().map(m -> (Object) m.getId()).toList());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox WHERE comment_id IN"
                                        + " (SELECT comment_id FROM comment WHERE post_id = ?)",
                                Integer.class,
                                postId))
                .isEqualTo(WRITERS);
        assertThat(commentCount(publicId)).isEqualTo(WRITERS);
    }

    @Test
    @DisplayName("회원 20명이 같은 댓글에 동시에 답글을 달아도 모두 성공하고 답글마다 행이 하나다")
    void concurrentReplies() throws Exception {
        Member owner = member("ro");
        String publicId = post(owner);
        long rootId = comment(publicId, owner, "루트 댓글");
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Member writerMember = member("rr" + i);
            tasks.add(() -> comment(publicId, writerMember, rootId, "동시 답글", false));
        }

        List<Throwable> outcomes = race(tasks);

        assertThat(outcomes).as("모든 스레드가 예외 없이 끝나야 한다").containsOnlyNulls();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT COUNT(*) FROM point_outbox o JOIN comment c"
                                        + " ON c.comment_id = o.comment_id"
                                        + " WHERE c.parent_id = ? AND o.member_id = c.member_id",
                                Integer.class,
                                rootId))
                .isEqualTo(20);
        assertThat(commentCount(publicId)).isEqualTo(21);
    }

    @SafeVarargs
    private List<Throwable> race(Callable<Object>... tasks) throws Exception {
        return race(List.of(tasks));
    }

    /** 모든 작업을 시작 래치 뒤에 세워 두었다가 한꺼번에 푼다. 각 결과는 성공이면 null, 실패면 던진 예외다. */
    private List<Throwable> race(List<Callable<Object>> tasks) throws Exception {
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();
        for (Callable<Object> task : tasks) {
            futures.add(
                    executor.submit(
                            () -> {
                                ready.countDown();
                                start.await();
                                try {
                                    task.call();
                                    return null;
                                } catch (Throwable e) {
                                    return e;
                                }
                            }));
        }
        assertThat(ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        List<Throwable> outcomes = new ArrayList<>();
        for (Future<Throwable> future : futures) {
            // 제한 시간 안에 끝나지 않으면 TimeoutException으로 테스트가 실패한다(멈춘 스레드 없음).
            outcomes.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        return outcomes;
    }

    private static void assertCleanOutcomes(List<Throwable> outcomes) {
        assertThat(outcomes).as("적어도 한쪽은 성공해야 한다").anyMatch(o -> o == null);
        for (Throwable outcome : outcomes) {
            if (outcome == null) {
                continue;
            }
            assertThat(isCleanConflict(outcome)).as("깔끔한 충돌이 아닌 예외: %s", outcome).isTrue();
        }
    }

    private static boolean isCleanConflict(Throwable e) {
        if (e instanceof ObjectOptimisticLockingFailureException) {
            return true;
        }
        return e instanceof CustomException custom
                && custom.getErrorCode() == ErrorCode.FILTER_HOLD_NOT_FOUND;
    }
}
