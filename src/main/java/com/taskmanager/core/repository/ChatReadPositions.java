package com.taskmanager.core.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Repository
public class ChatReadPositions {
    private final JdbcTemplate jdbc;

    ChatReadPositions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean advance(UUID userId, UUID teamId, UUID messageId) {
        return jdbc.update("""
                INSERT INTO chat_read_positions (team_id, user_id, last_position)
                SELECT m.team_id, tm.user_id, m.channel_position
                FROM chat_messages m
                JOIN team_members tm ON tm.team_id = m.team_id AND tm.user_id = ?
                WHERE m.team_id = ? AND m.id = ?
                ON CONFLICT (team_id, user_id) DO UPDATE
                SET last_position = greatest(chat_read_positions.last_position, excluded.last_position)
                """, userId, teamId, messageId) == 1;
    }

    public Map<String, Long> unreadByTeam(UUID userId) {
        return jdbc.query("""
                SELECT tm.team_id, count(m.id)
                FROM team_members tm
                LEFT JOIN chat_read_positions r ON r.team_id = tm.team_id AND r.user_id = tm.user_id
                LEFT JOIN chat_messages m ON m.team_id = tm.team_id
                    AND m.channel_position > coalesce(r.last_position, 0)
                    AND m.sender_id <> tm.user_id
                    AND m.timestamp >= tm.joined_at
                WHERE tm.user_id = ?
                GROUP BY tm.team_id
                """, rows -> {
                    Map<String, Long> counts = new HashMap<>();
                    while (rows.next()) counts.put(rows.getString(1), rows.getLong(2));
                    return counts;
                }, userId);
    }
}
