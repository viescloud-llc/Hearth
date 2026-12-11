# syntax=docker/dockerfile:1

# --- Frontend: generate the API client from api/openapi.json and build the Angular application
FROM node:24-alpine AS frontend
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY api /build/api
COPY frontend ./
RUN npm run build

# --- Backend: build the Spring Boot jar with the frontend bundled as its static files
FROM eclipse-temurin:21-jdk AS backend
WORKDIR /build/backend
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY backend/src src
COPY --from=frontend /build/frontend/dist/hearth/browser src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
    && cp target/hearth-*.jar /build/hearth.jar

# --- Runtime: Java runtime and the application only
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S hearth && adduser -S hearth -G hearth
WORKDIR /app
COPY --from=backend /build/hearth.jar hearth.jar
USER hearth
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -q -O /dev/null http://localhost:${HEARTH_PORT:-8080}/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "hearth.jar"]
