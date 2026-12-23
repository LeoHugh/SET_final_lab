# Hermes Dev image for SConnect x PowSyBl.
# Base hermes-agent:exp01 only ships Node/Python; Dev requires JDK 25, Maven 3.9.16 and pnpm.
FROM hermes-agent:exp01

USER root
ENV JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64
ENV MAVEN_HOME=/opt/apache-maven-3.9.16
ENV PATH="${MAVEN_HOME}/bin:${PATH}"

RUN apt-get update \
    && apt-get install -y --no-install-recommends openjdk-25-jdk-headless git ca-certificates curl \
    && rm -rf /var/lib/apt/lists/* \
    && curl -fsSL https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.tar.gz -o /tmp/maven.tar.gz \
    && tar -xzf /tmp/maven.tar.gz -C /opt \
    && rm -f /tmp/maven.tar.gz \
    && npm install -g pnpm@11.16.0 \
    && ln -sf "$(npm prefix -g)/bin/pnpm" /usr/local/bin/pnpm \
    && ln -sf /opt/apache-maven-3.9.16/bin/mvn /usr/local/bin/mvn \
    && java -version \
    && mvn -v \
    && node -v \
    && pnpm -v
