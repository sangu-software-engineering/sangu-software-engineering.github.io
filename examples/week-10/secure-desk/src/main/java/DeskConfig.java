import java.util.Map;

/** Settings that must never be committed. They come from the environment the program runs in. */
public record DeskConfig(String databaseUrl, String databasePassword) {

    public static DeskConfig fromEnvironment() {
        return from(System.getenv());
    }

    static DeskConfig from(Map<String, String> environment) {
        String password = environment.get("DESK_DB_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Set DESK_DB_PASSWORD; the password is not stored in the code");
        }
        String url = environment.getOrDefault("DESK_DB_URL", "jdbc:h2:mem:desk;DB_CLOSE_DELAY=-1");
        return new DeskConfig(url, password);
    }

    /** A record prints every field by default. This one must not print the password into a log. */
    @Override
    public String toString() {
        return "DeskConfig[databaseUrl=" + databaseUrl + ", databasePassword=****]";
    }
}
