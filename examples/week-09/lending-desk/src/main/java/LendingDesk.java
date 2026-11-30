import java.io.IOException;

/** Wires the three layers together and starts the server. */
public class LendingDesk {

    public static void main(String[] args) throws IOException {
        JdbcLoanRepository repository = new JdbcLoanRepository("jdbc:h2:mem:lending;DB_CLOSE_DELAY=-1");
        repository.addItem(new Item("P-1", "Projector"));
        repository.addItem(new Item("L-1", "Laptop"));
        repository.addItem(new Item("C-1", "Camera"));

        LendingApi api = new LendingApi(new LoanService(repository), 8080);
        api.start();
        System.out.println("Lending desk running on http://localhost:" + api.port() + "/items");
    }
}
