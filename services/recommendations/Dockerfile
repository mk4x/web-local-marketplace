FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts settings.gradle.kts gradle.properties ./
COPY proto proto
COPY services/contracts services/contracts
COPY services/images services/images
COPY services/catalog services/catalog
COPY services/messaging services/messaging
COPY services/accounts services/accounts
COPY services/recommendations services/recommendations
RUN chmod +x gradlew
RUN ./gradlew :services:recommendations:installDist --no-daemon

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S -G app -H appuser
COPY --from=builder /app/services/recommendations/build/install/recommendations /app/service
USER appuser
EXPOSE 50054
ENTRYPOINT ["/app/service/bin/recommendations"]