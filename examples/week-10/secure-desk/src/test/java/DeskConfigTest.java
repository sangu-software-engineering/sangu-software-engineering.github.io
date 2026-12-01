import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.junit.jupiter.api.Test;

class DeskConfigTest {

    @Test
    void theProgramRefusesToStartWithoutAPassword() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DeskConfig.from(Map.of()));

        assertEquals("Set DESK_DB_PASSWORD; the password is not stored in the code", e.getMessage());
    }

    @Test
    void printingTheConfigDoesNotPrintThePassword() {
        DeskConfig config = DeskConfig.from(Map.of("DESK_DB_PASSWORD", "s3cret-value"));

        assertFalse(config.toString().contains("s3cret-value"));
        assertEquals("DeskConfig[databaseUrl=jdbc:h2:mem:desk;DB_CLOSE_DELAY=-1, databasePassword=****]",
                config.toString());
    }
}
