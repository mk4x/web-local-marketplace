FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts settings.gradle.kts gradle.properties ./
COPY proto proto
COPY services/contracts services/contracts
COPY services/accounts services/accounts
COPY services/messaging services/messaging
COPY services/catalog services/catalog
COPY services/images services/images
COPY services/recommendations services/recommendations
RUN chmod +x gradlew
RUN ./gradlew :services:images:shadowJar --no-daemon
FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S -G app -H appuser
RUN mkdir -p /app/images && chown appuser:app /app/images
COPY --from=builder /app/services/images/build/libs/*-all.jar app.jar
USER appuser
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
