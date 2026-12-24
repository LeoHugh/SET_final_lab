FROM eclipse-temurin:25-jre

ENV JAVA_TOOL_OPTIONS="-Djava.awt.headless=true"

# Linux container fonts for headless AWT/SVG text rendering (AC-10-3)
RUN apt-get update \
    && apt-get install -y --no-install-recommends fontconfig fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/* \
    && fc-cache -f

WORKDIR /app

COPY target/simulation-4.4.2.jar /app/app.jar

EXPOSE 28193

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
