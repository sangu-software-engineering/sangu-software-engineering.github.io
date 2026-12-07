import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LoanStoreTest {
    private final LoanStore store = new LoanStore(TestDatabase.config());

    @Test
    void listsLoansInItemOrder() {
        store.lend("P-2", "Giorgi");
        store.lend("L-1", "ნინო");

        assertEquals(List.of("L-1 ნინო", "P-2 Giorgi"), store.loans());
    }

    @Test
    void refusesToLendAnItemTwice() {
        store.lend("P-1", "Nino");

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> store.lend("P-1", "Luka"));
        assertEquals("P-1 is already lent", e.getMessage());
    }

    @Test
    void reportsHealthyWhileTheDatabaseAnswers() {
        assertTrue(store.isHealthy());
    }
}
