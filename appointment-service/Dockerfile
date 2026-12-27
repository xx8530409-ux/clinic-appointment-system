# Build context is the monorepo root (see compose.yml) so the parent POM is visible.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY appointment-service/pom.xml ./appointment-service/pom.xml
COPY appointment-service/src ./appointment-service/src
RUN mvn -B -ntp -N install -DskipTests && mvn -B -ntp -DskipTests -f appointment-service/pom.xml package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S clinic && adduser -S clinic -G clinic
COPY --from=build /build/appointment-service/target/*.jar app.jar
USER clinic
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
