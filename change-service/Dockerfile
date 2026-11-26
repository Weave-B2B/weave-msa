ARG JAVA_VERSION=25
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY shared-lib/build.gradle shared-lib/
COPY change-service/build.gradle change-service/
RUN chmod +x gradlew && ./gradlew :change-service:dependencies --no-daemon > /dev/null
COPY shared-lib/src shared-lib/src
COPY change-service/src change-service/src
RUN ./gradlew :change-service:bootJar -x test --no-daemon && java -Djarmode=tools -jar change-service/build/libs/*.jar extract --layers --application-filename app.jar --destination extracted
FROM eclipse-temurin:${JAVA_VERSION}-jre
WORKDIR /app
RUN groupadd --system weave && useradd --system --gid weave weave
USER weave
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8085
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
