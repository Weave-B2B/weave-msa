# 인증·조직 서비스 이미지. 레포 루트에서 빌드한다 (shared-lib와 루트의 gradlew가 필요하기 때문):
#   docker build -f identity-service/Dockerfile -t weave-identity:local .
# 이미지에는 shared-lib와 identity-service만 복사한다. settings.gradle이 폴더가 있는 모듈만 등록하므로 다른 모듈이 없어도 된다

# build.gradle의 toolchain 버전과 맞춘다 (변경 시 둘 다 수정)
ARG JAVA_VERSION=25

# 1단계: 빌드
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /workspace

# 의존성 레이어 캐시: 빌드 설정이 바뀌지 않으면 재다운로드하지 않음
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY shared-lib/build.gradle shared-lib/
COPY identity-service/build.gradle identity-service/
RUN chmod +x gradlew && ./gradlew :identity-service:dependencies --no-daemon > /dev/null

COPY shared-lib/src shared-lib/src
COPY identity-service/src identity-service/src
RUN ./gradlew :identity-service:bootJar -x test --no-daemon \
    && java -Djarmode=tools -jar identity-service/build/libs/*.jar extract --layers --application-filename app.jar --destination extracted

# 2단계: 실행
FROM eclipse-temurin:${JAVA_VERSION}-jre
WORKDIR /app

# OpenTelemetry Java agent 버전 고정
ARG OTEL_JAVA_AGENT_VERSION=2.33.1

ADD --chmod=644 \
    https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_JAVA_AGENT_VERSION}/opentelemetry-javaagent.jar \
    /opt/otel/opentelemetry-javaagent.jar
RUN chmod 755 /opt/otel \
    && chmod 644 /opt/otel/opentelemetry-javaagent.jar

RUN groupadd --system weave && useradd --system --gid weave weave
USER weave

# 자주 바뀌는 레이어(application)를 마지막에 둬서 이미지 캐시를 최대한 재사용
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
