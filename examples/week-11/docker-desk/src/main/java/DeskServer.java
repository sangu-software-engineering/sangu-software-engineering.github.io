import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** A small HTTP API in plain text: GET /health, GET /loans, POST /loans. */
public class DeskServer {
    private final LoanStore store;
    private final HttpServer server;

    public DeskServer(LoanStore store, int port) throws IOException {
        this.store = store;
        // No host name: listen on every network interface. Inside a container,
        // "localhost" is the container itself, so a server bound only to it
        // cannot be reached through a published port.
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/health", this::handleHealth);
        server.createContext("/loans", this::handleLoans);
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        if (store.isHealthy()) {
            send(exchange, 200, "ok");
        } else {
            send(exchange, 503, "database unavailable");
        }
    }

    private void handleLoans(HttpExchange exchange) throws IOException {
        switch (exchange.getRequestMethod()) {
            case "GET" -> send(exchange, 200, String.join("\n", store.loans()));
            case "POST" -> lend(exchange);
            default -> send(exchange, 405, "use GET or POST");
        }
    }

    private void lend(HttpExchange exchange) throws IOException {
        Map<String, String> form = parseForm(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        String item = form.get("item");
        String student = form.get("student");
        if (item == null || item.isBlank() || student == null || student.isBlank()) {
            send(exchange, 400, "send item and student");
            return;
        }
        try {
            store.lend(item, student);
            send(exchange, 201, item + " lent to " + student);
        } catch (IllegalStateException e) {
            send(exchange, 409, e.getMessage());
        }
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> form = new HashMap<>();
        for (String pair : body.split("&")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                form.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
            }
        }
        return form;
    }

    private static void send(HttpExchange exchange, int status, String text) throws IOException {
        byte[] body = (text + "\n").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
