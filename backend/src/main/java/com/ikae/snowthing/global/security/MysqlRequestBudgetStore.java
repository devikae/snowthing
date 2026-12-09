package com.ikae.snowthing.global.security;

import java.util.ArrayList;
import java.util.List;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;

import com.ikae.snowthing.global.security.SharedRequestLimiter.Decision;
import com.ikae.snowthing.global.security.SharedRequestLimiter.Limit;

/**
 * request_budget_window 표에 창을 둔다. 키마다 행을 잠그고 DB 시각으로 만료를 잰다. Redis 저장소가 실패할 때 돌아오는 자리이기도 해서 Redis를
 * 켜도 표와 정리 작업은 그대로 둔다(IKA-133).
 */
@Component
public class MysqlRequestBudgetStore implements RequestBudgetStore {
    private record Window(int count, long expires) {}

    private static final int CLEANUP_BATCH_SIZE = 500;
    private static final int MAX_CLEANUP_BATCHES = 200;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public MysqlRequestBudgetStore(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private long now() {
        return jdbc.queryForObject(
                "SELECT FLOOR(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(6))*1000)", Long.class);
    }

    @Override
    public Decision acquire(List<Limit> limits) {
        try {
            Decision result =
                    transactions.execute(
                            status -> {
                                long initial = now();
                                var windows = new ArrayList<Window>();
                                // Lock every row in stable order; no window is spent until all
                                // permit.
                                for (var limit : limits) {
                                    jdbc.update(
                                            "INSERT INTO request_budget_window(budget_key,used_count,expires_at_millis) VALUES(?,0,?) ON DUPLICATE KEY UPDATE budget_key=budget_key",
                                            limit.key(),
                                            initial + limit.duration().toMillis());
                                    windows.add(
                                            jdbc.queryForObject(
                                                    "SELECT used_count,expires_at_millis FROM request_budget_window WHERE budget_key=? FOR UPDATE",
                                                    (row, index) ->
                                                            new Window(
                                                                    row.getInt(1), row.getLong(2)),
                                                    limit.key()));
                                }
                                long current = now(), retry = 0;
                                String deniedKey = null;
                                for (int i = 0; i < limits.size(); i++) {
                                    var window = windows.get(i);
                                    if (window.expires() > current
                                            && window.count() >= limits.get(i).count()) {
                                        // Prefer the global reason when both account and global
                                        // caps are full.
                                        if (deniedKey == null
                                                || limits.get(i).key().contains(":global:"))
                                            deniedKey = limits.get(i).key();
                                        retry =
                                                Math.max(
                                                        retry,
                                                        Math.max(
                                                                1,
                                                                (window.expires() - current + 999)
                                                                        / 1000));
                                    }
                                }
                                if (retry > 0) return new Decision(true, retry, deniedKey);
                                for (int i = 0; i < limits.size(); i++) {
                                    var window = windows.get(i);
                                    var limit = limits.get(i);
                                    boolean expired = window.expires() <= current;
                                    jdbc.update(
                                            "UPDATE request_budget_window SET used_count=?,expires_at_millis=? WHERE budget_key=?",
                                            expired ? 1 : window.count() + 1,
                                            expired || limit.sliding()
                                                    ? current + limit.duration().toMillis()
                                                    : window.expires(),
                                            limit.key());
                                }
                                return new Decision(true, 0);
                            });
            return result == null ? new Decision(false, 60) : result;
        } catch (DataAccessException | TransactionException exception) {
            return new Decision(false, 60); // No unbounded process-local fallback.
        }
    }

    @Override
    public void reset(String key) {
        jdbc.update("DELETE FROM request_budget_window WHERE budget_key=?", key);
    }

    @Override
    public void refund(String key) {
        jdbc.update(
                "UPDATE request_budget_window SET used_count=GREATEST(used_count-1,0) WHERE budget_key=?",
                key);
    }

    @Scheduled(
            initialDelayString = "${snowthing.request-budget.cleanup-delay-ms:3600000}",
            fixedDelayString = "${snowthing.request-budget.cleanup-delay-ms:3600000}")
    public void removeExpiredWindows() {
        // IP마다 키가 생겨 한 시간에 500행만 지우면 쌓이는 속도를 따라가지 못한다. 짧은 배치로 나눠 다 지우되 한 번에 오래 잠그지 않게 상한을 둔다.
        for (int batch = 0; batch < MAX_CLEANUP_BATCHES; batch++) {
            int deleted =
                    jdbc.update(
                            "DELETE FROM request_budget_window WHERE expires_at_millis < FLOOR(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(6))*1000) ORDER BY budget_key LIMIT "
                                    + CLEANUP_BATCH_SIZE);
            if (deleted < CLEANUP_BATCH_SIZE) {
                return;
            }
        }
    }
}
