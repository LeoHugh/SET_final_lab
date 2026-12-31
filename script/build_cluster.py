"""Build Sprint 4 Linux images without changing the source checkout or the connectivity module."""
from __future__ import annotations

import argparse
from io import BytesIO
import os
from pathlib import Path
import re
import subprocess
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[1]
CLUSTER = ROOT / "deliverable/productservices/config/cluster"
VERSION = "4.4.5"
REACTOR = "sc4-reactor"
SETTINGS = """<settings><mirrors><mirror><id>primary</id>
<url>https://repo.maven.apache.org/maven2/</url>
<mirrorOf>central,sconnect-repo</mirrorOf></mirror></mirrors></settings>"""
AGGREGATOR = """<project><modelVersion>4.0.0</modelVersion><groupId>local</groupId>
<artifactId>reactor</artifactId><version>1</version><packaging>pom</packaging>
<modules><module>deliverable/core/src</module>
<module>deliverable/connectivity/src/netty-mqtt</module></modules></project>"""
MVN = ("mvn -B -ntp -s /tmp/central.xml -Dspotbugs.skip=true -Dcheckstyle.skip=true "
       "-Dpkg.package.phase=none -Dmaven.gitcommitid.skip=true ")
TOOL = os.environ.get("SC_BUILD_IMAGE", "hermes-dev:4.4")
JVM = "MAVEN_OPTS=-Duser.home=/opt/data -Xmx1600m -XX:ActiveProcessorCount=2"


def call(*cmd):
    subprocess.run(cmd, cwd=ROOT, check=True)


def prepare_linux_pom(content: bytes) -> bytes:
    # Exclude Windows service packaging and an unpublished test classifier from
    # this disposable Linux build only. Compile the actual module test sources.
    def clean(m):
        block = m.group()
        if b"<artifactId>winsw</artifactId>" in block:
            return b""
        if b"<artifactId>dao</artifactId>" in block and b"<type>test-jar</type>" in block:
            return b""
        return block
    return re.sub(rb"<dependency>(?:(?!</dependency>).)*?</dependency>", clean, content, flags=re.S)


def add_bytes(tar, name, data):
    header = tarfile.TarInfo(name)
    header.size = len(data)
    tar.addfile(header, BytesIO(data))


def build_source(command, paths, volume, workdir, linux=False):
    # Send tracked sources only. Never copy the QA suite, config secrets or .git.
    names = subprocess.check_output(["git", "ls-files", "-z", "--", *paths], cwd=ROOT)
    with tempfile.TemporaryFile() as source:
        with tarfile.open(fileobj=source, mode="w") as tar:
            for raw in names.split(b"\0"):
                if not raw:
                    continue
                name = raw.decode("utf-8")
                path = ROOT / name
                if linux and name in ("deliverable/core/src/application/pom.xml",
                                      "deliverable/connectivity/src/transport/http/pom.xml"):
                    add_bytes(tar, name, prepare_linux_pom(path.read_bytes()))
                else:
                    tar.add(path, arcname=name, recursive=False)
            if linux:
                add_bytes(tar, "pom.xml", AGGREGATOR.encode())
        source.seek(0)
        shell = ("set -eo pipefail; tar xf -; trap 'chown -R 10000:10000 /opt/data/.m2' EXIT; "
                 + "echo '" + SETTINGS + "' > /tmp/central.xml; " + command)
        subprocess.run(["docker", "run", "--rm", "-i", "--cpus", "2", "--memory", "3g",
                        "-v", "sconnect-dev-m2:/opt/data/.m2", "-v", f"{volume}:{workdir}",
                        "-e", JVM, "--workdir", workdir, "--entrypoint", "bash", TOOL, "-c", shell],
                       stdin=source, check=True, cwd=ROOT)


def image(volume, cmd, dockerfile, name):
    with tempfile.TemporaryFile() as context:
        subprocess.run(["docker", "run", "--rm", "--network", "none", "-v", f"{volume}:/src:ro",
                        "--entrypoint", "bash", TOOL, "-ec", "cd /src; " + cmd], stdout=context, check=True)
        context.seek(0)
        with tarfile.open(fileobj=context, mode="a") as tar:
            add_bytes(tar, "Dockerfile", dockerfile.encode())
        context.seek(0)
        subprocess.run(["docker", "build", "-t", f"sconnect/{name}:{VERSION}", "-"],
                       cwd=ROOT, stdin=context, check=True)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("component", choices=["gateway", "core", "core-tests", "transport-http", "simulation", "webconsole", "all"])
    opt = p.parse_args().component
    if opt in ("gateway", "all"):
        call("docker", "build", "-f", str(CLUSTER / "gateway.Dockerfile"), "-t",
             f"sconnect/gateway:{VERSION}", str(CLUSTER))
    if opt in ("core", "core-tests", "all"):
        if opt != "core-tests":
            build_source(MVN + "-N -f deliverable/core/src/pom.xml -Djacoco.skip=true install && "
                         + MVN + "-Djacoco.skip=true -Dmaven.test.skip=true -pl deliverable/core/src/application -am clean install",
                         ["deliverable/core", "deliverable/connectivity/src/netty-mqtt"], REACTOR, "/reactor", True)
        build_source(MVN + "-f deliverable/core/src/application/pom.xml "
                     "-Dtest=*Simulation*Test,*Cluster*Test,*Redis*Test,*Admission*Test,*Idempotency*Test,*CoreSharedStorage*Test -DfailIfNoTests=true clean package org.jacoco:jacoco-maven-plugin:0.8.14:report",
                     ["deliverable/core/src/application", "deliverable/core/test"], REACTOR, "/reactor", True)
        if opt != "core-tests":
            image(REACTOR, "cd deliverable/core/src/application; tar cf - target/*-boot.jar src/main/data " +
                  " -C ../dao/src/main/resources sql cassandra", """
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY target/*-boot.jar /app/jars/core.jar
COPY src/main/data /app/data
COPY sql /app/data/sql
COPY cassandra /app/data/cassandra
CMD ["java", "-jar", "/app/jars/core.jar"]
""", "app")
    if opt == "transport-http":
        # Build from the unmodified legacy HTTP transport. Omit Windows-only
        # service packaging solely from the temporary Linux copy.
        build_source(MVN + "-f deliverable/connectivity/src/transport/http/pom.xml "
                     "-Djacoco.skip=true -Dmaven.test.skip=true clean package",
                     ["deliverable/connectivity/src/transport/http", "deliverable/connectivity/src/transport/pom.xml",
                      "deliverable/connectivity/src/pom.xml"], "sc4-http", "/http", True)
        image("sc4-http", "cd deliverable/connectivity/src/transport/http; tar cf - target/*-boot.jar", """
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY target/*-boot.jar /app/jars/http.jar
CMD ["java","-jar","/app/jars/http.jar"]
""", "transport-http")
    if opt in ("simulation", "all"):
        build_source("mvn -B -ntp -f deliverable/productservices/src/pom.xml clean verify",
                     ["deliverable/productservices"], "sc4-worker", "/worker")
        image("sc4-worker", "cd deliverable/productservices/src; tar cf - target/simulation-4.4.5.jar",
              (ROOT / "deliverable/productservices/src/Dockerfile").read_text(encoding="utf-8"), "simulation")
    if opt in ("webconsole", "all"):
        build_source("cd deliverable/webconsole/src; CI=true pnpm install --frozen-lockfile "
                     "--registry=https://registry.npmjs.org --fetch-timeout=480000 && pnpm -F webconsole build",
                     ["deliverable/webconsole/src", "script/deploy/image/webconsole.conf.template"], "sc4-console", "/web")
        image("sc4-console", "tar cf - deliverable/webconsole/src/apps/console/dist script/deploy/image/webconsole.conf.template",
              (ROOT / "script/deploy/image/webconsole.Dockerfile").read_text(encoding="utf-8"), "webconsole")


if __name__ == "__main__":
    main()
