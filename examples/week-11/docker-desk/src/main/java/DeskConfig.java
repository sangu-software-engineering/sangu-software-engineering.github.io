import java.util.Map;

/**
 * Everything that changes between a laptop, a container, and a server.
 * None of it is in the code: it comes from environment variables.
 */
public record DeskConfig(int port, String databaseUrl, String databaseUser, String databasePassword) {

    public static DeskConfig fromEnvironment() {
        return from(System.getenv());
    }

    static DeskConfig from(Map<String, String> environment) {
        return new DeskConfig(
                Integer.parseInt(environment.getOrDefault("PORT", "8080")),
                required(environment, "DESK_DB_URL"),
                required(environment, "DESK_DB_USER"),
                required(environment, "DESK_DB_PASSWORD"));
    }

    private static String required(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set the environment variable " + name);
        }
        return value;
    }

    /** Safe to print in a log: the password is masked. */
    @Override
    public String toString() {
        return "port=" + port + ", database=" + databaseUrl + ", user=" + databaseUser + ", password=****";
    }
}
