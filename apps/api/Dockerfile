# Build from the repository root: docker build -f apps/api/Dockerfile -t ustami-api .
# The Hören recordings must be in content/, node tools/media.mjs fetch downloads them.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk@sha256:a23dfdaf46f0fed2a5332565fe504fc02cfe0149ca68f6a58722ab96020cf68d AS build
WORKDIR /src
COPY apps/api/ ./
# Maven Central sometimes answers 429 to shared CI addresses. Gradle retries 429 and 5xx answers,
# here five times with a backoff that starts at 3 s and doubles.
RUN ./gradlew bootJar --no-daemon --console=plain \
    -Dorg.gradle.internal.repository.max.retries=5 \
    -Dorg.gradle.internal.repository.initial.backoff=3000

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b
RUN useradd --system --home-dir /app ustami
WORKDIR /app
COPY --from=build /src/build/libs/*-SNAPSHOT.jar ustami.jar
COPY LICENSE ./
COPY analytics/metrics.json ./
COPY content ./content
# Reachable from outside, the server starts only with an explicit USTAMI_PUBLISHED_CONTENT_ONLY.
ENV USTAMI_BIND=0.0.0.0 USTAMI_CONTENT=/app/content USTAMI_METRICS=/app/metrics.json
USER ustami
EXPOSE 8091
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "ustami.jar"]
