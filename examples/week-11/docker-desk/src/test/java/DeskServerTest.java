import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The whole application over real HTTP on a free port, with H2 standing in for PostgreSQL. */
class DeskServerTest {
    private final HttpClient client = HttpClient.newHttpClient();
    private DeskServer server;

    @BeforeEach
    void start() throws IOException {
        server = new DeskServer(new LoanStore(TestDatabase.config()), 0);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void healthIsOkWhileTheDatabaseAnswers() throws Exception {
        HttpResponse<String> response = get("/health");

        assertEquals(200, response.statusCode());
        assertEquals("ok\n", response.body());
    }

    @Test
    void lendsOnceThenRefusesTheSameItem() throws Exception {
        assertEquals(201, post("item=P-1&student=Nino").statusCode());

        HttpResponse<String> second = post("item=P-1&student=Luka");
        assertEquals(409, second.statusCode());
        assertEquals("P-1 is already lent\n", second.body());
    }

    @Test
    void listsWhatWasLent() throws Exception {
        post("item=P-1&student=Nino");

        assertEquals("P-1 Nino\n", get("/loans").body());
    }

    @Test
    void refusesARequestWithoutAStudent() throws Exception {
        assertEquals(400, post("item=P-1").statusCode());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String form) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/loans"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + server.port() + path);
    }
}
