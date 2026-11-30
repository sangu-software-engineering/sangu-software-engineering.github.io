import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Integration tests: the repository against a real database, created fresh for each test. */
class JdbcLoanRepositoryTest {

    private JdbcLoanRepository repository;

    @BeforeEach
    void createDatabase() {
        repository = new JdbcLoanRepository("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        repository.addItem(new Item("P-1", "Projector"));
        repository.addItem(new Item("L-1", "Laptop"));
    }

    @Test
    @DisplayName("items are read back in order")
    void readsItems() {
        assertEquals(List.of(new Item("L-1", "Laptop"), new Item("P-1", "Projector")), repository.items());
    }

    @Test
    @DisplayName("a saved loan is visible to the next query")
    void savesALoan() {
        assertFalse(repository.isLent("P-1"));
        repository.save(new Loan("P-1", "Nino"));
        assertTrue(repository.isLent("P-1"));
        assertEquals(1, repository.loansHeldBy("Nino"));
    }

    @Test
    @DisplayName("the database itself refuses a second loan of the same item")
    void primaryKeyRefusesADoubleLoan() {
        repository.save(new Loan("P-1", "Nino"));
        IllegalStateException refused =
                assertThrows(IllegalStateException.class, () -> repository.save(new Loan("P-1", "Luka")));
        assertEquals("Already lent: P-1", refused.getMessage());
    }
}
