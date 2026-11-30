import java.util.List;
import java.util.Optional;

/**
 * Where items and loans are stored. The service depends on this interface,
 * so it never learns whether the data lives in a database or in memory.
 */
public interface LoanRepository {

    List<Item> items();

    Optional<Item> item(String id);

    boolean isLent(String itemId);

    int loansHeldBy(String student);

    /** @throws IllegalStateException if the item is already lent */
    void save(Loan loan);
}
