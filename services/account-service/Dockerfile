# syntax=docker/dockerfile:1
# Build context: repository root (the OpenAPI specs in api/ are needed at build time).
FROM gradle:8.14-jdk21 AS build
WORKDIR /workspace
COPY api/ api/
COPY services/ services/
WORKDIR /workspace/services
RUN gradle :account-service:bootJar --no-daemon -x test && cp account-service/build/libs/account-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app -H -u 10001 app
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar
USER 10001
EXPOSE 8082
# Sized from the container limit (cloud ready): heap 70 % of the memory limit, the rest for
# metaspace, threads and buffers. Restart instead of running on after an out-of-memory error.
ENV JAVA_TOOL_OPTIONS="-XX:InitialRAMPercentage=30 -XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError \
 -XX:ReservedCodeCacheSize=64m -Xss512k -XX:+UseStringDeduplication -Djava.security.egd=file:/dev/urandom"
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://localhost:8082/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
