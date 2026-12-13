package com.ordwen.odailyquests.quests.player.progression.storage.sql;

import com.ordwen.odailyquests.enums.SQLQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

class LoadProgressionSQLTest {
    @TempDir Path directory;

    private SQLManager manager(String jdbcUrl) {
        return new SQLManager() {
            @Override
            public Connection getConnection() {
                try {
                    return DriverManager.getConnection(jdbcUrl);
                } catch (SQLException error) {
                    throw new IllegalStateException(error);
                }
            }
        };
    }

    @Test
    void readsPreviousQuestProgressAndCategoryTotalsWithoutPlayerApi() throws Exception {
        String url = "jdbc:sqlite:" + directory.resolve("progress.db");
        try (Connection connection = DriverManager.getConnection(url);
             Statement statement = connection.createStatement()) {
            statement.execute(SQLQuery.SQLITE_CREATE_PLAYER_TABLE.getQuery());
            statement.execute(SQLQuery.SQLITE_CREATE_PROGRESSION_TABLE.getQuery());
            statement.execute(SQLQuery.SQLITE_CREATE_PLAYER_CATEGORY_STATS_TABLE.getQuery());
            statement.execute("INSERT INTO odq_player "
                    + "(player_uuid, player_timestamp, achieved_quests, total_achieved_quests, recent_rerolls) "
                    + "VALUES ('test-uuid', 12345, 1, 7, 2)");
            statement.execute("INSERT INTO odq_progression "
                    + "(player_uuid, player_quest_id, quest_index, category, advancement, "
                    + "required_amount, reward_amount, is_achieved, selected_required) "
                    + "VALUES ('test-uuid', 0, 3, 'tech', 4, 10, 75.5, 0, -1)");
            statement.execute("INSERT INTO odq_player_category_stats "
                    + "(player_uuid, category, total_achieved_quests) VALUES ('test-uuid', 'tech', 7)");
        }

        LoadProgressionSQL.ReadPayload payload =
                new LoadProgressionSQL(manager(url)).readPlayer("test-uuid");
        assertNotNull(payload.player());
        assertEquals(12345L, payload.player().timestamp());
        assertEquals(1, payload.player().achievedQuests());
        assertEquals(7, payload.player().totalAchievedQuests());
        assertEquals(2, payload.player().recentRerolls());
        assertEquals(7, payload.categoryStats().get("tech"));
        assertEquals(1, payload.rows().size());
        var row = payload.rows().getFirst();
        assertEquals(3, row.index());
        assertEquals("tech", row.category());
        assertEquals(4, row.advancement());
        assertEquals(10, row.required());
        assertEquals(75.5, row.reward().doubleValue());
        assertFalse(row.achieved());
        assertEquals(-1, row.selectedRequired());

        assertNull(new LoadProgressionSQL(manager(url)).readPlayer("absent").player());
    }

    @Test
    void sqlReadFailureIsNotTreatedAsANewPlayer() {
        String url = "jdbc:sqlite:" + directory.resolve("missing-tables.db");
        assertThrows(SQLException.class, () ->
                new LoadProgressionSQL(manager(url)).readPlayer("test-uuid"));
    }
}
