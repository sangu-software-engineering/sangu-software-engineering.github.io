import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A fake repository for unit tests: real behaviour, no database. */
class InMemoryLoanRepository implements LoanRepository {
    private final Map<String, Item> items = new LinkedHashMap<>();
    private final List<Loan> loans = new ArrayList<>();

    void addItem(Item item) {
        items.put(item.id(), item);
    }

    @Override
    public List<Item> items() {
        return List.copyOf(items.values());
    }

    @Override
    public Optional<Item> item(String id) {
        return Optional.ofNullable(items.get(id));
    }

    @Override
    public boolean isLent(String itemId) {
        return loans.stream().anyMatch(loan -> loan.itemId().equals(itemId));
    }

    @Override
    public int loansHeldBy(String student) {
        return (int) loans.stream().filter(loan -> loan.student().equals(student)).count();
    }

    @Override
    public void save(Loan loan) {
        if (isLent(loan.itemId())) {
            throw new IllegalStateException("Already lent: " + loan.itemId());
        }
        loans.add(loan);
    }
}
