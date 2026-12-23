FROM eclipse-temurin:25-jre

ENV JAVA_TOOL_OPTIONS="-Djava.awt.headless=true"

WORKDIR /app

COPY target/simulation-4.4.2.jar /app/app.jar

EXPOSE 28193

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
