# Собирается из корня репозитория: docker build -f apps/api/Dockerfile -t ustami-api .
# Записи Hören должны лежать в content/, их загружает node tools/media.mjs fetch.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk@sha256:a23dfdaf46f0fed2a5332565fe504fc02cfe0149ca68f6a58722ab96020cf68d AS build
WORKDIR /src
COPY apps/api/ ./
RUN ./gradlew bootJar --no-daemon --console=plain

FROM eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b
RUN useradd --system --home-dir /app ustami
WORKDIR /app
COPY --from=build /src/build/libs/*-SNAPSHOT.jar ustami.jar
COPY LICENSE ./
COPY analytics/metrics.json ./
COPY content ./content
# Снаружи сервер запустится только с явным USTAMI_PUBLISHED_CONTENT_ONLY.
ENV USTAMI_BIND=0.0.0.0 USTAMI_CONTENT=/app/content USTAMI_METRICS=/app/metrics.json
USER ustami
EXPOSE 8091
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "ustami.jar"]
