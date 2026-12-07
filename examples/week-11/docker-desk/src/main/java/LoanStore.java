import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Loans in a database reached over JDBC. Which database it is depends only on the URL. */
public class LoanStore {
    /** The SQL standard's code for "unique constraint violated"; PostgreSQL and H2 both use it. */
    private static final String UNIQUE_VIOLATION = "23505";

    private final DeskConfig config;

    public LoanStore(DeskConfig config) {
        this.config = config;
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS loan ("
                    + "item_id VARCHAR(10) PRIMARY KEY, student VARCHAR(50) NOT NULL)");
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot reach the database at " + config.databaseUrl(), e);
        }
    }

    /** Records a loan, or throws IllegalStateException if the item is already lent. */
    public void lend(String itemId, String student) {
        try (Connection connection = connect();
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO loan (item_id, student) VALUES (?, ?)")) {
            insert.setString(1, itemId);
            insert.setString(2, student);
            insert.executeUpdate();
        } catch (SQLException e) {
            if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
                throw new IllegalStateException(itemId + " is already lent", e);
            }
            throw new IllegalStateException("Cannot record the loan of " + itemId, e);
        }
    }

    /** Every loan as "item student", ordered by item. */
    public List<String> loans() {
        try (Connection connection = connect();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT item_id, student FROM loan ORDER BY item_id");
                ResultSet rows = query.executeQuery()) {
            List<String> loans = new ArrayList<>();
            while (rows.next()) {
                loans.add(rows.getString("item_id") + " " + rows.getString("student"));
            }
            return loans;
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read loans", e);
        }
    }

    /** True when the database answers within two seconds. Used by the health check. */
    public boolean isHealthy() {
        try (Connection connection = connect()) {
            return connection.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(config.databaseUrl(), config.databaseUser(), config.databasePassword());
    }
}
