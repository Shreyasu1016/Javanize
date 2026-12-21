# syntax=docker/dockerfile:1

# ---------------------------------------------------------------------------
# Stage 1 - build the runnable fat JAR with Maven and JDK 25
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-25 AS build

WORKDIR /workspace

# Copy the project and build the executable JAR. Tests run in CI (see
# .github/workflows/ci.yml); skipping them here keeps platform builds fast.
COPY pom.xml ./
COPY src ./src
RUN mvn -B -q clean package -DskipTests

# ---------------------------------------------------------------------------
# Stage 2 - minimal JRE 25 runtime, unprivileged user
# ---------------------------------------------------------------------------
FROM eclipse-temurin:25-jre-alpine

WORKDIR /app

# Run as a non-root user.
RUN addgroup -S app && adduser -S app -G app

COPY --from=build /workspace/target/java-modernizer.jar /app/app.jar
RUN chown -R app:app /app

USER app

# PORT is injected by Render / Fly.io / Railway; defaults to 8080 elsewhere.
ENV PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD wget -qO- "http://127.0.0.1:${PORT}/health" > /dev/null 2>&1 || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
