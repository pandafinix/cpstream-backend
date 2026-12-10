# Multi-stage build for the CPStream backend (Spring Boot)
# Build:  docker build -t cpstream-backend .
# Run:    docker run --env-file .env -p 8080:8080 cpstream-backend

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# Warm the dependency cache first for faster rebuilds
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre

RUN groupadd --system --gid 10001 cpstream \
    && useradd --system --uid 10001 --gid cpstream cpstream \
    && mkdir -p /data/uploads \
    && chown -R cpstream:cpstream /data

WORKDIR /app
COPY --from=build /build/target/backend-*.jar app.jar

USER cpstream

ENV PORT=8080 \
    UPLOAD_DIR=/data/uploads

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
