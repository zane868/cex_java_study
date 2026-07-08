package com.zood.cex.matching.infrastructure.persistence;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public final class PostgresOrderEventRepository {
    private final String jdbcUrl;
    private final String username;
    private final String password;

    public PostgresOrderEventRepository(String jdbcUrl, String username, String password) {
        this.jdbcUrl = jdbcUrl;
        this.username = username;
        this.password = password;
    }

    public void saveRawEvent(String eventKey, String payload) {
        String sql = """
                insert into matching_order_events(event_key, payload)
                values (?, ?::jsonb)
                on conflict (event_key) do nothing
                """;
        try (Connection connection = DriverManager.getConnection(jdbcUrl, username, password);
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, eventKey);
            statement.setString(2, payload);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw new IllegalStateException("failed to persist order event", exception);
        }
    }
}
