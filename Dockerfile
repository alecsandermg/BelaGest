# syntax=docker/dockerfile:1

FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /app

COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN ./mvnw -B -q dependency:go-offline

COPY src/main src/main
# Testes ficam fora da imagem: os de integração exigem Docker
RUN ./mvnw -B -q clean package -Dmaven.test.skip=true

FROM eclipse-temurin:25-jre-noble
WORKDIR /app

ENV TZ=America/Sao_Paulo \
    SPRING_PROFILES_ACTIVE=prod

RUN useradd --system --uid 10001 --no-create-home belagest
COPY --from=build /app/target/*.jar app.jar
USER belagest

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
