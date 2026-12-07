---
layout: lesson
title: Runtime environments, Docker, and deployment modelling
description: See what a running program needs from its machine, then package the lending desk as a Docker image, run it next to a PostgreSQL container with Compose, keep its data in a volume, and draw where everything runs.
permalink: /lessons/week-11/
key: docker
category_label: Docker
language: Java, Dockerfile and YAML
format: Chapter + worked system + exercises
reading_time: 40
before_next_week: "Install the current LTS version of Node.js, which includes npm, and check that node --version and npm --version both print a version."
---

## Learning goals
{: #learning-goals }

By the end of this chapter, you should be able to:

- List what a running program needs from its environment, and keep configuration out of the code.
- Explain images, containers, layers, and registries, and how a container differs from a virtual machine.
- Write a multi-stage Dockerfile that builds a Java application and runs it with only a runtime, as a non-root user.
- Build, run, inspect, and stop containers, and publish a port.
- Connect containers over a network by service name, and keep data in a volume.
- Run an application and its database together with Docker Compose, with health checks and secrets kept out of the file.
- Draw a deployment view of where each part runs, and record the decision.

**Starting point:** the layered desk, JDBC, and the allocation view from {% include week.html key="architecture" %}, secrets in environment variables from {% include week.html key="security" %}, and the Maven build from {% include week.html key="build-tools" %}. You need Docker Desktop on Windows or macOS, or Docker Engine on Linux.

## It works on my machine
{: #scenario }

The lending desk from {% include week.html key="architecture" %} stored its loans in H2, inside the Java process, and its ADR ended with a promise: "Revisit this decision when the application moves into containers, where the database becomes a separate service." That time has come. The IT desk wants loans to survive a restart, and wants to run the desk on a server that nobody on the team has ever logged in to.

Handing over a jar is not enough. To run it, the server needs the right Java version, a PostgreSQL server with a database and a user, the driver jar in the right folder, and four settings that match. Each of those is a step someone can do slightly differently, and the result is the oldest excuse in software: *it works on my machine*.

This chapter packages the desk so that the whole system — application, database, network, and storage — starts on any machine with Docker using one command. The example is [docker-desk]({{ site.repository_url }}/tree/main/examples/week-11/docker-desk): a smaller desk with three endpoints, PostgreSQL instead of H2, and every setting read from the environment.

## What a running program needs
{: #processes }

A program on disk does nothing. When you start it, the operating system creates a **process**: a running instance with its own memory, its own process ID, and a few things it inherits from whoever started it. Before containers make sense, it is worth listing what the desk's process depends on:

| Need | For the desk | Where it comes from without Docker |
| --- | --- | --- |
| A runtime | Java 21 | installed on the machine, hopefully the right version |
| Libraries | the PostgreSQL JDBC driver | copied next to the jar by Maven |
| Configuration | database URL, user, password, port | **environment variables** |
| A network port | 8080 to listen on | must be free on that machine |
| Other services | a PostgreSQL server | installed and configured separately |
| Files | the database's data | wherever PostgreSQL was told to keep them |

The configuration row is the one the code controls. The desk reads all of it from the environment, so the same jar runs on a laptop, in a container, and on a server without being rebuilt. This rule — **configuration in the environment, not in the code** — is one of the principles of the widely cited *Twelve-Factor App*, and {% include week.html key="security" %} already applied it to the password.

```java
static DeskConfig from(Map<String, String> environment) {
    return new DeskConfig(
            Integer.parseInt(environment.getOrDefault("PORT", "8080")),
            required(environment, "DESK_DB_URL"),
            required(environment, "DESK_DB_USER"),
            required(environment, "DESK_DB_PASSWORD"));
}
```

Run the jar on a laptop with nothing set, and it stops at once and says what is missing:

```text
$ java -jar target/docker-desk.jar
Exception in thread "main" java.lang.IllegalStateException: Set the environment variable DESK_DB_URL
	at DeskConfig.required(DeskConfig.java:24)
	at DeskConfig.from(DeskConfig.java:16)
	at DeskConfig.fromEnvironment(DeskConfig.java:10)
```

Set the variables, and it gets one step further, then fails on the next row of the table — there is no PostgreSQL on this laptop:

```text
Starting the lending desk: port=8080, database=jdbc:postgresql://localhost:5432/desk, user=desk, password=****
Exception in thread "main" java.lang.IllegalStateException: Cannot reach the database at jdbc:postgresql://localhost:5432/desk
Caused by: org.postgresql.util.PSQLException: Connection to localhost:5432 refused. Check that the hostname and port are correct and that the postmaster is accepting TCP/IP connections.
```

(Lines starting with `at` are left out here and below.) Both failures are good failures: early, loud, and specific. But the table still has three rows that depend on what is installed on the machine. That is what containers fix.

## Images and containers
{: #images-containers }

Docker packages a program together with everything in the first three rows of that table — runtime, libraries, the operating system files they need — into an **image**. An image is a read-only template, built once and copied anywhere. A **container** is a running instance of an image: a process, started from the image's files, with its own isolated view of the file system, the network, and other processes.

The relationship is the one between a class and its objects in {% include week.html key="design" %}: one image, any number of containers, each with its own state. Delete a container and start a new one from the same image, and you are back to exactly the image's contents.

A container is **not a virtual machine**. A virtual machine emulates a whole computer and boots its own operating system kernel; a container is an ordinary process on the host's Linux kernel, fenced off by kernel features. That is why a container starts in a fraction of a second and an image can be a few hundred megabytes rather than gigabytes. On Windows and macOS, Docker Desktop runs one small Linux virtual machine in the background, and all containers share it.

Images are stored and shared through a **registry**. The default one is **Docker Hub**, where projects publish **official images** such as `postgres`, `eclipse-temurin` (a Java runtime), and `maven`. An image name has up to three parts: the registry (`docker.io`, the default), the repository (`library/postgres`, where `library/` marks an official image), and a **tag** naming a version:

```text
docker.io/library/postgres:17
```

`docker pull postgres:17` downloads it; a missing image is pulled automatically the first time it is used. Tags can be moved by their publisher — `postgres:17` follows the latest 17.x release, which was 17.12 when this chapter was written — so a build that must be repeatable pins the exact image by its **digest**, `postgres:17@sha256:…`, which can never change.

## Writing a Dockerfile
{: #dockerfile }

An image is built from a **Dockerfile**: a list of instructions, each of which adds a **layer** of files or settings on top of the one before. This is the desk's:

{% highlight dockerfile %}
{% include_relative examples/week-11/docker-desk/Dockerfile %}
{% endhighlight %}

It has two **stages**. The first, named `build`, starts from an image that contains Maven and a full JDK, copies in the project, and runs `mvn package`. The second starts again from a much smaller image that has only a Java runtime, and copies just two things out of the first stage: the jar and the `lib` folder with the PostgreSQL driver. Maven, the JDK, the source code, and Maven's downloaded plugins all stay behind in the build stage and never reach the final image. The POM's `maven-jar-plugin` settings make the jar runnable with `java -jar`, looking for its libraries in `lib/`.

The sizes show what that buys:

| Image | Size |
| --- | --- |
| `maven:3.9-eclipse-temurin-21` (the build stage's base) | 539 MB |
| `eclipse-temurin:21-jre` (the runtime base) | 320 MB |
| `docker-desk` (the result) | 321 MB |

`docker image history docker-desk` lists the result's layers. Of its 321 MB, the desk itself is the `lib` folder (1.47 MB) and the jar (10.1 kB); the rest is the operating system files and the Java runtime, which every Java image built on `eclipse-temurin:21-jre` shares on disk.

Three details in the file are deliberate.

- **Order for the cache.** Docker reuses a layer if its instruction and its inputs have not changed. The POM is copied and the dependencies downloaded *before* the source is copied, so editing a Java file does not repeat the download.
- **Not root.** By default, a container's process runs as `root` inside the container. `useradd` and `USER desk` make the desk run as an ordinary user, so a bug in the desk cannot change the files of the image it runs from.
- **`EXPOSE` documents, it does not open.** It says the program listens on 8080. Making that port reachable from outside is a decision for whoever runs the container.

A `.dockerignore` file lists what `docker build` should not send to the builder — here `target/` and `.env`, so stale build output and the local password never end up inside an image.

## Building an image
{: #building }

`docker build` reads the Dockerfile in the current folder and gives the result a name with `-t`:

```bash
docker build -t docker-desk .
```

The first build took a while: the step that downloads Maven's dependencies alone took 41.6 seconds. Then one line in `Main.java` was changed and the image was built again. With `--progress=plain`, Docker shows which steps it reused (`CACHED`) and which it ran:

```text
#8 [build 3/6] COPY pom.xml .
#8 CACHED
#9 [build 2/6] WORKDIR /src
#9 CACHED
#10 [build 4/6] RUN mvn --batch-mode --no-transfer-progress dependency:go-offline
#10 CACHED
#11 [build 5/6] COPY src ./src
#11 DONE 0.5s
#12 [build 6/6] RUN mvn --batch-mode --no-transfer-progress package -DskipTests
#12 DONE 23.3s
#13 [stage-1 2/5] WORKDIR /app
#13 CACHED
#14 [stage-1 3/5] RUN useradd --system desk
#14 CACHED
#15 [stage-1 4/5] COPY --from=build /src/target/lib ./lib
#15 CACHED
#16 [stage-1 5/5] COPY --from=build /src/target/docker-desk.jar .
#16 DONE 0.8s
```

The source changed, so everything from `COPY src` onwards ran again. The download and the `lib` layer did not: the POM had not changed, so neither had the libraries. (The steps of the two stages are interleaved because Docker runs independent steps in parallel.) Had the POM been copied together with the source, every one-line change would have downloaded every dependency again.

The image skips the tests with `-DskipTests`. That is a choice, not a shortcut: the tests run on every push in CI, before any image is built, as you will see in [The build on every push](#ci).

## Running a container
{: #running }

`docker run` creates a container from an image and starts it. Run the desk's image with nothing else, and it behaves exactly like the jar on the laptop — the container has its own environment, and it is empty:

```text
$ docker run --rm docker-desk
Exception in thread "main" java.lang.IllegalStateException: Set the environment variable DESK_DB_URL
```

That is the point of the configuration rule: the image is the same everywhere, and whoever runs it supplies the environment. The flags you will use most:

| Command or flag | What it does |
| --- | --- |
| `docker run IMAGE` | create and start a container |
| `--rm` | delete the container when it stops |
| `--detach`, `-d` | run in the background and print the container's ID |
| `--env NAME=value`, `--env-file .env` | set environment variables |
| `--publish 8080:8080`, `-p` | forward a port on the host to a port in the container |
| `--name desk` | give the container a name instead of a random one |
| `docker ps` | list running containers (`-a` includes stopped ones) |
| `docker logs desk` | show what the container printed |
| `docker exec desk COMMAND` | run another command inside a running container |
| `docker stop desk`, `docker rm desk` | stop it, then delete it |
| `docker images` | list the images on this machine |

A published port is written **host:container**. `-p 8081:8080` means "connections to port 8081 on my machine go to port 8080 in the container."

### Inside a container, localhost is the container

One consequence of isolation surprises almost everyone once. Inside a container, `localhost` means *that container*, not your computer and not another container.

It bites in both directions. Point the desk at `localhost:5432` while PostgreSQL runs in another container, and the connection is refused, because nothing listens on port 5432 *inside the desk's container*:

```text
$ docker run --rm --network docker-desk_default --env-file .env --env DESK_DB_USER=desk --env DESK_DB_URL=jdbc:postgresql://localhost:5432/desk docker-desk
Starting the lending desk: port=8080, database=jdbc:postgresql://localhost:5432/desk, user=desk, password=****
Exception in thread "main" java.lang.IllegalStateException: Cannot reach the database at jdbc:postgresql://localhost:5432/desk
Caused by: org.postgresql.util.PSQLException: Connection to localhost:5432 refused. Check that the hostname and port are correct and that the postmaster is accepting TCP/IP connections.
```

And the server must not listen only on `localhost` either. Last week's `LendingApi` bound its server to `"localhost"`, which is a sensible default on a laptop: nobody else on the network can reach it. Inside a container, Docker's published port arrives on the container's network interface, not on its `localhost`, so such a server can never be reached. To see it fail, the desk was built once with `"localhost"` and published on port 8081:

```text
$ docker logs desk-localhost-only
Starting the lending desk: port=8080, database=jdbc:postgresql://db:5432/desk, user=desk, password=****
Listening on port 8080
$ curl localhost:8081/health
curl: (56) Recv failure: Connection was reset
```

The log says it is listening, and it is — on an address that nothing outside the container can use. The real `DeskServer` passes no host name, which means "every interface":

```java
// No host name: listen on every network interface. Inside a container,
// "localhost" is the container itself, so a server bound only to it
// cannot be reached through a published port.
this.server = HttpServer.create(new InetSocketAddress(port), 0);
```

## Networks and volumes
{: #networks-volumes }

Two more pieces turn single containers into a system.

A **network** lets containers talk to each other. On a user-defined network — Compose creates one for every project — Docker runs a small DNS service, so a container reaches another by its **name**. The desk's database URL is `jdbc:postgresql://db:5432/desk`: `db` is the name of the database's container, not a machine anyone configured. Ports used only between containers do not need to be published at all, and the database's are not: from outside, nobody can connect to PostgreSQL directly, which is exactly what {% include week.html key="security" %} would ask for.

A **volume** keeps data outside the container. A container's own file system is disposable: delete the container, and everything written inside it is gone. That is right for the desk, which keeps no files, and wrong for a database. A **named volume** is storage that Docker manages and that outlives any container; mounted at the place where PostgreSQL keeps its files, it holds the loans across restarts, upgrades, and re-creations of the database container.

The difference between data in a container and data in a volume is easiest to see with Compose, so it comes next.

## Running the whole system with Compose
{: #compose }

Starting two containers, a network, and a volume by hand, with the right names and the right environment, is exactly the kind of error-prone procedure this chapter set out to remove. **Docker Compose** describes a multi-container application in one file and starts it with one command. This is the desk's `compose.yaml`:

{% highlight yaml %}
{% include_relative examples/week-11/docker-desk/compose.yaml %}
{% endhighlight %}

Each entry under `services` becomes a container. Reading it from the top:

- **`db`** runs the official `postgres:17` image. Its environment variables are the image's documented way of creating a database and a user on first start. The named volume `desk-data` is mounted where that image keeps its data. The **health check** runs `pg_isready` inside the container every two seconds, so Docker knows not just whether the process is running but whether PostgreSQL accepts connections.
- **`app`** is built from the Dockerfile in the same folder. It gets the database URL, which uses the service name `db`, and publishes port 8080. **`depends_on` with `condition: service_healthy`** makes Compose wait until the database's health check passes before starting the desk — without it, the desk could start first, fail to connect, and stop. The desk's own health check calls its `/health` endpoint.
- **The password is not in the file.** `${DESK_DB_PASSWORD:?…}` takes it from the environment or from a file named `.env` next to `compose.yaml`. The repository contains `.env.example`; you copy it to `.env` and choose a password, and `.gitignore` keeps `.env` out of Git. Forget, and Compose refuses to start with the message written in the file:

```text
$ docker compose up --detach
error while interpolating services.app.environment.DESK_DB_PASSWORD: required variable DESK_DB_PASSWORD is missing a value: Set DESK_DB_PASSWORD in .env
```

With `.env` in place, one command builds the image, creates the network and the volume, and starts both containers in order. `--wait` returns only when both are healthy:

```text
$ docker compose up --build --detach --wait
 Image docker-desk-app Built
 Volume docker-desk_desk-data Created
 Network docker-desk_default Created
 Container docker-desk-db-1 Started
 Container docker-desk-db-1 Healthy
 Container docker-desk-app-1 Started
 Container docker-desk-app-1 Healthy
$ docker compose ps
NAME                IMAGE             COMMAND                  SERVICE   CREATED         STATUS                   PORTS
docker-desk-app-1   docker-desk-app   "java -jar docker-de…"   app       9 seconds ago   Up 5 seconds (healthy)   0.0.0.0:8080->8080/tcp, [::]:8080->8080/tcp
docker-desk-db-1    postgres:17       "docker-entrypoint.s…"   db        9 seconds ago   Up 8 seconds (healthy)   5432/tcp
$ docker compose logs app
app-1  | Starting the lending desk: port=8080, database=jdbc:postgresql://db:5432/desk, user=desk, password=****
app-1  | Listening on port 8080
```

(The `up` output is shortened to its main lines.) Note the `PORTS` column: the desk's 8080 is published on the host, while PostgreSQL's 5432 is listed without an arrow — reachable on the network, invisible from outside. Then the desk answers as before, now with PostgreSQL behind it:

```text
$ curl -s -w '%{http_code}\n' localhost:8080/health
ok
200
$ curl -s -w '%{http_code}\n' --data item=P-1 --data student=Nino localhost:8080/loans
P-1 lent to Nino
201
$ curl -s -w '%{http_code}\n' --data item=P-1 --data student=Luka localhost:8080/loans
P-1 is already lent
409
$ curl -s -w '%{http_code}\n' --data item=L-7 --data student=Giorgi localhost:8080/loans
L-7 lent to Giorgi
201
$ curl -s localhost:8080/loans
L-7 Giorgi
P-1 Nino
```

`docker compose exec` runs a command inside a service's container — here PostgreSQL's own client, to look at the table directly:

```text
$ docker compose exec db psql --username=desk --dbname=desk --command 'SELECT * FROM loan;'
 item_id | student
---------+---------
 P-1     | Nino
 L-7     | Giorgi
(2 rows)
```

### What survives

`docker compose down` stops and **deletes** both containers and the network. Then `up` creates new ones:

```text
$ docker compose down
 Container docker-desk-app-1 Removed
 Container docker-desk-db-1 Removed
 Network docker-desk_default Removed
$ docker compose up --detach --wait
$ curl -s localhost:8080/loans
L-7 Giorgi
P-1 Nino
```

The loans are still there, because they were never in the containers: they were in the volume, which `down` leaves alone. `docker compose down --volumes` deletes the volume too, and with it every loan — the right command for a clean test run, and the wrong one for a real desk:

```text
$ docker compose down --volumes
 Container docker-desk-app-1 Removed
 Container docker-desk-db-1 Removed
 Volume docker-desk_desk-data Removed
 Network docker-desk_default Removed
```

### When the database goes away

A separate database is a separate thing that can stop. `docker compose stop db` stops only the database container. The desk keeps running, and its health endpoint tells the truth:

```text
$ docker compose stop db
$ curl -s -w '%{http_code}\n' localhost:8080/health
database unavailable
503
$ docker compose start db
$ curl -s -w '%{http_code}\n' localhost:8080/health
ok
200
```

`503 Service Unavailable` is a `5xx` status, so it blames the server side, as in {% include week.html key="architecture" %}; but unlike `500`, it says the problem is a temporary lack of something the service needs, not a bug. Health endpoints like this one are how platforms, load balancers, and Compose itself decide whether a container should get traffic, which {% include week.html key="operations" %} builds on.

The old command was `docker-compose`, with a hyphen: Compose version 1, a separate Python program, now retired. Today Compose is part of Docker as `docker compose`, and `compose.yaml` is the preferred file name, although `docker-compose.yml` still works.

## The deployment view
{: #deployment-view }

{% include week.html key="architecture" cap=true %} described three views of a system and left the third — the allocation view, also called the **deployment view** — at "one JVM on one laptop." It answers a question the other two cannot: *where does each part run, and what connects them?*

```mermaid
flowchart TD
    C(["Browser or curl"]) -- "HTTP to port 8080" --> P
    subgraph host["Docker host: a laptop or a server"]
        P["Published port 8080"] --> APP
        subgraph net["Network: docker-desk_default"]
            APP["Container: app<br/>image docker-desk-app<br/>Java 21 runtime"] -- "JDBC to db:5432" --> DB["Container: db<br/>image postgres:17"]
        end
        DB -- "stores files in" --> V[("Volume: desk-data")]
    end
```

That is a **sketch** of a deployment view. A UML deployment diagram draws machines and execution environments as three-dimensional boxes called **nodes**, and the files deployed to them as **artifacts**; Mermaid cannot draw those, so this is a labelled flowchart, as the sketches in {% include week.html key="requirements" %} and {% include week.html key="architecture" %} were. In UML terms, the Docker host is a device node, each container is an execution environment node, and the jar and the images are artifacts.

Compare it with the component view in {% include week.html key="architecture" %}. That picture had a database inside the Java process; this one has two containers, and the arrow between them is now a network connection that can fail, which is why the desk gained a health check. Changing where things run changed what the code had to handle. That is why the deployment view is architecture and not an afterthought.

## Recording the decision
{: #decision }

Moving the database out of the process is the decision that ADR 1 asked to revisit, so it gets ADR 2, in the same three-part format:

{% highlight markdown %}
{% include_relative examples/week-11/docker-desk/docs/adr/0002-database-as-a-separate-service.md %}
{% endhighlight %}

The consequences include two costs that are easy to forget: the volume now holds personal data, which needs backups and protection like any other copy ({% include week.html key="security" %}), and the fast tests still run against H2, so only a test against the real containers can catch a difference between H2 and PostgreSQL.

## The build on every push
{: #ci }

The workflow `.github/workflows/docker-desk.yml` has two jobs. The first runs `mvn clean verify`, as in previous weeks: ten tests, with H2 in PostgreSQL mode standing in for the real database. The second runs only if the first passes, and does what this chapter did by hand on a fresh GitHub machine, which already has Docker installed:

```yaml
- name: Build the image and start both containers
  run: docker compose up --build --detach --wait
- name: Lend an item through the running containers
  run: |
    curl --fail --silent localhost:8080/health
    curl --fail --silent --data item=P-1 --data student=Nino localhost:8080/loans
    test "$(curl --fail --silent localhost:8080/loans)" = "P-1 Nino"
```

That is a **smoke test**: not a thorough check, just proof that the built system starts and answers — the test that ADR 2 says the H2 tests cannot replace. The password comes from the job's environment, set to a throw-away value for a database that exists only for the length of the job; a real deployment would use a repository secret, as {% include week.html key="security" %} showed. A final step runs `docker compose down --volumes` even if a check failed. [Workflow source]({{ site.repository_url }}/blob/main/.github/workflows/docker-desk.yml) · [Runs on GitHub]({{ site.repository_url }}/actions/workflows/docker-desk.yml)

{% include week.html key="delivery" cap=true %} takes the next step: building the image once, giving it a version, and delivering that exact image.

## Check your understanding
{: #check-understanding }

<details markdown="1">
<summary>What is the difference between an image and a container?</summary>

An image is a read-only template: files and settings, built once, stored in a registry, and identical wherever it is copied. A container is a running instance of an image, with its own writable layer and its own process. One image can run as many containers; deleting a container does not change the image.

</details>

<details markdown="1">
<summary>Why does the Dockerfile copy `pom.xml` and download dependencies before copying `src`?</summary>

For the layer cache. Docker reuses a step when the step and its inputs are unchanged. Source files change all the time and the POM rarely does, so putting the download after `COPY pom.xml` alone means an ordinary code change reuses the downloaded libraries. In the rebuild shown above, that step was `CACHED`.

</details>

<details markdown="1">
<summary>The desk runs in one container and PostgreSQL in another. Why does `jdbc:postgresql://localhost:5432/desk` fail?</summary>

Inside a container, `localhost` is that container. Nothing listens on port 5432 inside the desk's container, so the connection is refused. On the Compose network, the database is reached by its service name, `db`.

</details>

<details markdown="1">
<summary>`compose.yaml` publishes port 8080 for the app but no port for the database. Is the database unreachable?</summary>

Only from outside. Containers on the same network reach each other on any port they listen on; publishing is needed only for connections from the host or beyond. Leaving the database unpublished means nobody can try passwords against it from the network, while the desk still connects to `db:5432`.

</details>

<details markdown="1">
<summary>After `docker compose down` and `up`, the loans were still there. After `down --volumes`, they were gone. Why?</summary>

The loans were stored by PostgreSQL in the named volume `desk-data`, not in the container's own file system. `down` deletes containers and the network but keeps volumes; `--volumes` deletes them too. Anything a container writes outside a volume is lost when the container is deleted.

</details>

<details markdown="1">
<summary>What does `depends_on` with `condition: service_healthy` guarantee, and what does it not?</summary>

It guarantees that Compose starts the desk only after the database's health check has passed, so the desk does not fail at start-up because PostgreSQL is still initialising. It does not keep the database up afterwards: if the database stops later, the desk's requests fail, which is why the desk also reports its own health, as the `503` above showed.

</details>

## Your turn
{: #your-turn }

### Run it and inspect it

1. Download the [docker-desk]({{ site.repository_url }}/tree/main/examples/week-11/docker-desk) project, copy `.env.example` to `.env`, and choose a password.
2. Run `docker compose up --build --detach --wait`, and repeat the curl session from [Running the whole system with Compose](#compose).
3. Run `docker compose exec app whoami`. Which user is the desk running as, and which line of the Dockerfile decided it?
4. Change one line in `DeskServer.java`, run `docker compose up --build --detach --wait` again, and find which build steps were `CACHED`.
5. Run `docker compose down --volumes` when you are done.

<details markdown="1">
<summary>What you should find</summary>

`whoami` prints `desk`, set by `USER desk` in the runtime stage. On the rebuild, the steps up to and including the dependency download are cached, as is the `lib` layer in the runtime stage; `COPY src`, `mvn package`, and the jar copy run again. If the download step runs again, check whether you changed `pom.xml`.

</details>

### Break the order

1. Remove the whole `depends_on` block from the `app` service.
2. Run `docker compose down --volumes`, then `docker compose up --detach`, and look at `docker compose logs app` straight away.
3. Explain what you see, and whether it happens every time.

<details markdown="1">
<summary>What you should find</summary>

When this chapter was written, the desk exited in three tries out of three:

```text
app-1  | Starting the lending desk: port=8080, database=jdbc:postgresql://db:5432/desk, user=desk, password=****
app-1  | Exception in thread "main" java.lang.IllegalStateException: Cannot reach the database at jdbc:postgresql://db:5432/desk
app-1  | Caused by: org.postgresql.util.PSQLException: Connection to db:5432 refused. Check that the hostname and port are correct and that the postmaster is accepting TCP/IP connections.
```

`docker compose ps --all` shows the app as `Exited (1)` next to a healthy database. The desk started while PostgreSQL was still creating its database on the empty volume. On another machine it may sometimes win the race, and that makes it worse, not better: a failure that appears only sometimes is the hardest kind to diagnose. Put `depends_on` back. Real systems often also let the application retry its first connection for a while.

</details>

### Add a service

The desk wants a web page where staff can browse the database without the command line.

1. Add a third service to `compose.yaml` using the official `adminer` image, publishing its port 8080 as port 8081 on the host.
2. Open `http://localhost:8081` and sign in to the `db` server with the desk's user, database, and password.
3. Draw the new deployment view.
4. Write one consequence of this change for ADR 2's list. Should this service run on the real desk's server?

<details markdown="1">
<summary>One reasonable answer</summary>

```yaml
  adminer:
    image: adminer
    ports:
      - "8081:8080"
```

Adminer joins the same network, so in its sign-in form the server is `db`, not `localhost`. The deployment view gains a third container on the network and a second published port. The consequence: the database is now reachable from outside through a web page, protected only by its password — useful on a laptop, and a hole in production. A good answer keeps it for development only, for example in a separate `compose.dev.yaml`.

</details>

## Summary and key terms
{: #summary }

- A running program is a process, and it needs a runtime, libraries, configuration, ports, other services, and files. Configuration belongs in the environment, so the same build runs everywhere.
- An image is a read-only package of a program and everything it needs; a container is a running, isolated instance of it. Containers share the host's kernel, so they are lighter than virtual machines.
- Images are built in layers from a Dockerfile and shared through registries such as Docker Hub. Tags can move; digests cannot.
- A multi-stage Dockerfile builds with a JDK and ships with only a runtime. Order instructions for the cache, and do not run as root.
- Inside a container, `localhost` is the container: servers listen on every interface, and containers reach each other by name on a shared network.
- Volumes keep data beyond the life of a container. `down` keeps them; `down --volumes` deletes them.
- Compose starts a multi-container system from one file, waits for health checks, and takes secrets from the environment or an uncommitted `.env`.
- A deployment view shows where each part runs and how the parts connect; moving the database into its own container added a network connection that the code now has to handle.

| English | ქართული |
| --- | --- |
| Process | პროცესი |
| Runtime environment | გაშვების გარემო (runtime environment) |
| Environment variable | გარემოს ცვლადი (environment variable) |
| Containerization | კონტეინერიზაცია |
| Image | იმიჯი |
| Container | კონტეინერი |
| Building an image | იმიჯის აწყობა |
| Running a container | კონტეინერის გაშვება |
| Layer | შრე (layer) |
| Registry (Docker Hub) | Docker-ის საცავი (registry) |
| Port publishing | პორტის გამოქვეყნება (port publishing) |
| Network | ქსელი |
| Volume | მონაცემთა ტომი (volume) |
| Multi-container project (Docker Compose) | მრავალკონტეინერიანი პროექტი |
| Health check | მდგომარეობის შემოწმება (health check) |
| Deployment | განთავსება |
| Deployment view | განთავსების ხედი |

## Further reading
{: #further-reading }

- [Docker Docs: Get started](https://docs.docker.com/get-started/) — images, containers, and Compose, with exercises.
- [Docker Docs: Dockerfile reference](https://docs.docker.com/reference/dockerfile/) and [Multi-stage builds](https://docs.docker.com/build/building/multi-stage/) — every instruction used in this chapter.
- [Docker Docs: Compose file reference](https://docs.docker.com/reference/compose-file/) — `services`, `depends_on`, `healthcheck`, `volumes`, and variable interpolation.
- Jeff Nickoloff, *Docker in Action*, Manning — the course's reference book on Docker; read the chapters on images, networking, and volumes.
- [The Twelve-Factor App](https://12factor.net/), especially [III. Config](https://12factor.net/config) — why configuration belongs in the environment.
- [Docker Hub: postgres](https://hub.docker.com/_/postgres) — the official image's environment variables, data directory, and initialisation behaviour.
