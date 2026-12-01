# syntax=docker/dockerfile:1
#
# Builds the crawler into a small image that any container host can run (Render, Railway, Fly.io,
# a plain `docker run`). Two stages: the first compiles the application with the full JDK, the
# second keeps only a JRE and the finished jar - so the image carries no compiler, no sources, no
# build tools.

# ---------------------------------------------------------------- stage 1: build
FROM eclipse-temurin:25-jdk AS build
WORKDIR /build

# The Maven wrapper and pom come first: Docker reuses this layer (and the downloaded dependencies)
# until pom.xml changes, so a code-only change rebuilds in seconds.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && (./mvnw -B -q dependency:go-offline || true)

COPY src/ src/
# Tests run in CI (they need Docker for PostgreSQL); the image build only has to produce the jar.
RUN ./mvnw -B -q -DskipTests package && mv target/crawler-*.jar app.jar

# ---------------------------------------------------------------- stage 2: run
FROM eclipse-temurin:25-jre
# Never run as root inside the container: a bug in the app must not become control of the container.
RUN useradd --system --uid 10001 --no-create-home crawler
WORKDIR /app
COPY --from=build /build/app.jar app.jar
USER crawler

# Use at most ~65% of the memory the host gives the container for the Java heap (the rest is for
# thread stacks, buffers and the JVM itself), and exit instead of limping on after an OutOfMemoryError
# so the platform restarts a clean process.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"

# The app listens on $PORT when the platform sets it, otherwise on 8080.
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
