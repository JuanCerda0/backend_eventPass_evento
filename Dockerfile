# syntax=docker/dockerfile:1

FROM eclipse-temurin:17-jdk-alpine-3.24 AS build
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 \
    for attempt in 1 2 3; do \
      ./mvnw -B -ntp dependency:go-offline && exit 0; \
      sleep $((attempt * 10)); \
    done; \
    exit 1
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -ntp -Dmaven.test.skip=true package && \
    java -Djarmode=tools -jar target/eventos-0.0.1-SNAPSHOT-exec.jar extract --layers --destination extracted

FROM eclipse-temurin:17-jre-alpine-3.24
WORKDIR /app
ARG VCS_REF=unknown
LABEL org.opencontainers.image.title="EventPass Eventos" \
      org.opencontainers.image.revision="${VCS_REF}"
COPY --from=build --chown=10001:10001 /workspace/extracted/dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=10001:10001 /workspace/extracted/application/ ./
USER 10001:10001
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "eventos-0.0.1-SNAPSHOT-exec.jar"]
