import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The HTTP layer. It turns requests into service calls and outcomes into
 * status codes, and contains no lending rules of its own.
 */
public class LendingApi {
    private final LoanService service;
    private final HttpServer server;

    public LendingApi(LoanService service, int port) throws IOException {
        this.service = service;
        this.server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/items", this::handleItems);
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

    private void handleItems(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equals("GET")) {
            send(exchange, 405, error("Use GET"));
            return;
        }
        StringBuilder json = new StringBuilder("[");
        for (Item item : service.items()) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append("{\"id\":").append(quote(item.id()))
                    .append(",\"name\":").append(quote(item.name()))
                    .append(",\"available\":").append(service.isAvailable(item.id()))
                    .append('}');
        }
        send(exchange, 200, json.append(']').toString());
    }

    private void handleLoans(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equals("POST")) {
            send(exchange, 405, error("Use POST"));
            return;
        }
        Map<String, String> form = parseForm(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        try {
            Loan loan = service.lend(form.get("item"), form.get("student"));
            send(exchange, 201, "{\"item\":" + quote(loan.itemId()) + ",\"student\":" + quote(loan.student()) + "}");
        } catch (IllegalArgumentException e) {
            send(exchange, 400, error(e.getMessage()));
        } catch (NoSuchElementException e) {
            send(exchange, 404, error(e.getMessage()));
        } catch (IllegalStateException e) {
            send(exchange, 409, error(e.getMessage()));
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

    private static String error(String message) {
        return "{\"error\":" + quote(message) + "}";
    }

    /** A JSON string. Real projects use a JSON library; this example avoids the dependency. */
    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
