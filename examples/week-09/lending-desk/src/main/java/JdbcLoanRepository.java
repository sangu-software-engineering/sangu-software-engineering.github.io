import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Stores items and loans in a relational database through JDBC. */
public class JdbcLoanRepository implements LoanRepository {
    private final String url;

    public JdbcLoanRepository(String url) {
        this.url = url;
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS item ("
                    + "id VARCHAR(10) PRIMARY KEY, name VARCHAR(100) NOT NULL)");
            // One row per lent item: the primary key makes a second loan of the same item impossible.
            statement.execute("CREATE TABLE IF NOT EXISTS loan ("
                    + "item_id VARCHAR(10) PRIMARY KEY REFERENCES item(id), student VARCHAR(100) NOT NULL)");
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot create the tables", e);
        }
    }

    /** Adds an item to the catalogue. Not part of LoanRepository: the service never adds items. */
    public void addItem(Item item) {
        update("INSERT INTO item (id, name) VALUES (?, ?)", item.id(), item.name());
    }

    @Override
    public List<Item> items() {
        try (Connection connection = connect();
                PreparedStatement query = connection.prepareStatement("SELECT id, name FROM item ORDER BY id");
                ResultSet rows = query.executeQuery()) {
            List<Item> items = new ArrayList<>();
            while (rows.next()) {
                items.add(new Item(rows.getString("id"), rows.getString("name")));
            }
            return items;
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read items", e);
        }
    }

    @Override
    public Optional<Item> item(String id) {
        return items().stream().filter(item -> item.id().equals(id)).findFirst();
    }

    @Override
    public boolean isLent(String itemId) {
        return count("SELECT COUNT(*) FROM loan WHERE item_id = ?", itemId) > 0;
    }

    @Override
    public int loansHeldBy(String student) {
        return count("SELECT COUNT(*) FROM loan WHERE student = ?", student);
    }

    @Override
    public void save(Loan loan) {
        try {
            update("INSERT INTO loan (item_id, student) VALUES (?, ?)", loan.itemId(), loan.student());
        } catch (IllegalStateException e) {
            if (e.getCause() instanceof SQLIntegrityConstraintViolationException) {
                throw new IllegalStateException("Already lent: " + loan.itemId(), e);
            }
            throw e;
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url);
    }

    private int count(String sql, String parameter) {
        try (Connection connection = connect(); PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, parameter);
            try (ResultSet rows = query.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Query failed: " + sql, e);
        }
    }

    private void update(String sql, String first, String second) {
        try (Connection connection = connect(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, first);
            statement.setString(2, second);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Update failed: " + sql, e);
        }
    }
}
