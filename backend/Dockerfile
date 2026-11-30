# syntax=docker/dockerfile:1
# Build context: repository root (the OpenAPI spec in api/ is needed at build time).
FROM gradle:8.14-jdk21 AS build
WORKDIR /workspace
COPY api/ api/
COPY backend/ backend/
WORKDIR /workspace/backend
RUN gradle bootJar --no-daemon -x test && cp build/libs/partner-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app -H -u 10001 app
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar
USER 10001
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Djava.security.egd=file:/dev/urandom"
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
