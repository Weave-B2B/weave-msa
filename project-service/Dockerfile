# CI는 빌드·테스트 job이 테스트를 통과시킨 jar를 그대로 넣는다 (같은 코드를 두 번 컴파일하지 않기 위해서다):
#   docker build -f project-service/Dockerfile --build-arg JAR_SOURCE=prebuilt project-service/build/libs   # context = app.jar가 있는 폴더
# jar 이름(app.jar)과 비밀 설정 제외는 루트 build.gradle의 bootJar 설정이 정한다

# build.gradle의 toolchain 버전과 맞춘다 (변경 시 둘 다 수정)
ARG JAVA_VERSION=25
# 실행 jar를 어디서 가져올지: source(기본, 소스에서 컴파일) | prebuilt(context의 app.jar를 그대로 사용)
ARG JAR_SOURCE=source

# 1단계 (기본, JAR_SOURCE=source): 소스에서 실행 jar를 만든다. 로컬 docker build와 weave-infra의 compose(--build)가 쓴다
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS jar-source
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY shared-lib/build.gradle shared-lib/
COPY project-service/build.gradle project-service/
RUN chmod +x gradlew && ./gradlew :project-service:dependencies --no-daemon > /dev/null
COPY shared-lib/src shared-lib/src
COPY project-service/src project-service/src
RUN ./gradlew :project-service:bootJar -x test --no-daemon \
    && mkdir /jar && cp project-service/build/libs/app.jar /jar/app.jar

# 1단계 (CI, JAR_SOURCE=prebuilt): 이미 만든 jar를 context에서 가져온다
# 고르지 않은 쪽 단계는 BuildKit이 실행하지 않는다 (prebuilt면 위의 컴파일을 건너뛴다)
FROM eclipse-temurin:${JAVA_VERSION}-jre AS jar-prebuilt
COPY app.jar /jar/app.jar

# 고른 jar를 레이어(의존성·로더·스냅샷 의존성·애플리케이션)로 푼다
FROM jar-${JAR_SOURCE} AS extract
WORKDIR /workspace
RUN java -Djarmode=tools -jar /jar/app.jar extract --layers --application-filename app.jar --destination extracted

# 2단계: 실행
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
COPY --from=extract /workspace/extracted/dependencies/ ./
COPY --from=extract /workspace/extracted/spring-boot-loader/ ./
COPY --from=extract /workspace/extracted/snapshot-dependencies/ ./
COPY --from=extract /workspace/extracted/application/ ./
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8083
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
