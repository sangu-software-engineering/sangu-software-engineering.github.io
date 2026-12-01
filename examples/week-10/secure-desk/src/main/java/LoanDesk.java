import java.util.List;
import java.util.regex.Pattern;

/**
 * Who may do what at the lending desk. Every public method checks the caller
 * and the input before anything reaches the database, and refuses by default.
 */
public class LoanDesk {
    /** An allow-list: one capital letter, a hyphen, and up to three digits, such as P-1. */
    private static final Pattern ITEM_ID = Pattern.compile("[A-Z]-[0-9]{1,3}");
    /** Letters in any alphabet, so Georgian names pass, plus spaces, hyphens, and apostrophes. */
    private static final Pattern NAME = Pattern.compile("\\p{L}[\\p{L} '-]{0,49}");

    private final LoanStore store;

    public LoanDesk(LoanStore store) {
        this.store = store;
    }

    /** Only staff record loans, so a student cannot lend equipment to themselves. */
    public void lend(User caller, String itemId, String student) {
        requireStaff(caller, "lend equipment");
        requireItemId(itemId);
        requireName(student);
        store.lend(itemId, student);
    }

    /** Students may see their own loans; staff may see anyone's. */
    public List<String> loansOf(User caller, String student) {
        requireName(student);
        if (caller.role() != Role.STAFF && !caller.name().equals(student)) {
            throw new SecurityException(caller.name() + " may not see the loans of another student");
        }
        return store.itemsLentTo(student);
    }

    /** Only staff mark items as returned. */
    public void markReturned(User caller, String itemId) {
        requireStaff(caller, "mark items as returned");
        requireItemId(itemId);
        store.remove(itemId);
    }

    private static void requireStaff(User caller, String action) {
        if (caller.role() != Role.STAFF) {
            throw new SecurityException("Only staff may " + action);
        }
    }

    private static void requireItemId(String itemId) {
        if (itemId == null || !ITEM_ID.matcher(itemId).matches()) {
            throw new IllegalArgumentException("Not an item number: " + itemId);
        }
    }

    private static void requireName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Not a valid name");
        }
    }
}
