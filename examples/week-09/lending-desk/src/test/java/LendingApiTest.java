import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Integration tests over real HTTP: all three layers and the database, on a free port. */
class LendingApiTest {

    private final HttpClient client = HttpClient.newHttpClient();
    private LendingApi api;

    @BeforeEach
    void startDesk() throws IOException {
        JdbcLoanRepository repository =
                new JdbcLoanRepository("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        repository.addItem(new Item("P-1", "Projector"));
        api = new LendingApi(new LoanService(repository), 0);
        api.start();
    }

    @AfterEach
    void stopDesk() {
        api.stop();
    }

    @Test
    @DisplayName("GET /items lists the equipment and whether it is available")
    void listsItems() throws Exception {
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder(uri("/items")).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertEquals("[{\"id\":\"P-1\",\"name\":\"Projector\",\"available\":true}]", response.body());
    }

    @Test
    @DisplayName("POST /loans answers 201, then 409 for the same item")
    void lendsOnceThenConflicts() throws Exception {
        assertEquals(201, post("item=P-1&student=Nino").statusCode());

        HttpResponse<String> second = post("item=P-1&student=Luka");
        assertEquals(409, second.statusCode());
        assertEquals("{\"error\":\"Already lent: Projector\"}", second.body());
    }

    @Test
    @DisplayName("an unknown item is 404 and a missing student is 400")
    void mapsRefusalsToStatusCodes() throws Exception {
        assertEquals(404, post("item=X-9&student=Nino").statusCode());
        assertEquals(400, post("item=P-1").statusCode());
    }

    private HttpResponse<String> post(String form) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/loans"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + api.port() + path);
    }
}
