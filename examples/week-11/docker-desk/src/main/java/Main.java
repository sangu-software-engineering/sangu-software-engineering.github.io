import java.io.IOException;

/** Reads the configuration, connects to the database, and starts the HTTP server. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws IOException {
        DeskConfig config = DeskConfig.fromEnvironment();
        System.out.println("Starting the lending desk: " + config);
        DeskServer server = new DeskServer(new LoanStore(config), config.port());
        server.start();
        System.out.println("Listening on port " + server.port());
    }
}
