FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

ARG MODULE_NAME

COPY pom.xml .
COPY knowledge-service/pom.xml knowledge-service/
COPY order-service/pom.xml order-service/
COPY refund-service/pom.xml refund-service/
COPY agent-orchestrator/pom.xml agent-orchestrator/
COPY ${MODULE_NAME}/src ./${MODULE_NAME}/src

RUN --mount=type=bind,from=m2cache,target=/root/.m2 \
    mvn -pl ${MODULE_NAME} -am clean package -o -DskipTests

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

ARG MODULE_NAME
COPY --from=build /workspace/${MODULE_NAME}/target/*.jar /app/app.jar

ENTRYPOINT ["java", "-jar", "/app/app.jar"]