package com.taskmanager.core;

import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class KanbanMigrationTest {
    @Test void migrationPreservesHistoricRowsAndRejectsUnknownStatus() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:h2:mem:kanban-migration;MODE=PostgreSQL");
             var sql = db.createStatement();
             var migration = getClass().getResourceAsStream("/db/migration/V34__kanban_in_review.sql")) {
            assertThat(migration).isNotNull();
            sql.execute("CREATE TABLE tasks (id INT PRIMARY KEY, status VARCHAR(20) NOT NULL, version BIGINT NOT NULL)");
            var legacy = List.of("PENDING", "IN_PROGRESS", "COMPLETED", "REOPENED", "CANCELLED");
            for (int i=0; i<legacy.size(); i++) sql.executeUpdate("INSERT INTO tasks VALUES ("+i+", '"+legacy.get(i)+"', 7)");
            sql.execute(new String(migration.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            try (var rows=sql.executeQuery("SELECT * FROM tasks ORDER BY id")) {
                for (String status:legacy) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("status")).isEqualTo(status);
                    assertThat(rows.getLong("version")).isEqualTo(7);
                }
                assertThat(rows.next()).isFalse();
            }
            assertThat(sql.executeUpdate("UPDATE tasks SET status='IN_REVIEW', version=version+1 WHERE id=0")).isEqualTo(1);
            assertThatThrownBy(() -> sql.executeUpdate("UPDATE tasks SET status='UNKNOWN' WHERE id=0")).isInstanceOf(SQLException.class);
        }
    }
}
