import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Unit tests: the rules alone, with a fake repository and no database. */
class LoanServiceTest {

    private LoanService service;

    @BeforeEach
    void createDesk() {
        InMemoryLoanRepository repository = new InMemoryLoanRepository();
        repository.addItem(new Item("P-1", "Projector"));
        repository.addItem(new Item("L-1", "Laptop"));
        repository.addItem(new Item("C-1", "Camera"));
        service = new LoanService(repository);
    }

    @Test
    @DisplayName("an available item is lent")
    void lendsAnAvailableItem() {
        assertEquals(new Loan("P-1", "Nino"), service.lend("P-1", "Nino"));
        assertFalse(service.isAvailable("P-1"));
    }

    @Test
    @DisplayName("an item that is out cannot be lent again")
    void refusesAnItemThatIsOut() {
        service.lend("P-1", "Nino");
        IllegalStateException refused =
                assertThrows(IllegalStateException.class, () -> service.lend("P-1", "Luka"));
        assertEquals("Already lent: Projector", refused.getMessage());
    }

    @Test
    @DisplayName("an unknown item is reported as missing")
    void refusesAnUnknownItem() {
        assertThrows(NoSuchElementException.class, () -> service.lend("X-9", "Nino"));
    }

    @Test
    @DisplayName("a student may hold two items, not three")
    void limitsItemsPerStudent() {
        service.lend("P-1", "Nino");
        service.lend("L-1", "Nino");
        IllegalStateException refused =
                assertThrows(IllegalStateException.class, () -> service.lend("C-1", "Nino"));
        assertEquals("Nino already holds 2 items", refused.getMessage());
    }

    @Test
    @DisplayName("a loan needs a student name")
    void refusesABlankStudent() {
        assertThrows(IllegalArgumentException.class, () -> service.lend("P-1", " "));
    }
}
