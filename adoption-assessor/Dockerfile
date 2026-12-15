# Built from the jar produced by `./mvnw -pl adoption-assessor package`; see tdf/README.md
FROM eclipse-temurin:25-jre
COPY target/adoption-assessor-0.0.1-SNAPSHOT.jar /app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "/app.jar"]
