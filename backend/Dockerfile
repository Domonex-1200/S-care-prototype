FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace
COPY backend/ backend/
COPY database/migrations/ database/migrations/
WORKDIR /workspace/backend
RUN chmod +x gradlew && ./gradlew bootJar --no-daemon

FROM eclipse-temurin:21-jre-jammy
RUN groupadd --system scare && useradd --system --gid scare scare
WORKDIR /app
COPY --from=build /workspace/backend/build/libs/backend-0.0.1-SNAPSHOT.jar app.jar
USER scare
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
