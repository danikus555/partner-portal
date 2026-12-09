# syntax=docker/dockerfile:1
# Both services from one Gradle run: docker compose builds the shared "build" stage once and
# makes the two images from it (targets partner-service and account-service).
# Build context: repository root (the OpenAPI specs in api/ are needed at build time).
# The Gradle cache stays between builds (cache mount), so only changed code is compiled again.
FROM gradle:8.14-jdk21 AS build
WORKDIR /workspace
COPY api/ api/
COPY services/ services/
WORKDIR /workspace/services
RUN --mount=type=cache,target=/home/gradle/.gradle,sharing=locked \
    gradle :partner-service:bootJar :account-service:bootJar --no-daemon --parallel --build-cache -x test \
 && cp partner-service/build/libs/partner-service-*.jar /workspace/partner-service.jar \
 && cp account-service/build/libs/account-service-*.jar /workspace/account-service.jar

FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S app && adduser -S -G app -H -u 10001 app
WORKDIR /app
USER 10001
# Sized from the container limit (cloud ready): heap 70 % of the memory limit, the rest for
# metaspace, threads and buffers. Restart instead of running on after an out-of-memory error.
ENV JAVA_TOOL_OPTIONS="-XX:InitialRAMPercentage=30 -XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError \
 -XX:ReservedCodeCacheSize=64m -Xss512k -XX:+UseStringDeduplication -Djava.security.egd=file:/dev/urandom"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

FROM runtime AS partner-service
COPY --from=build /workspace/partner-service.jar app.jar
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --start-interval=3s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness | grep -q UP || exit 1

FROM runtime AS account-service
COPY --from=build /workspace/account-service.jar app.jar
EXPOSE 8082
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --start-interval=3s --retries=5 \
  CMD wget -qO- http://localhost:8082/actuator/health/readiness | grep -q UP || exit 1
