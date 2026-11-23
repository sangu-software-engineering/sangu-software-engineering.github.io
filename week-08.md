---
layout: lesson
title: Code quality, safe refactoring, and continuous integration
description: Follow one change at a campus print desk from a price on a receipt to a JUnit assertion and a pull request check.
permalink: /lessons/week-08/
key: quality
category_label: Verification
language: Java, JUnit and Maven
format: Chapter + worked example
reading_time: 20
---

## Two receipts and a change request
{: #two-receipts }

A student prints 19 pages and pays 190 tetri. Their friend prints 20 pages and pays **160 tetri**. Would you approve the code that produced those receipts?

The campus print desk accepts jobs of 1 to 100 pages. For fewer than 20 pages it charges 10 tetri per page. From 20 pages onward it charges 8 tetri for **every** page in the job. The second receipt follows the policy. A developer who assumes only the twentieth page gets a discount might “fix” it to 198 tetri. The code would still compile. A reviewer who knows which receipt to expect can catch that mistake.

Today the desk wants to cap the price of a job at 3 lari (300 tetri). The developer also wants to clean up the pricing method. We will review those changes in two stages. First we will make the current rule easier to read and show what stayed the same. Then we will identify exactly which receipts the new rule should change.

By the end of the lecture you should be able to explain which edits are refactorings, write a test that distinguishes the old and new rules, interpret a coverage report, and trace a failed pull request check back to a specific assertion. The examples use the Maven build from {% include week.html key="build-tools" %} and the boundary tests from {% include week.html key="testing" %}.

## Establish the current behaviour
{: #baseline }

Here is the original method inside a Java class named `PrintPrice`. The result is an integer number of tetri, so every example can be checked without rounding.

```java
public static int quote(int pages) {
    if (pages >= 1 && pages <= 100) {
        if (pages < 20) {
            return pages * 10;
        } else {
            return pages * 8;
        }
    } else {
        throw new IllegalArgumentException("Pages must be between 1 and 100");
    }
}
```

Before editing, check the contract against the receipts and the desk's written policy. Then record representative results. A **characterisation test** records what existing software does. An unexpected result deserves a conversation with the owner of the rule before anyone commits it as a requirement.

| Pages | Current outcome | What the case protects |
| ---: | --- | --- |
| 0 | `IllegalArgumentException` | Smallest rejected job just below the range |
| 1 | 10 tetri | First valid job |
| 19 | 190 tetri | Last regular price |
| 20 | 160 tetri | First bulk price, applied to the whole job |
| 21 | 168 tetri | Bulk rate continues above the threshold |
| 100 | 800 tetri | Largest valid job |
| 101 | `IllegalArgumentException` | First job above the range |

In JUnit, one parameterised test can express the valid rows. A separate `assertThrows` test covers the invalid rows. Keep the expected amounts literal. Computing them with a copy of the production formula would let the same mistake pass twice.

```java
@ParameterizedTest
@CsvSource({"1, 10", "19, 190", "20, 160", "21, 168", "100, 800"})
void chargesTheCurrentPrice(int pages, int expectedTetri) {
    assertEquals(expectedTetri, PrintPrice.quote(pages));
}
```

## Refactor one decision at a time
{: #refactoring }

**Refactoring** changes the internal structure while preserving observable behaviour. Here callers can observe the returned amount or the rejection of an invalid job. They cannot observe whether the rate came from a private helper.

Read the original method out loud. You have to remember that both returns sit inside the valid-input branch. Start by moving the invalid case to the top. A **guard clause** ends the call immediately when its input is outside the contract. Reversing the condition needs care. The opposite of “at least 1 **and** at most 100” is “below 1 **or** above 100”. Run the existing tests after this edit.

Next, give the threshold and prices names, and extract the rate decision. Run the same tests again. This is the intermediate version, before the cap.

```java
public static int quote(int pages) {
    if (pages < 1 || pages > MAX_PAGES) {
        throw new IllegalArgumentException("Pages must be between 1 and 100");
    }
    return pages * ratePerPage(pages);
}

private static int ratePerPage(int pages) {
    return pages >= BULK_FROM ? BULK_TETRI : REGULAR_TETRI;
}
```

Here `MAX_PAGES` is 100, `BULK_FROM` is 20 and the two rates are 8 and 10. At 20 pages the helper returns 8 and the caller multiplies it by **20**. At 100 pages the original 800-tetri test still passes. Commit this change while the original expectations are green. A reviewer can evaluate it independently of the desk's request.

A **code smell** is a reason to investigate. For example, if the checkout screen and the receipt printer each implement their own pricing formula, the cap will have two opportunities to drift. Both can call `quote` instead. Conversely, adding a separate class for each multiplication would make the policy harder to follow. **Technical debt** has a concrete cost here. If the team postpones removing the duplicated formula, each future price change needs two edits and a comparison of the results. Record that cost when deciding whether to defer the work.

## Add the cap with test-driven development
{: #tdd }

The desk approves one new acceptance criterion. For every valid job, charge the lesser of the normal total and 300 tetri. The page limit still applies. Ask the class to find the **first affected job** before revealing the answer. At the bulk rate, 37 pages cost 296 tetri and 38 cost 304. There is no whole number of bulk pages whose original price is exactly 300.

1. **Red.** Add the assertion `assertEquals(300, PrintPrice.quote(38))`. Run the suite with the intermediate implementation. The failure should say *expected 300, actual 304*. An import error or a failed dependency download also stops the build, but neither demonstrates the missing pricing rule. Update the existing expectation for 100 pages from 800 to 300 in this same behaviour change. Retain the test that 101 pages is rejected.
2. **Green.** After validation and rate selection, calculate the subtotal and return `Math.min(subtotal, 300)`. Run all the tests. A hard-coded `return 300` would satisfy the new 38-page assertion and break the earlier receipts. The suite gives both kinds of feedback.
3. **Refactor.** Name the cap `MAX_CHARGE_TETRI` and keep the subtotal separate so a reader can see when the cap applies. Run the suite again. Tests on the public method give you freedom to rename the local variable or rearrange the private calculation.

Here is the resulting implementation.

{% highlight java %}{% include_relative examples/week-08/print-desk/src/main/java/PrintPrice.java %}{% endhighlight %}

And here is the complete test class. Find the two adjacent inputs that distinguish “apply the cap” from “charge everyone 300”.

{% highlight java %}{% include_relative examples/week-08/print-desk/src/test/java/PrintPriceTest.java %}{% endhighlight %}

To run the finished example, open `examples/week-08/print-desk` in the course checkout and run `mvn clean verify` with JDK 21. Maven compiles the sources, runs nine JUnit cases, and packages the code. For a live walkthrough, start with the original method and the baseline table, then reveal the finished example after the first red test.

[Pricing class]({{ '/examples/week-08/print-desk/src/main/java/PrintPrice.java' | relative_url }}) · [JUnit tests]({{ '/examples/week-08/print-desk/src/test/java/PrintPriceTest.java' | relative_url }}) · [Maven POM]({{ '/examples/week-08/print-desk/pom.xml' | relative_url }})

## Read quality metrics critically
{: #metrics }

Suppose a colleague tests 1, 21, 100, 0 and 101 pages. Now change `pages >= BULK_FROM` to `pages > BULK_FROM`. Predict which of those tests fails. **All five still pass.** The code took both the regular and bulk paths during testing, yet it would overcharge the student with precisely 20 pages by 40 tetri. Our 20-page assertion catches it.

| Signal | What it tells the reviewer | A question to ask |
| --- | --- | --- |
| Line coverage | Which executable lines ran during tests | Did an assertion check the price on the receipt? |
| Branch coverage | Which decision outcomes ran | Did the test inputs distinguish `>` from `>=`? |
| Cyclomatic complexity | How many independent paths the control flow contains | Which decisions interact and need separate examples? |
| Duplication | Where similar logic appears in several places | Do those places implement the same business rule? |

For a straight-line method the usual cyclomatic complexity starts at 1. A single two-way decision makes it 2. The rate helper has two paths, regular and bulk. Moving that decision into a helper makes the caller easier to read, but callers can still receive either rate. A lower complexity number for one method alone tells us little about the difficulty of changing the policy across the system.

A **black-box** test derives its expected result from the contract. The cashier's 20-page receipt is one. A **white-box** review uses the implementation to look for neglected paths, such as the second half of the invalid-input guard. Use both perspectives. Tools such as JaCoCo can highlight an unvisited branch. Choosing a revealing input and checking the correct result remain engineering decisions. [JaCoCo coverage counters](https://www.jacoco.org/jacoco/trunk/doc/counters.html)

## Make the pull request repeat the check
{: #ci }

During code review a teammate sees “all tests passed on my machine”. Did that run include the last commit? Did the IDE use the same Java version? **Continuous integration (CI)** means integrating small changes frequently and checking the shared code automatically. Here a pull request gets a fresh checkout and a recorded result for the revision GitHub tested.

For the workflow below, use the print-desk Maven project as the **root of its own repository**, with `pom.xml` and `src/` at the top level. Generate the Maven Wrapper there once with `mvn wrapper:wrapper`. Commit `mvnw`, `mvnw.cmd` and `.mvn/wrapper/`. Ensure the Unix script is executable in Git with `git update-index --chmod=+x mvnw` after staging it. Run `./mvnw --batch-mode clean verify` locally, or `.\mvnw.cmd --batch-mode clean verify` in PowerShell. Save the following file as `.github/workflows/verify.yml` in that same repository.

{% highlight yaml %}{% include_relative examples/week-08/print-desk/verify.yml %}{% endhighlight %}

[Download the example workflow]({{ '/examples/week-08/print-desk/verify.yml' | relative_url }})

Read the workflow from the outside in. The **triggers** select pull request events and pushes to `main`. The **job**, `verify`, requests an Ubuntu **runner**, the machine on which the checks execute. Its **steps** run in order. Checkout supplies the code, setup-java selects JDK 21, and the wrapper invokes Maven. The POM enables the compiler's lint warnings with `-Xlint:all` and treats warnings as errors with `-Werror`. The same build therefore checks compiler diagnostics and runs the price assertions on both machines. [GitHub's Maven workflow guide](https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-maven)

A **formatter** settles layout questions such as indentation. A **linter** flags selected source patterns. Compiler lint can, for example, report use of a raw generic type. **JUnit** checks behaviour for particular inputs. **Human review** checks that the chosen behaviour expresses the policy. A perfectly formatted, warning-free method can charge the wrong price.

Imagine a pull request changes `>=` to `>`. Open the failing job, then the Maven step. JUnit reports the 20-page case, expected 160 and actual 200. Reproduce it with the wrapper, read the rule, and restore the inclusive boundary. Push the fix and inspect the new run. If the log instead says `./mvnw: Permission denied`, check the committed executable bit first. No pricing assertion has run in that case. Teams can make a passing job a required check before merging. A successful run gives reviewers evidence about the checked revision and the cases the suite actually covers.

## Build a Maven project inside a larger repository
{: #maven-build }

Where does Maven look for its POM? In the first workflow, the project sits at the repository root. In this course repository the root contains a Jekyll website. The Java project lives under `examples/week-08/print-desk/`. The following workflow runs on GitHub for this very example.

{% highlight yaml %}{% include_relative .github/workflows/print-desk.yml %}{% endhighlight %}

Follow a change to `PrintPrice.java` through the build:

1. **Select the project.** The path filters match the pricing project and its workflow file. The `working-directory` on the shell step puts Maven beside the correct POM. This example uses the Maven installation on the hosted Ubuntu runner.
2. **Build and verify.** `clean` removes old output. During `verify`, Maven compiles the Java code, runs the nine JUnit cases, and packages the library. If the 20-page assertion fails, the build exits with an error and the upload step is skipped.
3. **Retrieve the result.** On success, open the run summary and download **print-desk-library** under **Artifacts**. The archive contains `print-desk-1.0.0.jar`, which holds the compiled pricing class. The upload path starts at the repository root because `working-directory` applies only to the Maven step.

For a lecture demonstration, open the workflow's **Actions** page, choose **Run workflow** on `main`, and open the Maven step to find the JUnit results. Compare the two kinds of files the workflow keeps. The Maven **cache** lets later runs reuse downloaded dependencies. The **artifact** lets someone retrieve the JAR produced by this particular run. [Run the course build on GitHub]({{ site.repository_url }}/actions/workflows/print-desk.yml) · [Workflow source]({{ site.repository_url }}/blob/main/.github/workflows/print-desk.yml)

## Review together
{: #review }

1. A commit extracts `ratePerPage` and changes the 100-page receipt from 800 to 300. Which part deserves its own acceptance criterion?
2. A coverage report shows both outcomes of the bulk decision ran. What single receipt would you ask to see before approving the boundary?
3. A teammate replaces `Math.min(subtotal, 300)` with `return 300`. The test for 38 pages passes. Which nearby test gives the clearest diagnosis?
4. CI passes, but the cashier says 20 pages should cost 198 tetri. What evidence would settle the disagreement?

<details markdown="1">
<summary>Discuss the answers</summary>

1. Extracting the helper can preserve every receipt. Changing the 100-page charge implements the cap and needs the approved rule plus a changed expectation.
2. At exactly 20 pages the total is 160 tetri. Tests on either side can exercise both outcomes while missing an incorrect comparison at equality.
3. The 37-page test expects 296. Together the two receipts show that 300 is a ceiling and that cheaper jobs keep their original price.
4. Ask the desk owner whether the discount applies to every page or just the pages from the twentieth onward. Write down the agreed 19-, 20- and 21-page examples. If the policy has changed, update the acceptance criteria and tests before changing the formula.

</details>
