# 1. Run the database inside the application during development

Date: 2026-11-30
Status: Accepted

## Context

The lending desk needs to store items and loans so that two requests see the same
data. Students build and test it on their own laptops, with only a JDK and Maven
installed, and the tests run on GitHub's servers on every push. Nobody on the team
can be asked to install and administer a database server this week.

## Decision

Use H2, a database that runs inside the Java process, as a runtime dependency in
the POM. All code talks to it through `LoanRepository` and plain JDBC with
parameterised statements, so nothing outside `JdbcLoanRepository` knows which
database is in use.

## Consequences

- Building and testing need nothing beyond `mvn verify`. Every test creates its
  own empty database, so tests cannot interfere with each other.
- Data lives in memory and disappears when the process stops. That is acceptable
  for development and unacceptable for a real desk: restarting the server loses
  every loan.
- Only one process can use the database, so the desk cannot run on two servers
  at once.
- H2 accepts most standard SQL, but not every feature of a production database.
  Integration tests against the production database are still needed before
  release.

Revisit this decision when the application moves into containers, where the
database becomes a separate service.
