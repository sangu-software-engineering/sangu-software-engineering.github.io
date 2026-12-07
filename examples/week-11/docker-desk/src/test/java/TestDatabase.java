import java.util.UUID;

/** A fresh in-memory H2 database that behaves like PostgreSQL, so tests need no Docker. */
final class TestDatabase {
    private TestDatabase() {
    }

    static DeskConfig config() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        return new DeskConfig(0, url, "desk", "test-only");
    }
}
