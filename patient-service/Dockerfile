# Build context is the monorepo root (see compose.yml) so the parent POM is visible.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY patient-service/pom.xml ./patient-service/pom.xml
COPY patient-service/src ./patient-service/src
RUN mvn -B -ntp -N install -DskipTests && mvn -B -ntp -DskipTests -f patient-service/pom.xml package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S clinic && adduser -S clinic -G clinic
COPY --from=build /build/patient-service/target/*.jar app.jar
USER clinic
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
