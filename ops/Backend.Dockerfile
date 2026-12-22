# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY material-management-system-app/ .
# All four targets share this layer. No runtime credentials enter the build.
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    mvn -B -ntp -Dmaven.test.skip=true -Dmaven.wagon.http.retryHandler.count=4 package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 10001 --user-group --create-home app \
    && install -d -o app -g app /app/uploads /app/logs
WORKDIR /app
ARG MODULE
COPY --from=build --chmod=0444 /build/${MODULE}/target/*-boot.jar /app/service.jar
USER 10001:10001
ENTRYPOINT ["java","-XX:ActiveProcessorCount=2","-Xmx320m","-jar","service.jar"]
