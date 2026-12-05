package com.ikae.snowthing.point.account;

import static com.ikae.snowthing.point.account.LedgerTestSupport.KST;
import static com.ikae.snowthing.point.account.LedgerTestSupport.count;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * 여러 트랜잭션이 같은 행을 두고 경쟁할 때의 적립을 실제 MySQL에서 확인한다(설계 3장 동시성 표).
 *
 * <p>모든 동시 테스트는 고정 크기 스레드 풀, 출발 신호(래치), 시간 제한을 쓰고, 스레드가 하나라도 예외를 던지면 실패한다. 교착이나 잠금 대기 초과는 SQS 재전달처럼
 * 같은 요청을 다시 처리한다(LedgerTestSupport). 결과 개수까지 정확히 맞추므로 실행 순서와 상관없이 같은 값이 나와야 한다.
 */
@SpringBootTest
class PointLedgerConcurrencyTest {

    private static final long MEMBER_ID = 7L;
    private static final OffsetDateTime NOON = OffsetDateTime.of(2026, 12, 1, 12, 0, 0, 0, KST);
    private static final int THREADS = 32;

    @Autowired private PointLedger ledger;
    @Autowired private JdbcClient jdbc;

    private LedgerTestSupport db;

    @BeforeEach
    void setUp() {
        db = new LedgerTestSupport(ledger, jdbc);
        db.clearTables();
    }

    @Test
    @DisplayName("같은 이벤트가 두 스레드에 동시에 오면 하나만 적립하고 나머지는 중복이다")
    void sameEventDeliveredConcurrentlyAccruesOnce() throws Exception {
        CommentAccrual request = db.comment(MEMBER_ID, NOON);

        List<AccrualOutcome> outcomes = db.runConcurrently(List.of(request, request), 2);

        assertThat(outcomes)
                .containsExactlyInAnyOrder(AccrualOutcome.ACCRUED, AccrualOutcome.DUPLICATE);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(10);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(1);
    }

    @Test
    @DisplayName("한 회원의 서로 다른 이벤트 100건을 동시에 처리해도 정확히 10건만 적립하고 잔액은 100이다")
    void hundredConcurrentEventsKeepBalanceExactAndRespectDailyCap() throws Exception {
        List<CommentAccrual> requests = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            requests.add(db.comment(MEMBER_ID, NOON.plusSeconds(i)));
        }

        Map<AccrualOutcome, Long> counts = count(db.runConcurrently(requests, THREADS));

        assertThat(counts)
                .containsEntry(AccrualOutcome.ACCRUED, 10L)
                .containsEntry(AccrualOutcome.CAPPED, 90L)
                .doesNotContainKey(AccrualOutcome.DUPLICATE);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(PointLedger.DAILY_CAP);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(PointLedger.DAILY_CAP);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(100);
        assertThat(db.historySum(MEMBER_ID)).isEqualTo(PointLedger.DAILY_CAP);
    }

    @Test
    @DisplayName("회원 10명, 사흘, 중복 섞인 1000건을 동시에 처리해도 회원마다 잔액, 내역 합계, 하루 합계가 같고 하루 100점을 넘지 않는다")
    void invariantsHoldUnderMixedLoadAcrossMembersAndDays() throws Exception {
        int members = 10;
        int days = 3;
        int eventsPerDay = 20;
        int duplicatesPerMember = 40;
        // 섞는 순서를 고정해 실패하면 같은 입력으로 다시 볼 수 있게 한다.
        Random random = new Random(20261201L);

        List<CommentAccrual> requests = new ArrayList<>();
        for (long member = 101; member < 101 + members; member++) {
            List<CommentAccrual> distinct = new ArrayList<>();
            for (int day = 0; day < days; day++) {
                for (int i = 0; i < eventsPerDay; i++) {
                    distinct.add(db.comment(member, NOON.plusDays(day).plusSeconds(i)));
                }
            }
            requests.addAll(distinct);
            // 같은 요청 객체를 다시 넣는다. 표준 큐의 중복 전달과 같다.
            for (int i = 0; i < duplicatesPerMember; i++) {
                requests.add(distinct.get(random.nextInt(distinct.size())));
            }
        }
        Collections.shuffle(requests, random);
        assertThat(requests).hasSize(1000);

        Map<AccrualOutcome, Long> counts = count(db.runConcurrently(requests, THREADS));

        int distinctEvents = members * days * eventsPerDay;
        int accrued = members * days * (PointLedger.DAILY_CAP / PointLedger.COMMENT_POINTS);
        assertThat(counts)
                .containsEntry(AccrualOutcome.ACCRUED, (long) accrued)
                .containsEntry(AccrualOutcome.CAPPED, (long) (distinctEvents - accrued))
                .containsEntry(AccrualOutcome.DUPLICATE, (long) (members * duplicatesPerMember));

        for (long member = 101; member < 101 + members; member++) {
            long balance = db.balance(member);
            assertThat(balance).as("회원 %d 잔액", member).isEqualTo(days * 100L);
            assertThat(db.historySum(member)).as("회원 %d 내역 합계", member).isEqualTo(balance);
            assertThat(db.earnedTotal(member)).as("회원 %d 하루 합계의 합", member).isEqualTo(balance);
            assertThat(db.historyCount(member))
                    .as("회원 %d 내역 수", member)
                    .isEqualTo(days * eventsPerDay);
            Map<LocalDate, Integer> daily = db.dailyTotals(member);
            assertThat(daily).as("회원 %d 하루 합계 행", member).hasSize(days);
            assertThat(daily.values()).allSatisfy(earned -> assertThat(earned).isBetween(0, 100));
        }
    }

    @Test
    @DisplayName("회원 A의 동시 적립은 회원 B의 잔액, 내역, 하루 합계를 바꾸지 않는다")
    void concurrentAccrualsForOneMemberDoNotTouchAnother() throws Exception {
        long memberA = 201;
        long memberB = 202;
        for (int i = 0; i < 3; i++) {
            ledger.accrueComment(db.comment(memberB, NOON.plusSeconds(i)));
        }
        String before = db.snapshot(memberB);

        List<CommentAccrual> requests = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            // 같은 날과 다음 날을 섞어 B가 가진 날짜 행 근처에서도 A의 행을 만들게 한다.
            requests.add(db.comment(memberA, NOON.plusDays(i % 2).plusSeconds(i)));
        }
        db.runConcurrently(requests, THREADS);

        assertThat(db.snapshot(memberB)).isEqualTo(before);
        assertThat(db.balance(memberB)).isEqualTo(30);
        assertThat(db.balance(memberA)).isEqualTo(200);
    }

    @Test
    @DisplayName("같은 eventId 50건과 서로 다른 이벤트 50건이 동시에 와도 같은 이벤트는 많아야 한 번 반영되고 상한을 지킨다")
    void duplicatesRacingWithDistinctEventsAccrueAtMostOnce() throws Exception {
        CommentAccrual shared = db.comment(MEMBER_ID, NOON);
        List<CommentAccrual> requests = new ArrayList<>();
        List<CommentAccrual> distinct = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            requests.add(shared);
            CommentAccrual other = db.comment(MEMBER_ID, NOON.plusSeconds(i + 1));
            distinct.add(other);
            requests.add(other);
        }

        List<AccrualOutcome> outcomes = db.runConcurrently(requests, THREADS);

        List<AccrualOutcome> sharedOutcomes = new ArrayList<>();
        Map<AccrualOutcome, Long> distinctOutcomes = new HashMap<>();
        for (int i = 0; i < requests.size(); i++) {
            if (requests.get(i) == shared) {
                sharedOutcomes.add(outcomes.get(i));
            } else {
                distinctOutcomes.merge(outcomes.get(i), 1L, Long::sum);
            }
        }
        // 같은 이벤트는 한 번만 판정되고(적립 또는 상한) 나머지 49건은 중복이다.
        assertThat(count(sharedOutcomes)).containsEntry(AccrualOutcome.DUPLICATE, 49L);
        assertThat(sharedOutcomes)
                .filteredOn(outcome -> outcome != AccrualOutcome.DUPLICATE)
                .hasSize(1);
        assertThat(distinctOutcomes).doesNotContainKey(AccrualOutcome.DUPLICATE);
        assertThat(count(outcomes)).containsEntry(AccrualOutcome.ACCRUED, 10L);
        assertThat(db.historyCount(MEMBER_ID)).isEqualTo(51);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(100);
        assertThat(db.historySum(MEMBER_ID)).isEqualTo(100);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(100);
    }

    @Test
    @DisplayName("이틀 치 이벤트가 동시에 와도 날마다 따로 100점에서 멈춘다")
    void eachDayCapsIndependentlyUnderConcurrency() throws Exception {
        OffsetDateTime nextDay = NOON.plusDays(1);
        List<CommentAccrual> requests = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            requests.add(db.comment(MEMBER_ID, NOON.plusSeconds(i)));
            requests.add(db.comment(MEMBER_ID, nextDay.plusSeconds(i)));
        }

        Map<AccrualOutcome, Long> counts = count(db.runConcurrently(requests, THREADS));

        assertThat(counts)
                .containsEntry(AccrualOutcome.ACCRUED, 20L)
                .containsEntry(AccrualOutcome.CAPPED, 40L);
        assertThat(db.earned(MEMBER_ID, NOON.toLocalDate())).isEqualTo(100);
        assertThat(db.earned(MEMBER_ID, nextDay.toLocalDate())).isEqualTo(100);
        assertThat(db.balance(MEMBER_ID)).isEqualTo(200);
        assertThat(db.historySum(MEMBER_ID)).isEqualTo(200);
    }

    @Test
    @DisplayName("계정 행이 아직 없는 회원의 첫 적립이 여럿 겹쳐도 계정 행은 하나만 생기고 잔액이 맞다")
    void firstEverAccrualsRaceToCreateAccountRow() throws Exception {
        long newMember = 301;
        assertThat(db.accountRows(newMember)).isZero();
        List<CommentAccrual> requests =
                IntStream.range(0, 10)
                        .mapToObj(i -> db.comment(newMember, NOON.plusSeconds(i)))
                        .toList();

        List<AccrualOutcome> outcomes = db.runConcurrently(requests, 10);

        assertThat(outcomes).containsOnly(AccrualOutcome.ACCRUED);
        assertThat(db.accountRows(newMember)).isEqualTo(1);
        assertThat(db.balance(newMember)).isEqualTo(100);
        assertThat(db.dailyTotals(newMember)).containsOnlyKeys(NOON.toLocalDate());
    }
}
