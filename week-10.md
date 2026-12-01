---
layout: lesson
title: Secure and responsible software construction
description: Find the threats at a system's boundaries, then close them in code — access control, input validation, parameterised SQL, password hashing, secrets, and dependencies — and take responsibility for privacy, accessibility, attribution, and AI-generated code.
permalink: /lessons/week-10/
key: security
category_label: Security
language: Java and SQL
format: Chapter + worked example + exercises
reading_time: 40
before_next_week: "Install Docker Desktop (Windows or macOS) or Docker Engine (Linux), and check that docker run hello-world prints its greeting."
---

## Learning goals
{: #learning-goals }

By the end of this chapter, you should be able to:

- Draw where data crosses a trust boundary, and use STRIDE to list what could go wrong there.
- Tell authentication from authorization, and write access checks that refuse by default.
- Validate input with allow-lists that still accept every real name, including Georgian ones.
- Explain SQL injection with a working example, and show why a parameterised query stops it.
- Store passwords as salted, slow hashes, and keep secrets out of code and out of Git.
- Treat dependencies as code you ship: know what you have, and react when one is vulnerable.
- Write tests that prove a refusal, not only a success.
- Apply privacy, accessibility, and attribution to everyday code, and verify AI-generated code before you trust it.

**Starting point:** the layered lending desk and JDBC from {% include week.html key="architecture" %}, JUnit tests from {% include week.html key="testing" %}, Maven and its dependencies from {% include week.html key="build-tools" %}, and professional responsibility from {% include week.html key="foundations" %}. Everything this week runs on the JDK and the same two Maven dependencies; there is nothing new to install.

## The desk that trusts everyone
{: #scenario }

Last week's lending desk works. It also does whatever anyone asks. Any phone that can reach port 8080 can lend any projector to any name. Nobody signs in, so the desk cannot tell a student from the IT staff, or one student from another. It lists every loan to every caller. The quality table in {% include week.html key="architecture" %} said it plainly: "anyone can still lend anything to anyone."

None of that is a bug in the usual sense. Every test passes, because every test asked for something the desk *should* do. Security is about what the software does when someone asks for something it should *not* do, on purpose and with patience. A normal user tries the front door; an attacker tries every window.

The IT desk now adds three rules:

1. Only desk staff record loans and returns.
2. A student may see their own loans, and nobody else's.
3. The database password must not be in the code.

This chapter works through a smaller version of the desk built around those rules — [secure-desk]({{ site.repository_url }}/tree/main/examples/week-10/secure-desk) — and then looks past the code at the other responsibilities that come with software people depend on.

## Threat modelling
{: #threat-modelling }

You cannot defend against "hackers" in general. You can defend against specific things going wrong at specific places. **Threat modelling** is the habit of asking four questions, in Adam Shostack's form: *What are we working on? What can go wrong? What are we going to do about it? Did we do a good job?*

The first question is answered with a picture of where data flows, and especially where it crosses a **trust boundary**: a line where data moves from something you do not control to something you do.

```mermaid
flowchart TD
    P(["Student's phone"]) -- "HTTP: untrusted" --> API
    T(["Staff screen"]) -- "HTTP: untrusted" --> API
    subgraph process["Desk process: trusted"]
        API["HTTP layer"] -- "User + input" --> D["LoanDesk: checks"]
        D -- "only checked values" --> S["LoanStore"]
    end
    S -- "SQL with parameters" --> DB[("Database")]
    E[/"Environment: DESK_DB_PASSWORD"/] -. "at start-up" .-> process
```

That is a **data-flow sketch**, not a UML diagram: the boxes are the components from {% include week.html key="architecture" %}, and the labels on the arrows say what crosses each boundary. Two arrows matter most. Everything arriving over HTTP is untrusted, whatever the client app claims about itself, because anyone can send any request with curl. And the database trusts whatever SQL it receives, so the process must never send it SQL that a user wrote.

The second question — what can go wrong — is easier with a checklist. **STRIDE**, from Microsoft, names six kinds of threat, each the opposite of a property you want:

| Threat | Property it breaks | At the lending desk |
| --- | --- | --- |
| **S**poofing | authenticity: you are who you say | a student claims to be staff |
| **T**ampering | integrity: data changes only through the rules | a crafted name rewrites a SQL query |
| **R**epudiation | accountability: actions can be traced | nobody can tell who marked a projector as returned |
| **I**nformation disclosure | confidentiality: data reaches only those allowed | one student reads another's loans; a log prints the database password |
| **D**enial of service | availability: it works when needed | a script sends a million requests a minute |
| **E**levation of privilege | authorization: you do only what you may | a student calls the "lend" operation meant for staff |

Not every row needs code this week. Repudiation needs logs, which is {% include week.html key="operations" %}; denial of service is mostly handled in front of the application, by the platform it runs on. Writing the threat down is still useful: it turns "we did not think of it" into "we decided, and here is where it is handled."

## Who are you, and what may you do?
{: #access-control }

Two different questions hide behind "security checks":

- **Authentication** asks *who are you?* A password, a university single sign-on, or a token proves identity.
- **Authorization** asks *what may you do?* Knowing that this is Nino does not say whether Nino may lend a projector.

HTTP keeps them apart too. `401 Unauthorized` — badly named — means "I do not know who you are; authenticate." `403 Forbidden` means "I know who you are, and the answer is no."

**Broken access control** is at the top of the [OWASP Top 10](https://owasp.org/Top10/), the most widely used list of web application risks, and for a simple reason: every operation needs its own check, and forgetting one is silent. A missing check never throws an exception. It just works for people it should not work for.

In the example, authentication has already happened by the time `LoanDesk` runs: the HTTP layer would identify the caller and pass a `User`. That keeps the rules testable without a login server, just as last week's service was testable without HTTP. What `LoanDesk` owns is authorization:

{% highlight java %}
{% include_relative examples/week-10/secure-desk/src/main/java/LoanDesk.java %}
{% endhighlight %}

Three habits are worth copying.

- **Every public method starts with its check.** None trusts that the caller checked first, because the next caller — a scheduled job, a new endpoint, a colleague — will not know it had to.
- **Deny by default.** `requireStaff` asks "is this staff?", not "is this a student?". If a third role, say `GUEST`, is added next year, it is refused everywhere until someone decides otherwise. A check written as `if (role == Role.STUDENT) throw` would quietly let every new role through.
- **Check on the server, not in the screen.** Hiding the "Lend" button from students is good design, and it is not security. The request can be sent without the button.

The HTTP layer would translate `SecurityException` to `403`, the same way {% include week.html key="architecture" %} translated the other exceptions. The service still knows nothing about HTTP.

## Validating input
{: #input-validation }

**Input validation** checks that data has the shape you expect before you use it. There are two ways to write the check, and only one of them works.

A **deny-list** names the bad things: reject quotes, reject semicolons, reject `DROP`. Attackers are better at finding bad things than you are at listing them, and the list also rejects real people — O'Brien has an apostrophe.

An **allow-list** names the good things and refuses the rest. `LoanDesk` uses two:

```java
/** An allow-list: one capital letter, a hyphen, and up to three digits, such as P-1. */
private static final Pattern ITEM_ID = Pattern.compile("[A-Z]-[0-9]{1,3}");
/** Letters in any alphabet, so Georgian names pass, plus spaces, hyphens, and apostrophes. */
private static final Pattern NAME = Pattern.compile("\\p{L}[\\p{L} '-]{0,49}");
```

The item pattern can be strict because the desk invents item numbers. Names are different: the desk does not invent them, so the pattern must accept every real one. `[A-Za-z]` would refuse ნინო, which is not a security feature but a defect. `\p{L}` means "any letter in any script", so Georgian, Latin, and Cyrillic names all pass, and the test proves it:

```java
@Test
void aGeorgianNameIsAccepted() {
    desk.lend(librarian, "L-7", "ნინო ბერიძე");

    assertEquals(List.of("L-7"), desk.loansOf(librarian, "ნინო ბერიძე"));
}
```

The length limit — 1 to 50 characters — matches the `VARCHAR(50)` column, so a name that the database would reject is refused earlier, with a clearer message.

Validation is not the defence against SQL injection, though; it reduces what can arrive. An apostrophe has to be allowed for O'Brien, and an apostrophe is exactly what SQL injection needs. The real defence comes next.

## SQL injection
{: #injection }

{% include week.html key="architecture" cap=true %} insisted on "parameters, never concatenation." Here is what concatenation does. Suppose the query is built by gluing the name into the SQL text:

```java
String sql = "SELECT item_id FROM loan WHERE student = '" + ATTACK + "' ORDER BY item_id";
```

and the "name" a user types is `x' OR '1'='1`. The database receives:

```sql
SELECT item_id FROM loan WHERE student = 'x' OR '1'='1' ORDER BY item_id
```

The user's quote closed the string, and the rest became SQL. `'1'='1'` is true for every row, so the query returns every loan in the table. With a slightly different input, it could change or delete them. That is **SQL injection**: input that is treated as code.

The example proves both halves with a test. Three loans are stored for Nino, Giorgi, and Ana; then the same attack goes through each route:

```java
@Test
void aQueryBuiltByConcatenationLeaksEveryRow() throws SQLException {
    // The mistake: the input becomes part of the SQL text.
    String sql = "SELECT item_id FROM loan WHERE student = '" + ATTACK + "' ORDER BY item_id";

    assertEquals(List.of("C-3", "L-7", "P-1"), run(sql));
}

@Test
void aPreparedStatementTreatsTheSameInputAsAPlainName() {
    assertEquals(List.of(), store.itemsLentTo(ATTACK));
}
```

Both tests pass. The concatenated query leaks all three loans. `LoanStore` uses a `PreparedStatement` — `WHERE student = ?`, with the value set separately — so the database receives the query and the value apart, and compiles the query before it ever sees the value. Nobody is called `x' OR '1'='1`, so the answer is an empty list. Nothing needed escaping, and nothing could be forgotten.

That is why parameters beat escaping. Escaping asks every programmer to remember, for every value, the exact quoting rules of one database. Parameters make the safe way the only way. The same family of bug appears wherever text becomes code: HTML in a browser (cross-site scripting), shell commands, file paths. The fix is always the same idea — keep data and code in separate channels.

[LoanStore.java]({{ '/examples/week-10/secure-desk/src/main/java/LoanStore.java' | relative_url }}) · [SqlInjectionTest.java]({{ '/examples/week-10/secure-desk/src/test/java/SqlInjectionTest.java' | relative_url }})

## Storing passwords
{: #passwords }

If the desk ever has its own sign-in, it must store something that lets it check a password. It must not store the password. Databases are copied, backed up, and stolen, and people reuse passwords, so a leaked password list unlocks accounts far beyond the desk.

Three wrong answers come up again and again:

- **Plain text.** Anyone who sees the table sees every password.
- **Encryption.** Whoever has the key can reverse it, and the key sits next to the database.
- **A fast hash such as SHA-256.** It cannot be reversed, but it can be guessed: an ordinary graphics card tries billions of SHA-256 guesses per second, and the same password always gives the same hash, so one precomputed table cracks everyone with that password at once.

The right answer is a **salted, slow hash**. The **salt** is a random value stored with each hash, so two people with the same password get different hashes and no precomputed table helps. **Slow** means the function is repeated many times — 600,000 rounds in the example, the minimum OWASP recommends for PBKDF2 — so each guess costs the attacker as much as a sign-in costs you, a fraction of a second.

```java
public String hash(char[] password) {
    byte[] salt = new byte[SALT_BYTES];
    RANDOM.nextBytes(salt);
    byte[] hash = derive(password, salt, ITERATIONS);
    Base64.Encoder base64 = Base64.getEncoder();
    return "pbkdf2-sha256$" + ITERATIONS + "$" + base64.encodeToString(salt) + "$" + base64.encodeToString(hash);
}
```

The stored text carries the algorithm, the iteration count, and the salt, so the desk can raise the count later and still check old hashes. When checking, `MessageDigest.isEqual` compares every byte instead of stopping at the first difference, so the time a check takes does not reveal how close a guess was. The password arrives as `char[]` rather than `String` so it can be wiped after use; a `String` stays in memory until the garbage collector decides otherwise.

The cost is visible in the test report: three small tests take seconds, not milliseconds, because each one hashes on purpose slowly.

```text
[INFO] Running PasswordHasherTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.563 s -- in PasswordHasherTest
```

PBKDF2 is in the JDK, which is why the example uses it. OWASP's first choice for new systems is **Argon2id**, which also makes guessing expensive in memory, not only in time; it needs a library. Either way, the rule is the same: **do not invent your own scheme**. Choose a recognised algorithm, use a maintained implementation, and follow the [Password Storage Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html) for its settings. Better still, let the university's sign-in handle passwords, and store none at all.

[PasswordHasher.java]({{ '/examples/week-10/secure-desk/src/main/java/PasswordHasher.java' | relative_url }}) · [PasswordHasherTest.java]({{ '/examples/week-10/secure-desk/src/test/java/PasswordHasherTest.java' | relative_url }})

## Secrets in configuration
{: #secrets }

A **secret** is any value that grants access: a database password, an API key, a token, a private key. The desk needs one to reach its database. Where should it live?

Not in the code. Code goes into Git, and Git remembers everything. Deleting the line in the next commit leaves the password in the history, in every clone, and in every fork. Bots scan public repositories for keys within minutes of a push. The only safe response to a leaked secret is to **rotate** it — make a new one and disable the old — because you cannot un-publish.

The desk reads its secret from the **environment** the program runs in:

{% highlight java %}
{% include_relative examples/week-10/secure-desk/src/main/java/DeskConfig.java %}
{% endhighlight %}

Three decisions are in those lines.

- **Fail at start-up, loudly.** Without `DESK_DB_PASSWORD`, the desk refuses to start and says exactly what to set. A default password "for development" is how development passwords reach production.
- **Only the secret is required.** The URL has a safe default, because it is not a secret. Keep the list of things that must be configured short.
- **Mask it when printed.** A Java record's generated `toString` prints every field, so `log("Starting with " + config)` would have written the password into every log file. The override prints `****` instead, and a test holds it there:

```java
assertEquals("DeskConfig[databaseUrl=jdbc:h2:mem:desk;DB_CLOSE_DELAY=-1, databasePassword=****]",
        config.toString());
```

On your own machine, set the variable in the terminal before starting the program. On GitHub, store it under the repository's *Settings → Secrets and variables → Actions*, and a workflow reads it as `${{ "{{" }} secrets.DESK_DB_PASSWORD }}` without it ever appearing in the code or the log. {% include week.html key="docker" cap=true %} passes the same variable into a container. The code does not change: it only ever asks the environment.

Before every commit, glance at `git diff --staged` for anything that looks like a key, and keep files such as `.env` in `.gitignore`. GitHub's push protection blocks many known key formats, but it is a safety net, not a habit.

## Dependencies and the supply chain
{: #dependencies }

{% include week.html key="build-tools" cap=true %} showed one line in the POM bringing eight jars. Every one of them runs with the same permissions as your own code. Most security problems in real systems are not in the code the team wrote, but in code it imported: **a known vulnerability in a dependency** is an attack that someone else has already written and published.

Vulnerabilities in public libraries get an identifier — a **CVE** number, such as CVE-2021-44228 for the Log4j flaw that put a vast number of Java applications at risk in December 2021 — and a severity. Responding well comes down to four habits:

1. **Know what you have.** `mvn dependency:tree` lists direct and transitive dependencies. You cannot patch what you do not know you ship.
2. **Get told.** Tools compare that list against vulnerability databases. GitHub's **Dependabot** watches the repository and opens a pull request when a dependency needs an update; its configuration is a few lines:

   ```yaml
   version: 2
   updates:
     - package-ecosystem: maven
       directory: /examples/week-10/secure-desk
       schedule:
         interval: weekly
   ```

   The OWASP Dependency-Check Maven plugin does the same check inside the build.
3. **Update in small steps.** A test suite and CI, from {% include week.html key="testing" %} and {% include week.html key="quality" %}, are what make "bump the version" a five-minute change instead of a gamble.
4. **Add less.** Each dependency is a decision. Prefer the JDK, as the desk does for hashing and HTTP, when it is enough.

The supply chain has a newer weak point: AI assistants sometimes suggest packages that do not exist. Attackers watch for commonly invented names and publish real packages under them, with malware inside. Before adding any dependency — suggested by a person or a tool — check that it exists on Maven Central under the publisher you expect, that it is maintained, and that its licence fits.

## Tests that prove a refusal
{: #negative-tests }

The tests in {% include week.html key="testing" %} mostly proved that the right thing happens. Security needs the other half: **negative tests**, which prove that the wrong thing does *not* happen. Every access rule deserves one, because a missing check is silent and only a test that tries the forbidden thing will notice.

```java
@Test
void aStudentCannotSeeAnotherStudentsLoans() {
    assertThrows(SecurityException.class, () -> desk.loansOf(giorgi, "Nino"));
}
```

To see what such a test buys, the check in `loansOf` was deleted and the tests run again:

```text
[ERROR] Tests run: 7, Failures: 1, Errors: 0, Skipped: 0, Time elapsed: 0.407 s <<< FAILURE! -- in LoanDeskTest
[ERROR] LoanDeskTest.aStudentCannotSeeAnotherStudentsLoans -- Time elapsed: 0.027 s <<< FAILURE!
org.opentest4j.AssertionFailedError: Expected java.lang.SecurityException to be thrown, but nothing was thrown.
```

Six tests still passed — including the one where a student reads their own loans — because nothing else had changed. Only the test that tried the forbidden request noticed that the desk now answered it. Put the check back, and the whole suite passes:

```text
[INFO] Running DeskConfigTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.058 s -- in DeskConfigTest
[INFO] Running LoanDeskTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.384 s -- in LoanDeskTest
[INFO] Running PasswordHasherTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 3.563 s -- in PasswordHasherTest
[INFO] Running SqlInjectionTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.023 s -- in SqlInjectionTest
[INFO] Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

A useful habit when writing an access rule: write the refusal test first, watch it fail, then add the check. That is the only way to know the test can fail at all.

[LoanDeskTest.java]({{ '/examples/week-10/secure-desk/src/test/java/LoanDeskTest.java' | relative_url }}) · [DeskConfigTest.java]({{ '/examples/week-10/secure-desk/src/test/java/DeskConfigTest.java' | relative_url }})

## Personal data and privacy
{: #privacy }

Security asks whether data is protected. **Privacy** asks whether you should have the data at all, and what you may do with it. A system can be perfectly secure and still collect too much, keep it too long, or use it for something nobody agreed to.

**Personal data** is any information about an identifiable person: a name, a student ID, an email address, a loan history. The desk's loan table is personal data — it says who had which camera on which day. Laws such as the EU's GDPR and Georgia's Law on Personal Data Protection share a handful of principles that turn directly into engineering decisions:

| Principle | Question to ask | At the desk |
| --- | --- | --- |
| Purpose limitation | What is this data for? | to know who has an item now, not to rank students |
| Data minimisation | Do we need this field? | a name and an item; not a phone number, not a home address |
| Storage limitation | How long do we keep it? | delete or anonymise a loan some time after the return, not forever |
| Security | Who can see it? | students see only their own loans; the access check above |
| Transparency | Do people know? | a short notice at the desk saying what is recorded and why |

`markReturned` deletes the loan row, which happens to be good privacy: the desk keeps no history it does not need. If the desk later wants statistics — how often projectors are borrowed — it can count loans without keeping names.

The cheapest personal data to protect is the data you never collected. Every field in a form should be able to answer "why do we need this?"

## Accessibility
{: #accessibility }

Software that some people cannot use excludes them as surely as a staircase excludes a wheelchair. **Accessibility** means designing so that people with disabilities — visual, hearing, motor, cognitive — can use the software, often with assistive technology such as a screen reader or keyboard-only navigation.

The reference is the W3C's **Web Content Accessibility Guidelines (WCAG) 2.2**, organised under four principles, often remembered as POUR:

- **Perceivable:** text alternatives for images, enough colour contrast, information not carried by colour alone.
- **Operable:** everything works from the keyboard, nothing has a time limit that cannot be extended.
- **Understandable:** clear language, predictable behaviour, and errors that are identified and explained.
- **Robust:** works with assistive technology, because it uses standard elements correctly.

Most of this belongs to user interfaces, but the backend decides one part: the **error messages**. The desk's name check answers `Not a valid name`. That is safe — it does not echo the input back — but it does not help anyone fix the problem. WCAG asks that when the system knows how to correct an error, it says so. `A name has 1 to 50 letters, spaces, hyphens, or apostrophes` serves a screen-reader user, a tired user, and a user typing in their second language. The exercises below ask you to make that change.

Accessibility helps far more people than it targets: captions help in a noisy room, keyboard shortcuts help power users, plain language helps everyone. It is also cheapest at the start — a design that never relied on colour alone costs nothing extra, while retrofitting one costs a redesign.

## Attribution and licences
{: #attribution }

{% include week.html key="foundations" cap=true %} described reuse as one of the levers for productivity. Reuse comes with conditions, and following them is part of the job.

- **Open source licences** are permissions with conditions. Permissive licences such as MIT and Apache 2.0 ask you to keep the copyright notice and the licence text. Copyleft licences such as the GPL ask that software you distribute with that code be released under the same licence. "It was on GitHub" is not a licence: code with no licence file is, by default, not yours to copy.
- **Code from answers and blogs** has a licence too. Stack Overflow contributions are published under Creative Commons BY-SA, which requires attribution. A one-line comment with the URL is both the attribution and a gift to the next reader, who can check whether the answer was later corrected.
- **Academic work** has its own rules on top: the course's policy on collaboration and on AI tools decides what is allowed, and attribution is what makes allowed help honest.

The habit is simple: when you copy or adapt something non-trivial, write down where it came from, and check that its licence allows what you are doing with it.

## Verifying AI-generated code
{: #ai-code }

AI assistants write plausible code quickly, and plausible is the problem. Generated code compiles, reads well, and is confidently wrong in exactly the places this chapter is about: it concatenates SQL because many examples on the internet do, it stores passwords with a fast hash, it forgets the access check on the one method you did not mention, and it invents dependencies. {% include week.html key="foundations" cap=true %} stated the rule: where AI tools are allowed, **you are the author of what you submit**.

Treat generated code like a pull request from a stranger who has never seen your threat model:

1. **Read every line.** If you cannot explain a line, you cannot submit it.
2. **Check the boundaries.** Is untrusted input validated with an allow-list? Does every query use parameters? Does every operation check the caller?
3. **Check the secrets.** No keys, passwords, or tokens in the code, the tests, or the prompt you sent. Never paste private data or credentials into an AI tool.
4. **Check the dependencies.** Does each suggested library exist, under the expected publisher, maintained, with a licence that fits?
5. **Test the refusals.** Write the negative tests yourself — the forbidden request, the malicious input, the missing configuration — and run them.
6. **Record the help.** Say where you used significant AI help, as the course rules ask.

None of this is specific to AI. It is code review, from {% include week.html key="quality" %}, applied with the same seriousness whether the author is a colleague, a website, or a model.

## The build on every push
{: #ci }

Like the examples in {% include week.html key="quality" %} and {% include week.html key="architecture" %}, the secure desk has its own workflow, `.github/workflows/secure-desk.yml`, which runs `mvn clean verify` inside `examples/week-10/secure-desk` whenever those files change. The fourteen tests — including the injection and refusal tests — run on a fresh machine for every pull request. The tests need no secret: each one builds its configuration from a map with a throw-away value, so the workflow has nothing to leak. [Workflow source]({{ site.repository_url }}/blob/main/.github/workflows/secure-desk.yml) · [Runs on GitHub]({{ site.repository_url }}/actions/workflows/secure-desk.yml)

## Check your understanding
{: #check-understanding }

<details markdown="1">
<summary>A student who is signed in calls an operation meant only for staff. Should the desk answer 401 or 403?</summary>

`403 Forbidden`. The desk knows who the caller is — authentication succeeded — and the answer is still no, which is authorization. `401` would tell the client to sign in, which would not help.

</details>

<details markdown="1">
<summary>Why does `requireStaff` ask "is this staff?" instead of "is this a student?"</summary>

Deny by default. The two checks behave the same today, but when a new role is added, "is this staff?" still refuses it, while "is this a student?" lets it through everywhere. A forgotten case should fail closed, not open.

</details>

<details markdown="1">
<summary>The name pattern allows apostrophes. Doesn't that make SQL injection possible?</summary>

No, because validation is not what stops injection. `LoanStore` sends every value as a parameter of a `PreparedStatement`, so the database never reads a value as SQL, whatever characters it contains. Validation reduces what can arrive; parameters make what arrives harmless. Refusing apostrophes would only refuse O'Brien.

</details>

<details markdown="1">
<summary>Why is SHA-256 a bad way to store passwords, even though it cannot be reversed?</summary>

Because it is fast and unsalted. Attackers do not reverse a hash; they guess passwords and hash the guesses, billions per second on ordinary hardware, and the same password always gives the same hash, so one table of guesses cracks every account at once. A salt makes every hash different; a slow function such as PBKDF2 or Argon2id makes every guess expensive.

</details>

<details markdown="1">
<summary>A database password was committed by mistake, and the next commit removed it. Is the problem solved?</summary>

No. The password is still in the history, in every clone, and possibly already collected by a bot. The fix is to rotate it: create a new password, update the environment where the desk runs, and disable the old one. Rewriting history is optional clean-up afterwards, not the fix.

</details>

<details markdown="1">
<summary>Six of the seven `LoanDeskTest` tests passed with the access check deleted. What does that tell you about tests for access rules?</summary>

That tests of allowed actions say nothing about forbidden ones. Removing a check makes the desk *more* permissive, so every success test still succeeds. Only a test that attempts the forbidden action and expects a refusal can notice a missing check — so every access rule needs one.

</details>

## Your turn
{: #your-turn }

### Model the threats

1. Pick one feature of a project you know — a sign-up form, a grade upload, a file share.
2. Draw its data flow in the style of the sketch in [Threat modelling](#threat-modelling), and mark every trust boundary.
3. Go through STRIDE: for each letter, write one concrete threat to that feature, or say why it does not apply.
4. For the two threats you consider most serious, write what the code would do about them.

<details markdown="1">
<summary>What a good answer looks like</summary>

For a grade upload: *spoofing* — someone uploads as a lecturer, so uploads need authentication; *tampering* — a crafted CSV cell is executed as a spreadsheet formula when the file is opened, so cells are validated or prefixed; *repudiation* — a grade changes and nobody knows who changed it, so changes are logged with the user; *information disclosure* — a student guesses the URL of another student's grade, so every read checks the caller; *denial of service* — a huge file fills the disk, so size is limited; *elevation of privilege* — a teaching assistant edits grades of a course they do not teach. The two most serious are usually disclosure and elevation, and both are access checks on the server, with refusal tests.

</details>

### Break it, then prove it

1. Download the [secure-desk]({{ site.repository_url }}/tree/main/examples/week-10/secure-desk) project and run `mvn verify`. All fourteen tests should pass.
2. In `LoanStore.itemsLentTo`, replace the parameter with string concatenation, as in `SqlInjectionTest`. Which test fails now, and what did the method return?
3. Put it back. Then change `requireStaff` to throw only when the role is `STUDENT`, and add a `GUEST` role to the enum. Write a test that a guest cannot lend. Does it pass before you restore the original check?

<details markdown="1">
<summary>What you should find</summary>

With concatenation, `aPreparedStatementTreatsTheSameInputAsAPlainName` fails: it expected an empty list and got all three items, `[C-3, L-7, P-1]` — the method now leaks every loan, exactly like the deliberately unsafe query. With the "is it a student?" check, the guest test fails: a guest is not a student, so the check lets it through. Restoring "is it staff?" makes it pass, without any change for the new role — that is what deny by default buys.

</details>

### Make the errors helpful

1. Rewrite the messages in `requireName` and `requireItemId` so that each says what a valid value looks like.
2. Decide whether each message should include the value the user sent. Consider who reads it: the user, a log, a screen reader.
3. Update or add tests that check the new messages.

<details markdown="1">
<summary>One reasonable version</summary>

`A name has 1 to 50 letters, spaces, hyphens, or apostrophes` and `An item number is a capital letter, a hyphen, and 1 to 3 digits, such as P-12`. Both describe the rule and give an example, which helps everyone, including people using assistive technology. Leaving the user's value out is the safer default: messages end up in logs and on screens, and repeating unchecked input there invites trouble — a name, at least, is personal data. If you do include it, shorten it and treat it as untrusted wherever it is displayed. Test the messages with `assertThrows(...).getMessage()`, as `DeskConfigTest` does.

</details>

## Summary and key terms
{: #summary }

- Security is about what software does when asked to do what it should not. Threat modelling finds where that can happen: draw the data flow, mark the trust boundaries, and go through STRIDE.
- Authentication proves who someone is; authorization decides what they may do. Check every operation on the server, and deny by default.
- Validate input with allow-lists that accept every real value, including names in any script. Validation narrows input; it does not make it safe.
- SQL injection turns data into code. Parameterised queries keep them apart, so nothing needs escaping and nothing can be forgotten.
- Store passwords as salted, slow hashes from a maintained implementation — or, better, store none.
- Secrets live in the environment, never in code or Git. A leaked secret is rotated, and objects that hold one must not print it.
- Dependencies are code you ship. Know them, get told about vulnerabilities, update in small tested steps, and add fewer.
- Every access rule needs a negative test: only a test that tries the forbidden thing can notice a missing check.
- Responsibility goes beyond security: collect less personal data, design for people with disabilities, credit and license what you reuse, and verify AI-generated code as your own.

| English | ქართული |
| --- | --- |
| Software security | პროგრამული უზრუნველყოფის უსაფრთხოება |
| Threat modelling | საფრთხეების მოდელირება |
| Trust boundary | ნდობის საზღვარი (trust boundary) |
| Authentication | აუთენტიფიკაცია |
| Authorization | ავტორიზაცია |
| Access control | წვდომის კონტროლი |
| Input validation | შეყვანილი მონაცემების ვალიდაცია |
| SQL injection | SQL ინექცია |
| Password hashing | პაროლის ჰეშირება |
| Salt | მარილი (salt) |
| Secret | საიდუმლო მონაცემი (secret) |
| Vulnerability | მოწყვლადობა (vulnerability) |
| Personal data | პერსონალური მონაცემები |
| Privacy | კონფიდენციალურობა (privacy) |
| Accessibility | მისაწვდომობა (accessibility) |
| Licence | ლიცენზია |
| Professional ethics and responsibility | პროფესიული ეთიკა და პასუხისმგებლობა |

## Further reading
{: #further-reading }

- [OWASP Top 10](https://owasp.org/Top10/) — the most common web application risks, each with examples and prevention.
- OWASP Cheat Sheet Series: [Authorization](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html), [Input Validation](https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html), [SQL Injection Prevention](https://cheatsheetseries.owasp.org/cheatsheets/SQL_Injection_Prevention_Cheat_Sheet.html), [Password Storage](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html), and [Secrets Management](https://cheatsheetseries.owasp.org/cheatsheets/Secrets_Management_Cheat_Sheet.html) — short, practical, and kept current.
- Adam Shostack, *Threat Modeling: Designing for Security*, Wiley, 2014, and the [Threat Modeling Manifesto](https://www.threatmodelingmanifesto.org/) — the four questions and STRIDE in depth.
- [GitHub Docs: Dependabot](https://docs.github.com/en/code-security/dependabot) — alerts and automatic update pull requests.
- W3C, [WCAG 2.2 at a glance](https://www.w3.org/WAI/standards-guidelines/wcag/glance/) — the accessibility guidelines on one page.
- ACM and IEEE Computer Society, [Software Engineering Code of Ethics and Professional Practice](https://www.acm.org/code-of-ethics/software-engineering-code) — the eight principles from {% include week.html key="foundations" %}.
