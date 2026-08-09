# Expects the jar to already exist: `./gradlew :services:payment-service:bootJar`.
# See services/booking-service/Dockerfile for why the Gradle build stays outside.
#
# Build context is this directory:
#   docker build -t payment-service services/payment-service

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
EXPOSE 8081

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
