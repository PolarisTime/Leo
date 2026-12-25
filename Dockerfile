FROM maven:3.9.16-eclipse-temurin-25-noble AS build

WORKDIR /workspace

COPY pom.xml .
COPY .mvn .mvn
COPY scripts/maven.sh scripts/maven.sh
COPY src src

RUN bash scripts/maven.sh -q -DskipTests package

FROM eclipse-temurin:25-jre-noble

WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends postgresql-client curl \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /workspace/target/*.jar /app/app.jar

ENV SPRING_PROFILES_ACTIVE=prod

EXPOSE 11211

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
