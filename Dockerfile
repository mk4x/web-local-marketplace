FROM eclipse-temurin:25-jdk AS builder
WORKDIR /app
COPY gradlew .
COPY gradle gradle
COPY build.gradle.kts settings.gradle.kts ./
COPY proto proto
COPY src src
COPY services services
RUN chmod +x gradlew
RUN ./gradlew :shadowJar --no-daemon
FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S -G app -H appuser
RUN mkdir -p /app/images && chown appuser:app /app/images
COPY --from=builder /app/build/libs/*-all.jar app.jar
USER appuser
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
