import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoanDeskTest {
    private final User nino = new User("Nino", Role.STUDENT);
    private final User giorgi = new User("Giorgi", Role.STUDENT);
    private final User librarian = new User("Tamar", Role.STAFF);
    private LoanDesk desk;

    @BeforeEach
    void startWithAnEmptyDatabase() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        DeskConfig config = DeskConfig.from(Map.of("DESK_DB_URL", url, "DESK_DB_PASSWORD", "test-only"));
        desk = new LoanDesk(new LoanStore(config));
        desk.lend(librarian, "P-1", "Nino");
    }

    @Test
    void aStudentSeesTheirOwnLoans() {
        assertEquals(List.of("P-1"), desk.loansOf(nino, "Nino"));
    }

    @Test
    void aStudentCannotSeeAnotherStudentsLoans() {
        assertThrows(SecurityException.class, () -> desk.loansOf(giorgi, "Nino"));
    }

    @Test
    void staffCanSeeAnyonesLoans() {
        assertEquals(List.of("P-1"), desk.loansOf(librarian, "Nino"));
    }

    @Test
    void aStudentCannotLendOrMarkReturned() {
        assertThrows(SecurityException.class, () -> desk.lend(nino, "P-2", "Nino"));
        assertThrows(SecurityException.class, () -> desk.markReturned(nino, "P-1"));
    }

    @Test
    void anItemNumberOutsideTheAllowListIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> desk.lend(librarian, "P-1; DROP TABLE loan", "Nino"));
        assertThrows(IllegalArgumentException.class, () -> desk.lend(librarian, "p-1", "Nino"));
    }

    @Test
    void aGeorgianNameIsAccepted() {
        desk.lend(librarian, "L-7", "ნინო ბერიძე");

        assertEquals(List.of("L-7"), desk.loansOf(librarian, "ნინო ბერიძე"));
    }

    @Test
    void aNameThatIsTooLongIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> desk.lend(librarian, "P-2", "N".repeat(51)));
    }
}
