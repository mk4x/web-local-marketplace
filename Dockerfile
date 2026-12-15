FROM eclipse-temurin:25-jdk AS builder
ARG SERVICE=gateway
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts settings.gradle.kts gradle.properties ./
COPY proto proto
COPY services services
RUN chmod +x gradlew && ./gradlew ":services:${SERVICE}:installDist" --no-daemon
RUN mv "services/${SERVICE}/build/install/${SERVICE}" /app/service \
    && ln -s "${SERVICE}" /app/service/bin/start

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S -G app -H appuser \
    && mkdir -p /app/images && chown appuser:app /app/images
COPY --from=builder /app/service /app/service
USER appuser
ENTRYPOINT ["/app/service/bin/start"]
