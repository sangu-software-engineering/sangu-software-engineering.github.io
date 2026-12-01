import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Loans in a database. Every value reaches SQL as a parameter, never as part of the query text. */
public class LoanStore {
    private final DeskConfig config;

    public LoanStore(DeskConfig config) {
        this.config = config;
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS loan ("
                    + "item_id VARCHAR(10) PRIMARY KEY, student VARCHAR(50) NOT NULL)");
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot create the table", e);
        }
    }

    public void lend(String itemId, String student) {
        try (Connection connection = connect();
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO loan (item_id, student) VALUES (?, ?)")) {
            insert.setString(1, itemId);
            insert.setString(2, student);
            insert.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot record the loan of " + itemId, e);
        }
    }

    public List<String> itemsLentTo(String student) {
        try (Connection connection = connect();
                PreparedStatement query = connection.prepareStatement(
                        "SELECT item_id FROM loan WHERE student = ? ORDER BY item_id")) {
            query.setString(1, student);
            try (ResultSet rows = query.executeQuery()) {
                List<String> items = new ArrayList<>();
                while (rows.next()) {
                    items.add(rows.getString("item_id"));
                }
                return items;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read loans", e);
        }
    }

    public void remove(String itemId) {
        try (Connection connection = connect();
                PreparedStatement delete = connection.prepareStatement("DELETE FROM loan WHERE item_id = ?")) {
            delete.setString(1, itemId);
            delete.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot remove the loan of " + itemId, e);
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(config.databaseUrl(), "desk", config.databasePassword());
    }
}
