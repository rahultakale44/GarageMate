# ── Stage 1: Build ───────────────────────────────────────────────────────────
# Use the official Maven image that bundles JDK 21 — avoids mvnw line-ending
# issues on Windows-committed repositories.
FROM maven:3.9-eclipse-temurin-21-alpine AS build

WORKDIR /app

# Copy pom.xml first; download dependencies as a separate cached layer
COPY pom.xml ./
RUN mvn dependency:go-offline -q

# Copy source and package (skip tests — they run in CI)
COPY src/ src/
RUN mvn package -DskipTests -q

# ── Stage 2: Runtime ─────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime

# Non-root user for security
RUN addgroup -S garagemate && adduser -S garagemate -G garagemate

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar
RUN chown garagemate:garagemate app.jar
USER garagemate

# Spring Boot listens on 5000 (matches server.port in application.yml)
EXPOSE 5000

ENV SPRING_PROFILES_ACTIVE=prod

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
  CMD wget -qO- http://localhost:5000/actuator/health || exit 1

ENTRYPOINT ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-jar", "app.jar"]
