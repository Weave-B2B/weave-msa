ARG JAVA_VERSION=25
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY shared-lib/build.gradle shared-lib/
COPY project-service/build.gradle project-service/
RUN chmod +x gradlew && ./gradlew :project-service:dependencies --no-daemon > /dev/null
COPY shared-lib/src shared-lib/src
COPY project-service/src project-service/src
RUN ./gradlew :project-service:bootJar -x test --no-daemon && java -Djarmode=tools -jar project-service/build/libs/*.jar extract --layers --application-filename app.jar --destination extracted
FROM eclipse-temurin:${JAVA_VERSION}-jre
WORKDIR /app

# OpenTelemetry Java agent 버전 고정 (identity·billing과 같은 버전. 실행 시 JAVA_TOOL_OPTIONS=-javaagent:/opt/otel/opentelemetry-javaagent.jar로 켠다)
ARG OTEL_JAVA_AGENT_VERSION=2.33.1
ADD --chmod=644 \
    https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_JAVA_AGENT_VERSION}/opentelemetry-javaagent.jar \
    /opt/otel/opentelemetry-javaagent.jar
RUN chmod 755 /opt/otel \
    && chmod 644 /opt/otel/opentelemetry-javaagent.jar

RUN groupadd --system weave && useradd --system --gid weave weave
USER weave
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8083
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
