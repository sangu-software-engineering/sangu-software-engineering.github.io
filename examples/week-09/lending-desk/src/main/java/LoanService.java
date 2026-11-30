import java.util.List;
import java.util.NoSuchElementException;

/** The desk's rules. It knows nothing about HTTP and nothing about SQL. */
public class LoanService {
    public static final int MAX_ITEMS_PER_STUDENT = 2;

    private final LoanRepository repository;

    public LoanService(LoanRepository repository) {
        this.repository = repository;
    }

    public List<Item> items() {
        return repository.items();
    }

    public boolean isAvailable(String itemId) {
        return !repository.isLent(itemId);
    }

    /**
     * Lends an item to a student.
     *
     * @throws IllegalArgumentException if the student name is missing
     * @throws NoSuchElementException if the desk has no such item
     * @throws IllegalStateException if the item is lent or the student is at the limit
     */
    public Loan lend(String itemId, String student) {
        if (student == null || student.isBlank()) {
            throw new IllegalArgumentException("A loan needs a student name");
        }
        Item item = repository.item(itemId)
                .orElseThrow(() -> new NoSuchElementException("No such item: " + itemId));
        if (repository.isLent(itemId)) {
            throw new IllegalStateException("Already lent: " + item.name());
        }
        if (repository.loansHeldBy(student) >= MAX_ITEMS_PER_STUDENT) {
            throw new IllegalStateException(student + " already holds " + MAX_ITEMS_PER_STUDENT + " items");
        }
        Loan loan = new Loan(itemId, student);
        repository.save(loan);
        return loan;
    }
}
