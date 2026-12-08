# syntax=docker/dockerfile:1
# Backend image: build with the Maven wrapper on JDK 21, run on a slim JRE 21 as a non-root user.
# No configuration or secrets are baked in: DB_URL, DB_USERNAME, DB_PASSWORD and JWT_SECRET_BASE64 come from the
# environment at run time (see compose.yaml and .env.example).

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
# The wrapper may arrive with CRLF line endings or without the executable bit from a Windows checkout.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline
COPY src src
# Tests run in CI (H2); the image build only packages the application.
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -DskipTests package \
 && cp target/backend-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app -H -h /app app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/app.jar /app/app.jar
USER app
EXPOSE 8080
# JAVA_TOOL_OPTIONS (set in compose.yaml) is read by the JVM itself.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
