FROM eclipse-temurin:21-jdk-alpine AS build
ARG SERVICE
WORKDIR /src

COPY .mvn .mvn
COPY mvnw .
COPY db/schema.sql db/application-test.yml ./db/
COPY ${SERVICE}/pom.xml ${SERVICE}/pom.xml
COPY ${SERVICE}/src ${SERVICE}/src
RUN sh ./mvnw -B -DfailIfNoTests=true -f "${SERVICE}/pom.xml" verify && \
    cp "${SERVICE}/target/app.jar" /app.jar

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app.jar app.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]
