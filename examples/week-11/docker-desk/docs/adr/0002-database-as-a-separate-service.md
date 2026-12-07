# 2. Run the database as a separate service in its own container

Date: 2026-12-07
Status: Accepted. Supersedes the database part of ADR 1.

## Context

ADR 1 ran H2 inside the Java process. Loans disappeared whenever the desk
restarted, and a second copy of the desk would have had its own separate set of
loans. The desk is now packaged as a Docker image, so a database server no longer
has to be installed by hand: it can run from a published image next to the
application, on any machine that has Docker.

## Decision

Run PostgreSQL 17 from the official `postgres:17` image as its own Compose
service, `db`. Keep its data in a named volume, `desk-data`. The application
reaches it at `db:5432` over the network that Compose creates, with the URL,
user, and password taken from environment variables. Do not publish the
database's port on the host.

## Consequences

- Loans survive restarts of the application and of the database container, as
  long as the volume is kept.
- Every copy of the application can use the same database, which is the first
  step towards running more than one.
- `docker compose up` starts the whole system on any machine with Docker; nobody
  installs PostgreSQL or a JDK.
- There is a second thing to run, upgrade, back up, and secure. The volume holds
  personal data and must be backed up and protected like any other copy.
- The application can start before the database accepts connections. The
  health check and `depends_on: condition: service_healthy` handle start-up; a
  database that stops later still makes requests fail, which `/health` reports.
- Unit and HTTP tests still use H2 in PostgreSQL mode, so `mvn verify` needs no
  Docker. Differences between H2 and PostgreSQL are caught only by the Compose
  smoke test in CI.

Revisit if the desk moves to a hosted database service, which would replace the
`db` container and its volume.
