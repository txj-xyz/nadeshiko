# Stage 1: Build the Angular dashboard
FROM oven/bun:1-alpine AS dashboard
WORKDIR /app/dashboard-ui

# Install dependencies first for layer caching
COPY dashboard-ui/package.json dashboard-ui/bun.lock ./
RUN bun install --frozen-lockfile

# Build — angular.json outputs to ../src/main/resources with browser files in static/
COPY dashboard-ui/ ./
RUN bun run build

# Stage 2: Build the bot
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

# Copy configuration files and gradle wrapper
COPY gradle gradle
COPY gradlew .
COPY build.gradle.kts .
COPY settings.gradle.kts .
COPY gradle.properties* ./

# Cache dependencies
RUN ./gradlew dependencies --no-daemon || true

# Copy source code, overlay the freshly built dashboard, and build
COPY src src
COPY --from=dashboard /app/src/main/resources/static src/main/resources/static
RUN ./gradlew installDist --no-daemon

# Stage 3: Runtime image (JRE only)
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY --from=build /app/build/install/nadeshiko ./

# Dashboard port
EXPOSE 8080

# Config is NOT baked into the image — mount it at runtime:
#   docker run -v ./local.yaml:/app/local.yaml -p 8080:8080 ghcr.io/<owner>/nadeshiko
ENTRYPOINT ["./bin/nadeshiko"]
