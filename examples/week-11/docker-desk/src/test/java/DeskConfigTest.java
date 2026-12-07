import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DeskConfigTest {
    private static final Map<String, String> DATABASE = Map.of(
            "DESK_DB_URL", "jdbc:postgresql://db:5432/desk",
            "DESK_DB_USER", "desk",
            "DESK_DB_PASSWORD", "not-a-real-password");

    @Test
    void readsTheDatabaseSettingsAndDefaultsThePort() {
        DeskConfig config = DeskConfig.from(DATABASE);

        assertEquals(8080, config.port());
        assertEquals("jdbc:postgresql://db:5432/desk", config.databaseUrl());
    }

    @Test
    void refusesToStartWithoutADatabaseUrl() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeskConfig.from(Map.of()));

        assertEquals("Set the environment variable DESK_DB_URL", e.getMessage());
    }

    @Test
    void printsWithoutThePassword() {
        assertEquals("port=8080, database=jdbc:postgresql://db:5432/desk, user=desk, password=****",
                DeskConfig.from(DATABASE).toString());
    }
}
