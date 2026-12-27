# Build context is the monorepo root (see compose.yml) so the parent POM is visible.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY api-gateway/pom.xml ./api-gateway/pom.xml
COPY api-gateway/src ./api-gateway/src
RUN mvn -B -ntp -N install -DskipTests && mvn -B -ntp -DskipTests -f api-gateway/pom.xml package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S clinic && adduser -S clinic -G clinic
COPY --from=build /build/api-gateway/target/*.jar app.jar
USER clinic
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
