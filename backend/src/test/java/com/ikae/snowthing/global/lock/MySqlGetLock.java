package com.ikae.snowthing.global.lock;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import javax.sql.DataSource;

/**
 * ADR-4604 비교용 MySQL 잠금 (IKA-231). {@code GET_LOCK(이름, 0)}으로 기다리지 않고 잡고 {@code RELEASE_LOCK}으로 푼다.
 * 측정에서만 쓴다.
 *
 * <p>MySQL 이름 잠금은 세션(연결)에 붙는다. 그래서 잡은 동안 커넥션 하나를 계속 쥐고 있어야 하고, 연결이 끊기면 저절로 풀린다. ttl은 쓰지 않는다(만료가
 * 없다).
 */
final class MySqlGetLock implements DistributedLock {

    private final DataSource dataSource;

    MySqlGetLock(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** MySQL 잠금 이름은 64자까지다. */
    static String lockName(String name) {
        String full = "snowthing:" + name;
        return full.length() <= 64 ? full : full.substring(full.length() - 64);
    }

    @Override
    public Attempt tryAcquire(String name, Duration ttl) {
        Connection connection = null;
        try {
            connection = dataSource.getConnection();
            Integer result = getLock(connection, lockName(name));
            if (result != null && result == 1) {
                return new Lease(connection, lockName(name));
            }
            connection.close();
            return result == null ? Attempt.UNAVAILABLE : Attempt.HELD_ELSEWHERE;
        } catch (SQLException exception) {
            closeQuietly(connection);
            return Attempt.UNAVAILABLE;
        }
    }

    static Integer getLock(Connection connection, String lockName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, 0)")) {
            statement.setString(1, lockName);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                int value = rs.getInt(1);
                return rs.wasNull() ? null : value;
            }
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // 측정용. 닫기 실패는 무시한다.
        }
    }

    private static final class Lease implements Attempt {

        private final Connection connection;
        private final String lockName;

        private Lease(Connection connection, String lockName) {
            this.connection = connection;
            this.lockName = lockName;
        }

        @Override
        public Outcome outcome() {
            return Outcome.ACQUIRED;
        }

        @Override
        public void close() {
            try (PreparedStatement statement =
                    connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                statement.setString(1, lockName);
                statement.executeQuery().close();
            } catch (SQLException ignored) {
                // 커넥션 풀은 연결을 닫지 않고 돌려받으므로 세션이 그대로다. 풀기에 실패하면 그 연결이 닫힐 때까지 잠금이 남는다.
            } finally {
                closeQuietly(connection);
            }
        }
    }
}
