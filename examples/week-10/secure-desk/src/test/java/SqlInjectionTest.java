import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Shows why LoanStore never glues input into SQL text. */
class SqlInjectionTest {
    private static final String ATTACK = "x' OR '1'='1";
    private DeskConfig config;
    private LoanStore store;

    @BeforeEach
    void storeThreeLoans() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        config = DeskConfig.from(Map.of("DESK_DB_URL", url, "DESK_DB_PASSWORD", "test-only"));
        store = new LoanStore(config);
        store.lend("P-1", "Nino");
        store.lend("L-7", "Giorgi");
        store.lend("C-3", "Ana");
    }

    @Test
    void aQueryBuiltByConcatenationLeaksEveryRow() throws SQLException {
        // The mistake: the input becomes part of the SQL text.
        String sql = "SELECT item_id FROM loan WHERE student = '" + ATTACK + "' ORDER BY item_id";

        assertEquals(List.of("C-3", "L-7", "P-1"), run(sql));
    }

    @Test
    void aPreparedStatementTreatsTheSameInputAsAPlainName() {
        assertEquals(List.of(), store.itemsLentTo(ATTACK));
    }

    private List<String> run(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                        config.databaseUrl(), "desk", config.databasePassword());
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            List<String> items = new ArrayList<>();
            while (rows.next()) {
                items.add(rows.getString("item_id"));
            }
            return items;
        }
    }
}
