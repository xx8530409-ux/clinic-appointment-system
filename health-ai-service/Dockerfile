# Build context is the monorepo root (see compose.yml) so the parent POM is visible.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY health-ai-service/pom.xml ./health-ai-service/pom.xml
COPY health-ai-service/src ./health-ai-service/src
RUN mvn -B -ntp -N install -DskipTests && mvn -B -ntp -DskipTests -f health-ai-service/pom.xml package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S clinic && adduser -S clinic -G clinic
COPY --from=build /build/health-ai-service/target/*.jar app.jar
USER clinic
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
