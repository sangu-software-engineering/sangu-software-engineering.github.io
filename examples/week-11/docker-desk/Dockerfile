# Stage 1: build the jar with Maven and a full JDK.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
# Copy the POM alone first: the dependency download is cached until the POM changes.
COPY pom.xml .
RUN mvn --batch-mode --no-transfer-progress dependency:go-offline
COPY src ./src
# The tests already ran in CI with mvn verify; the image only needs the jar.
RUN mvn --batch-mode --no-transfer-progress package -DskipTests

# Stage 2: run it with only a Java runtime. Maven, the JDK, and the sources stay behind.
FROM eclipse-temurin:21-jre
WORKDIR /app
# Do not run as root inside the container.
RUN useradd --system desk
COPY --from=build /src/target/lib ./lib
COPY --from=build /src/target/docker-desk.jar .
USER desk
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "docker-desk.jar"]
