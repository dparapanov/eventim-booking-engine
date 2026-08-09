# Expects the jar to already exist: `./gradlew :services:booking-service:bootJar`.
# Building Gradle inside the image would mean shipping the whole repo as build
# context and re-resolving dependencies on every change; kbld drives this file
# after the Gradle build, so the fast path stays fast.
#
# Build context is this directory:
#   docker build -t booking-service services/booking-service

FROM eclipse-temurin:21-jre-alpine AS extractor
WORKDIR /extract
ARG JAR_FILE=build/libs/*.jar
COPY ${JAR_FILE} application.jar
# Split the fat jar into layers so dependency layers stay cached across rebuilds.
RUN java -Djarmode=tools -jar application.jar extract --layers --launcher --destination /layers

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S -g 1001 spring && adduser -S -u 1001 -G spring spring

# Ordered least- to most-frequently changed.
COPY --from=extractor --chown=spring:spring /layers/dependencies/ ./
COPY --from=extractor --chown=spring:spring /layers/spring-boot-loader/ ./
COPY --from=extractor --chown=spring:spring /layers/snapshot-dependencies/ ./
COPY --from=extractor --chown=spring:spring /layers/application/ ./

USER spring:spring
EXPOSE 8080

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
