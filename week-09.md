---
layout: lesson
title: Architecture and component interactions
description: Split a small equipment-lending desk into an HTTP API, a service that holds the rules, and a JDBC repository; follow one request through them; and judge the design by its quality attributes.
permalink: /lessons/week-09/
key: architecture
category_label: Architecture
language: Java, HTTP and SQL
format: Chapter + worked system + exercises
reading_time: 40
before_next_week: "Bring the lending desk or your own layered project running locally; security tools are not assumed."
---

## Learning goals
{: #learning-goals }

By the end of this chapter, you should be able to:

- Say what makes a decision architectural, and describe a system through its module, component-and-connector, and allocation views.
- Split an application into layers and keep its dependencies pointing one way.
- Read and write a small HTTP API: resources, methods, and status codes.
- Store and read data through JDBC with parameterised statements.
- Draw one request as a sequence diagram that matches the code.
- Tell unit tests from integration tests, and say what each one can and cannot catch.
- Judge a design by its quality attributes — reliability, availability, scalability, and the rest — and record a decision so that the next person knows why.

**Starting point:** classes, interfaces, and composition ({% include week.html key="design" %}), JUnit tests and test doubles ({% include week.html key="testing" %}), and a Maven build that runs on GitHub ({% include week.html key="quality" %}). New this week: an HTTP server and a database, both of which come from the JDK or Maven — nothing to install.

## The lending desk
{: #scenario }

The campus IT desk lends projectors, laptops, and cameras. Today a spreadsheet tracks who has what, and twice this month two students were promised the same projector for the same afternoon. The desk wants a small service: students' phones and the desk's own screen should both be able to ask what is available and record a loan.

Three rules come from the desk:

1. An item can be lent to one student at a time.
2. A student may hold at most two items.
3. A loan needs a student's name and an item the desk actually owns.

Last week the print desk's rule fitted in one method. This rule does not, and not because it is complicated: it needs **data that outlives a single call**, and **callers on other machines**. Those two facts force decisions that no single class can make — and those decisions are this chapter.

Ask the class before reading on: if two phones send "lend me P-1" at the same moment, which part of the system should guarantee that only one wins?

## What architecture is
{: #what-is-architecture }

**Architecture** is the set of decisions that are expensive to change later. Which parts the system has, how they talk to each other, where the data lives, what runs where. Renaming a method is design; deciding that the rules must never know about HTTP is architecture, because undoing it later means touching everything.

Architecture is described through **views**, because no single picture can answer every question. Three views cover most of what a team argues about:

| View | Question it answers | For the lending desk |
| --- | --- | --- |
| Module view | How is the *code* organised, and what may depend on what? | four classes in three layers, one interface |
| Component-and-connector view | Which *running* parts exist, and how do they communicate? | a client, the desk process, the database; HTTP and JDBC |
| Allocation view | Which machine or container runs each part? | one JVM on one laptop — until {% include week.html key="docker" %} |

The views are about the same system; they answer different questions. A design argument that keeps going in circles is often two people looking at different views.

## Layers, and the direction of dependencies
{: #layers }

The desk is split into three **layers**, each with one job:

- The **API layer** speaks HTTP: it reads requests and writes responses.
- The **service layer** holds the desk's rules: what may be lent to whom.
- The **repository layer** stores and reads data: it speaks SQL to the database.

The module view shows what each part knows about:

```mermaid
classDiagram
    class LendingApi
    class LoanService
    class LoanRepository {
        <<interface>>
    }
    class JdbcLoanRepository
    class InMemoryLoanRepository
    LendingApi --> LoanService : calls
    LoanService --> LoanRepository : calls
    LoanRepository <|.. JdbcLoanRepository
    LoanRepository <|.. InMemoryLoanRepository
```

The one rule that keeps layers useful: **dependencies point downwards only**. The API knows the service; the service knows the repository *interface*; nothing knows the API. And the service depends on `LoanRepository`, not on the JDBC class — dependency inversion from {% include week.html key="design" %}, now doing architectural work. That is what lets the tests swap in `InMemoryLoanRepository`, a fake that lives in the test code.

What goes wrong without the rule is easy to predict. SQL inside the HTTP handler means the rules cannot be tested without a database. An HTTP status code inside the service means the same rules cannot be reused by a command-line tool or a scheduled job. Every leak is a reason to change in the wrong place — the coupling from {% include week.html key="design" %}, at system scale.

## Components and connectors
{: #components }

The module view is about code. At run time the picture is different: there is a client on another machine, one Java process, and a database, joined by **connectors** — HTTP between client and server, method calls inside the process, JDBC to the database.

```mermaid
flowchart TD
    C(["Phone, browser, or curl"]) -- "HTTP" --> API["LendingApi"]
    subgraph process["Lending desk: one Java process"]
        API -- "method calls" --> S["LoanService"]
        S -- "method calls" --> R["JdbcLoanRepository"]
        R -- "JDBC and SQL" --> DB[("H2 database, in memory")]
    end
```

That picture is a **sketch** of a component-and-connector view. UML's component diagram draws components as rectangles with a small component icon and shows interfaces as lollipop and socket symbols; Mermaid cannot draw those, so the drawing above is a labelled flowchart. As in {% include week.html key="requirements" %}, call it what it is.

The connectors matter more than the boxes. A method call is fast and either works or throws. An HTTP call crosses a network: it can be slow, lost, or repeated, and the two ends may be different versions of the software. Most of what is hard about distributed systems lives on the arrows, not inside the components.

## HTTP in one page
{: #http }

HTTP is how most programs talk across a network. A **client** sends a **request** to a **resource** named by a URL; the **server** answers with a **response**.

A request has a **method** that says what the client wants:

| Method | Meaning | In this desk |
| --- | --- | --- |
| `GET` | read a resource; changes nothing | `GET /items` lists the equipment |
| `POST` | create something or start an action | `POST /loans` records a loan |
| `PUT`, `DELETE` | replace or remove a resource | not used yet — returning an item would be `DELETE /loans/P-1` |

A response has a **status code**, and the first digit is the headline: `2xx` it worked, `4xx` the client asked for something wrong, `5xx` the server failed.

| Status | Meaning | When the desk sends it |
| --- | --- | --- |
| `200 OK` | here is what you asked for | the item list |
| `201 Created` | the thing you asked for now exists | a loan was recorded |
| `400 Bad Request` | the request itself is malformed | no student name |
| `404 Not Found` | no such resource | an item the desk does not own |
| `405 Method Not Allowed` | wrong method for this resource | `GET /loans` |
| `409 Conflict` | valid, but it contradicts the current state | the item is already out |
| `500 Internal Server Error` | the server broke | a bug or a dead database |

HTTP is **stateless**: each request carries everything the server needs. The server does not remember that this phone asked a moment ago; whatever must be remembered goes into the database. That one property is what later lets you run several copies of a server behind one address.

`curl`, which comes with Windows, macOS, and Git Bash, sends requests from a terminal and is the quickest way to explore an API.

## The API layer
{: #api-layer }

The JDK includes a small HTTP server, `com.sun.net.httpserver.HttpServer`, which is enough for a desk and keeps every line visible. Real projects use a framework that does the same work with annotations; the responsibilities are identical.

The handler for `POST /loans` reads the form, calls the service, and translates the outcome into a status code:

```java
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
```

Notice what is *not* there: no rule about two items, no SQL, no check that the projector is free. The handler knows HTTP and nothing else, and the exception types it catches are the same contract that {% include week.html key="requirements" %} and {% include week.html key="testing" %} gave them: argument wrong, thing missing, state forbids it. The whole class is [LendingApi.java]({{ '/examples/week-09/lending-desk/src/main/java/LendingApi.java' | relative_url }}).

## The service layer
{: #service-layer }

The service is where the desk's three rules live, and only there. Download [LoanService.java]({{ '/examples/week-09/lending-desk/src/main/java/LoanService.java' | relative_url }}):

{% highlight java %}
{% include_relative examples/week-09/lending-desk/src/main/java/LoanService.java %}
{% endhighlight %}

Read it as the requirements from [the scenario](#scenario), in order. It imports nothing from `com.sun.net.httpserver` and nothing from `java.sql`. A command-line tool, a nightly job, or a different web framework could call `lend` tomorrow without touching a line of it — and the unit tests do exactly that.

## The repository and JDBC
{: #jdbc }

**JDBC** is Java's standard interface to relational databases. Your code uses only `java.sql` types — `Connection`, `PreparedStatement`, `ResultSet` — and a **driver** for the specific database does the rest. That is why the POM gives H2 `runtime` scope ({% include week.html key="build-tools" %}): the code never names it, so it is needed only when the program runs.

{% highlight xml %}
{% include_relative examples/week-09/lending-desk/pom.xml %}
{% endhighlight %}

H2 runs inside the Java process, so there is no server to install. The URL `jdbc:h2:mem:lending;DB_CLOSE_DELAY=-1` asks for an in-memory database called `lending` that lives as long as the process does.

The tables are created when the repository starts. One comment carries a decision the whole system relies on:

```java
// One row per lent item: the primary key makes a second loan of the same item impossible.
statement.execute("CREATE TABLE IF NOT EXISTS loan ("
        + "item_id VARCHAR(10) PRIMARY KEY REFERENCES item(id), student VARCHAR(100) NOT NULL)");
```

Every query uses a `PreparedStatement` with `?` for the values:

```java
@Override
public boolean isLent(String itemId) {
    return count("SELECT COUNT(*) FROM loan WHERE item_id = ?", itemId) > 0;
}

private int count(String sql, String parameter) {
    try (Connection connection = connect(); PreparedStatement query = connection.prepareStatement(sql)) {
        query.setString(1, parameter);
        try (ResultSet rows = query.executeQuery()) {
            rows.next();
            return rows.getInt(1);
        }
    } catch (SQLException e) {
        throw new IllegalStateException("Query failed: " + sql, e);
    }
}
```

Two habits in those lines are not style. **Parameters, never concatenation**: building SQL by gluing a student's name into the string lets a carefully chosen name rewrite the query, which is the subject of {% include week.html key="security" %}. And **try-with-resources** closes the connection and statement even when a query throws; leaked connections are how a server that works on Monday stops answering on Thursday.

The whole class is [JdbcLoanRepository.java]({{ '/examples/week-09/lending-desk/src/main/java/JdbcLoanRepository.java' | relative_url }}), and [LendingDesk.java]({{ '/examples/week-09/lending-desk/src/main/java/LendingDesk.java' | relative_url }}) wires the three layers together and starts the server.

## One request, end to end
{: #one-request }

Here is the `POST /loans` request from the scenario, as the code actually runs it. Mermaid draws UML sequence diagrams properly, so unlike the component sketch, this is a real interaction diagram:

```mermaid
---
config:
  sequence:
    actorMargin: 24
---
sequenceDiagram
    actor Student
    participant API as LendingApi
    participant S as LoanService
    participant R as Repository
    participant DB as H2
    Student->>API: POST /loans
    API->>S: lend(P-1, Luka)
    S->>R: item(P-1)
    R->>DB: SELECT ... FROM item
    S->>R: isLent(P-1)
    R->>DB: SELECT COUNT(*) ...
    alt the projector is free
        S->>R: loansHeldBy(Luka)
        S->>R: save(loan)
        R->>DB: INSERT INTO loan
        API-->>Student: 201 Created
    else already lent
        S-->>API: IllegalStateException
        API-->>Student: 409 Conflict
    end
```

Run `LendingDesk` from your IDE, which reads the POM and puts H2 on the classpath for you — or from a terminal with the `dependency:build-classpath` trick from {% include week.html key="build-tools" %} — and the diagram becomes a terminal session. This is real output from the example, with only the `Date` headers removed:

```text
$ curl -s http://localhost:8080/items
[{"id":"C-1","name":"Camera","available":true},{"id":"L-1","name":"Laptop","available":true},{"id":"P-1","name":"Projector","available":true}]

$ curl -i -d "item=P-1&student=Nino" http://localhost:8080/loans
HTTP/1.1 201 Created
Content-type: application/json; charset=utf-8
Content-length: 31

{"item":"P-1","student":"Nino"}

$ curl -i -d "item=P-1&student=Luka" http://localhost:8080/loans
HTTP/1.1 409 Conflict
Content-type: application/json; charset=utf-8
Content-length: 35

{"error":"Already lent: Projector"}

$ curl -i -d "item=X-9&student=Luka" http://localhost:8080/loans
HTTP/1.1 404 Not Found
Content-type: application/json; charset=utf-8
Content-length: 29

{"error":"No such item: X-9"}

$ curl -s http://localhost:8080/items
[{"id":"C-1","name":"Camera","available":true},{"id":"L-1","name":"Laptop","available":true},{"id":"P-1","name":"Projector","available":false}]
```

The diagram also shows something the code hides well: `item("P-1")` reads *every* item to find one. Three rows cost nothing; thirty thousand would make every loan slow. A sequence diagram is often where a performance problem first becomes visible, before anybody measures it.

## Integration tests
{: #integration-tests }

{% include week.html key="testing" cap=true %} tested one class at a time. A layered system needs a second kind: **integration tests**, which check that parts work *together* — the SQL matches the tables, the status codes match the exceptions.

The example has three test classes, one per level:

| Test class | What runs | What only it can catch | Time |
| --- | --- | --- | --- |
| `LoanServiceTest` | the service, with a fake repository | a wrong rule | 0.015 s for five tests |
| `JdbcLoanRepositoryTest` | the repository against a real H2 database | wrong SQL, a missing constraint | 0.39 s for three |
| `LendingApiTest` | all three layers over real HTTP on a free port | a wrong status code or response shape | 0.50 s for three |

The times are from a real run, and the ratio is the argument for the shape of a test suite: rules are checked fast and often, connections slower and less often. Each level catches something the others cannot. The fake repository can never tell you that the primary key exists — only the database can:

```java
@Test
@DisplayName("the database itself refuses a second loan of the same item")
void primaryKeyRefusesADoubleLoan() {
    repository.save(new Loan("P-1", "Nino"));
    IllegalStateException refused =
            assertThrows(IllegalStateException.class, () -> repository.save(new Loan("P-1", "Luka")));
    assertEquals("Already lent: P-1", refused.getMessage());
}
```

And only a test that sends real requests checks that the outcome reaches the client as the right status:

```java
@Test
@DisplayName("POST /loans answers 201, then 409 for the same item")
void lendsOnceThenConflicts() throws Exception {
    assertEquals(201, post("item=P-1&student=Nino").statusCode());

    HttpResponse<String> second = post("item=P-1&student=Luka");
    assertEquals(409, second.statusCode());
    assertEquals("{\"error\":\"Already lent: Projector\"}", second.body());
}
```

Two details keep integration tests as trustworthy as unit tests. Each test creates **its own database** with a random name, so no test sees another's loans. And the server starts on **port 0**, which asks the operating system for any free port, so tests never collide with a desk already running on 8080 — or with each other on a shared build server.

```text
[INFO] Running JdbcLoanRepositoryTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.386 s -- in JdbcLoanRepositoryTest
[INFO] Running LendingApiTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.498 s -- in LendingApiTest
[INFO] Running LoanServiceTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.015 s -- in LoanServiceTest
[INFO] Tests run: 11, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

[Service tests]({{ '/examples/week-09/lending-desk/src/test/java/LoanServiceTest.java' | relative_url }}) · [Repository tests]({{ '/examples/week-09/lending-desk/src/test/java/JdbcLoanRepositoryTest.java' | relative_url }}) · [HTTP tests]({{ '/examples/week-09/lending-desk/src/test/java/LendingApiTest.java' | relative_url }}) · [The fake repository]({{ '/examples/week-09/lending-desk/src/test/java/InMemoryLoanRepository.java' | relative_url }})

## Quality attributes
{: #quality-attributes }

The desk *works*. Whether it is *good* depends on qualities that no single test checks: how it behaves under load, under failure, and under change. {% include week.html key="requirements" cap=true %} called these quality requirements; at system level they are **quality attributes**, and they are what architecture is mostly for.

A quality attribute is only useful as a **scenario** you can check: a stimulus, the conditions, and a measurable response. "Reliable" is a wish; this is a requirement:

> When two students request the same item within the same second, exactly one loan is recorded and the other request receives 409 — every time.

Here is the desk judged honestly against the attributes the course cares about:

| Attribute | Question | The desk today |
| --- | --- | --- |
| Reliability | Does it keep giving correct answers? | The service checks before saving, but two simultaneous requests can both pass the check. The primary key is what guarantees the scenario above: the second insert fails and becomes a 409. |
| Availability | Is it there when needed? | One process. If it stops, the desk is down — and an in-memory database loses every loan on restart. |
| Scalability | Can it handle more load by adding resources? | The API is stateless, which is the hard part. The database lives inside the process, so a second copy of the server would have a second, different set of loans. |
| Performance | How fast, under what load? | Fine for a desk. `item()` reads every row, and every query opens a new connection; both matter at thousands of requests. |
| Maintainability and testability | Can it change safely? | Layers and the repository interface keep the rules testable in milliseconds. |
| Security | Who may do what? | Parameterised SQL closes one hole; anyone can still lend anything to anyone. That is {% include week.html key="security" %}. |

Attributes trade against each other. The embedded database buys simplicity and fast tests and costs availability and scalability. Neither column is wrong; the mistake is making the trade without noticing — which is what the next section prevents.

## Recording decisions
{: #decisions }

Six months from now, someone will ask why the desk uses an in-memory database, and the person who knew will have graduated. An **architecture decision record** (ADR) answers before anyone asks: one short file per decision, kept in the repository beside the code, never rewritten — a later decision supersedes an earlier one.

Download [0001-embedded-database.md]({{ '/examples/week-09/lending-desk/docs/adr/0001-embedded-database.md' | relative_url }}):

{% highlight markdown %}
{% include_relative examples/week-09/lending-desk/docs/adr/0001-embedded-database.md %}
{% endhighlight %}

The format is deliberately small: **context** (the forces at the time), **decision** (what was chosen), and **consequences** — including the bad ones. An ADR that lists only benefits is a sales pitch. The last line says when to revisit, which is how architecture stays honest about being provisional: in {% include week.html key="docker" %}, the database moves out of the process, and ADR 2 will record that.

## The build on every push
{: #ci }

The example gets the same treatment as last week's print desk. A workflow in this repository, `.github/workflows/lending-desk.yml`, runs `mvn clean verify` inside `examples/week-09/lending-desk` whenever those files change, so all eleven tests — including the ones that start a database and an HTTP server — run on a fresh machine for every pull request. Integration tests are exactly the kind that "pass on my machine" for accidental reasons, such as a desk you left running on port 8080, which is why they belong in CI. [Workflow source]({{ site.repository_url }}/blob/main/.github/workflows/lending-desk.yml) · [Runs on GitHub]({{ site.repository_url }}/actions/workflows/lending-desk.yml)

## Check your understanding
{: #check-understanding }

<details markdown="1">
<summary>Why is "the service must not know about HTTP" an architectural decision rather than a design detail?</summary>

Because it is expensive to reverse. Once status codes or request objects appear inside the rules, every rule is tied to one way of calling it, and separating them later means touching all of them. Decisions whose cost grows with every line written on top of them are what architecture is.

</details>

<details markdown="1">
<summary>The service checks `isLent` before saving. Why does the database also need a primary key on `item_id`?</summary>

Because two requests can arrive at the same moment, both run the check, both see "free", and both try to save. Only one place sees the two inserts in order: the database. The service's check gives a friendly answer in the normal case; the constraint guarantees correctness in the rare one.

</details>

<details markdown="1">
<summary>Which status code should the desk send when a student who already holds two items asks for a third, and why not 400?</summary>

`409 Conflict`. The request is well formed and would be fine for another student; it conflicts with the current state of the data. `400` means the request itself is malformed, such as a missing name, and would mislead a client into thinking it built the request wrongly.

</details>

<details markdown="1">
<summary>What can `LoanServiceTest` never tell you, however many cases it has?</summary>

Anything about the real database or the real HTTP layer: wrong SQL, a missing constraint, a misspelled column, a status code mapped to the wrong exception. It runs against a fake. That is why it is fast, and why the integration tests exist.

</details>

<details markdown="1">
<summary>The API is stateless. Why can't you simply run two copies of the desk to double its capacity?</summary>

Because the state did not disappear; it moved into a database that lives inside each process. Two copies would hold two separate sets of loans and happily lend the same projector twice. Scaling out needs the database to become one shared service that every copy talks to.

</details>

<details markdown="1">
<summary>What belongs in an ADR's "consequences", and why include the bad ones?</summary>

Everything the decision makes easier and everything it makes harder or rules out. The bad consequences are the useful part: they tell the next person what you knowingly accepted and under which conditions the decision should be revisited, so they do not mistake a deliberate trade for an accident.

</details>

## Your turn
{: #your-turn }

### Run it and break it on purpose

1. Download the project, run `mvn verify`, and start the desk. Reproduce the curl session from [One request, end to end](#one-request).
2. Lend two items to one student, then ask for a third. Which status comes back, and which layer decided it?
3. Remove `PRIMARY KEY` from the `loan` table and run the tests. Which test fails, and why does `LoanServiceTest` stay green?
4. Put it back, and explain in two sentences why the service's check alone is not enough.

<details markdown="1">
<summary>What you should find</summary>

The third item is refused with `409` and `"Nino already holds 2 items"`, decided by `LoanService` — the API only translated the exception. Without the primary key, `primaryKeyRefusesADoubleLoan` fails: the second insert succeeds and nothing throws. The service tests stay green because they never touch a database; their fake enforces the rule itself, which is exactly why a fake cannot prove anything about the real constraint.

</details>

### Add a resource

The desk wants students to return items.

1. Design the request: method, URL, and every status code it can return. Write them down before coding.
2. Add `returnItem` to the service, with its own refusals, and the matching method to `LoanRepository` and both implementations.
3. Add the handler to the API layer only after the service tests pass.
4. Write one test at each level: service, repository, HTTP.
5. Draw the sequence diagram for a successful return, and check it against the code.

<details markdown="1">
<summary>One reasonable design</summary>

`DELETE /loans/P-1` returns `204 No Content` when the loan existed and is removed, `404 Not Found` when the item is not lent at all, and `405` for other methods on that path. The rule "you can only return what is out" lives in the service; the repository gains `delete(itemId)`, implemented with `DELETE FROM loan WHERE item_id = ?`.

The order in steps 2 and 3 is the layering doing its job: the rule is finished and tested before any HTTP exists, so the handler is a translation exercise and nothing more.

</details>

### Write the next decision

1. Write ADR 2 for the desk: "Move the database out of the application process." Use the same three headings.
2. List at least two consequences that make life harder, not only easier.
3. Name the quality attributes the decision improves and the ones it costs, using the table in [Quality attributes](#quality-attributes).
4. Say what would make you revisit it.

<details markdown="1">
<summary>What a good ADR 2 contains</summary>

Context: one process cannot be scaled out or restarted without losing loans. Decision: a database server shared by every copy of the desk. Good consequences: loans survive restarts, several copies can run, availability can improve. Costs: a second thing to run, configure, back up, and keep secure; tests need a database service or remain on H2 and risk differences; connections now cross a network and can fail. Revisit if the desk stays small enough that one process is plenty — some decisions are best reversed.

</details>

## Summary and key terms
{: #summary }

- Architecture is the decisions that are expensive to change. Describe it through views: module, component-and-connector, and allocation.
- Layers give each part one job — HTTP, rules, storage — and dependencies point one way. The service depends on a repository interface, which is what makes it testable and reusable.
- HTTP is stateless requests to resources: methods say what the client wants, status codes say what happened, and `4xx` blames the request while `5xx` blames the server.
- JDBC reaches a database through `java.sql` and a runtime driver. Always parameters, always try-with-resources.
- A sequence diagram drawn from real code shows how a request travels — and where it does too much work.
- Unit tests check rules fast against fakes; integration tests check that the real parts connect. Each catches what the other cannot.
- Quality attributes — reliability, availability, scalability, performance, maintainability, security — are judged as measurable scenarios, and they trade against each other.
- An ADR records the context, the decision, and its consequences, including the costs, beside the code.

| English | ქართული |
| --- | --- |
| Software architecture | პროგრამული უზრუნველყოფის არქიტექტურა |
| Architectural view | არქიტექტურული ხედი |
| Module view | მოდულური ხედი |
| Component-and-connector view | კომპონენტისა და კავშირის ხედი |
| Allocation (deployment) view | განთავსების ხედი |
| Layer | ფენა (layer) |
| Interaction (sequence) diagram | ურთიერთქმედების დიაგრამა |
| Integration test | ინტეგრაციული ტესტი |
| Quality attribute | ხარისხის ატრიბუტი |
| Reliability | საიმედოობა (reliability) |
| Availability | ხელმისაწვდომობა (availability) |
| Scalability | მასშტაბირებადობა (scalability) |
| Architecture documentation | არქიტექტურული დიზაინის დოკუმენტირება |
| Architecture evaluation | არქიტექტურის შეფასება |

## Further reading
{: #further-reading }

- Len Bass, Paul Clements, and Rick Kazman, *Software Architecture in Practice*, fourth edition, 2021 — quality attribute scenarios and architectural views, where this chapter's vocabulary comes from.
- Pankaj Jalote, [A Concise Introduction to Software Engineering](https://link.springer.com/book/10.1007/978-3-031-74318-4), chapter 4 — architecture views, components and connectors, and evaluating an architecture.
- [MDN: An overview of HTTP](https://developer.mozilla.org/en-US/docs/Web/HTTP/Overview) and [HTTP response status codes](https://developer.mozilla.org/en-US/docs/Web/HTTP/Status) — the clearest reference for methods and codes.
- [The Java Tutorials: JDBC Basics](https://docs.oracle.com/javase/tutorial/jdbc/basics/) — connections, statements, and result sets.
- Michael Nygard, [Documenting Architecture Decisions](https://cognitect.com/blog/2011/11/15/documenting-architecture-decisions) — the short post that introduced ADRs.
- [Mermaid sequence diagram syntax](https://mermaid.js.org/syntax/sequenceDiagram.html) — participants, messages, and `alt` blocks.
