FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build/backend
COPY backend/ ./
RUN mvn --batch-mode -DskipTests package

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY --from=build /build/backend/target/*.jar /app/fishminer.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/fishminer.jar"]
