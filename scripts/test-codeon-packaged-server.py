#!/usr/bin/env python3
"""Compile existing safety tests against shipped JARs, never target/classes.

Run the normal Maven tests first to cache their existing JUnit dependencies.
Only temporary test classes are compiled here; no production sources, database,
TCP listener, robot adapter, download or package installation is used.
"""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parent.parent
TEST_ROOT = ROOT / "OpenRobertaServer/src/test/java"
TESTS = (
    "de.fhg.iais.roberta.main.LoopbackHostHandlerTest",
    "de.fhg.iais.roberta.main.ServerStarterLoopbackTest",
    "de.fhg.iais.roberta.javaServer.provider.FullRestRequestProviderImportTest",
    "de.fhg.iais.roberta.javaServer.provider.ProgramImportHttpTest",
)
REQUIRED_ENTRIES = (
    "de/fhg/iais/roberta/main/LoopbackHostHandler.class",
    "de/fhg/iais/roberta/javaServer/provider/ProgramImport.class",
    "de/fhg/iais/roberta/javaServer/provider/FullRestRequestProvider.class",
    "de/fhg/iais/roberta/javaServer/restServices/all/controller/ClientProgramController.class",
)


def java_tool(name):
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        candidate = Path(java_home) / "bin" / (name + (".exe" if os.name == "nt" else ""))
        if not candidate.is_file():
            raise RuntimeError(f"JAVA_HOME does not contain {name}")
        return str(candidate)
    tool = shutil.which(name)
    if not tool:
        raise RuntimeError(f"A JDK with {name} is required")
    return tool


def junit_dependencies(repository):
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    pom = ET.parse(ROOT / "pom.xml").getroot()
    versions = [
        dependency.findtext("m:version", namespaces=ns)
        for dependency in pom.findall("m:dependencyManagement/m:dependencies/m:dependency", ns)
        if dependency.findtext("m:groupId", namespaces=ns) == "junit"
        and dependency.findtext("m:artifactId", namespaces=ns) == "junit"
    ]
    if len(versions) != 1 or not re.fullmatch(r"4\.[0-9.]+", versions[0] or ""):
        raise RuntimeError("Expected one explicit JUnit 4 version in the parent POM")
    version = versions[0]
    junit = repository / "junit/junit" / version / f"junit-{version}.jar"
    junit_pom = junit.with_suffix(".pom")
    if not junit.is_file() or not junit_pom.is_file():
        raise RuntimeError("JUnit is not cached; run the documented Maven tests first")
    junit_root = ET.parse(junit_pom).getroot()
    hamcrest_versions = [
        dependency.findtext("m:version", namespaces=ns)
        for dependency in junit_root.findall("m:dependencies/m:dependency", ns)
        if dependency.findtext("m:groupId", namespaces=ns) == "org.hamcrest"
        and dependency.findtext("m:artifactId", namespaces=ns) == "hamcrest-core"
    ]
    if len(hamcrest_versions) != 1:
        raise RuntimeError("Expected one hamcrest-core dependency in the cached JUnit POM")
    hamcrest_version = hamcrest_versions[0]
    property_name = re.fullmatch(r"\$\{([A-Za-z0-9_.-]+)\}", hamcrest_version or "")
    if property_name:
        hamcrest_version = junit_root.findtext("m:properties/m:" + property_name.group(1), namespaces=ns)
    if not re.fullmatch(r"[0-9.]+", hamcrest_version or ""):
        raise RuntimeError("Expected a concrete hamcrest-core version in the cached JUnit POM")
    hamcrest = repository / "org/hamcrest/hamcrest-core" / hamcrest_version / f"hamcrest-core-{hamcrest_version}.jar"
    if not hamcrest.is_file():
        raise RuntimeError("Hamcrest is not cached; run the documented Maven tests first")
    return [junit.resolve(), hamcrest.resolve()]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server-jar", type=Path, default=ROOT / "application/lib/OpenRobertaServer.jar",
                        help="optional alternate artifact for a negative package regression check")
    parser.add_argument("--maven-repo", type=Path, default=Path.home() / ".m2/repository")
    args = parser.parse_args()
    server_jar = args.server_jar.resolve()
    if not server_jar.is_file():
        raise RuntimeError(f"Packaged server JAR not found: {server_jar}")
    with zipfile.ZipFile(server_jar) as archive:
        missing = sorted(set(REQUIRED_ENTRIES) - set(archive.namelist()))
        if missing:
            raise RuntimeError("Packaged server is missing safety classes: " + ", ".join(missing))
        if archive.testzip() is not None:
            raise RuntimeError("Packaged server ZIP integrity check failed")

    # An alternate JAR replaces, rather than supplements, the shipped server.
    # No Maven output directory is ever placed on either classpath.
    libraries = [server_jar] + sorted(
        path.resolve() for path in (ROOT / "application/lib").glob("*.jar")
        if path.name != "OpenRobertaServer.jar"
    )
    dependencies = junit_dependencies(args.maven_repo.resolve())
    classpath = os.pathsep.join(str(path) for path in libraries + dependencies)
    java, javac = java_tool("java"), java_tool("javac")
    version = subprocess.run([java, "-XshowSettings:properties", "-version"],
                             capture_output=True, text=True, timeout=30, check=True)
    spec = re.search(r"java\.specification\.version\s*=\s*(\d+(?:\.\d+)?)", version.stdout + version.stderr)
    if not spec:
        raise RuntimeError("Could not determine Java specification version")
    major = int(spec.group(1).split(".")[-1] if spec.group(1).startswith("1.") else spec.group(1))
    options = ["--add-opens=java.base/java.lang=ALL-UNNAMED"] if major >= 9 else []
    sources = [str(TEST_ROOT / (test.replace(".", "/") + ".java")) for test in TESTS]
    print(f"Packaged server: {server_jar}", flush=True)
    print(f"Java {major}; production classes exclusively from application JARs", flush=True)
    with tempfile.TemporaryDirectory(prefix="codeon-packaged-server-") as temporary:
        directory = Path(temporary)
        empty_sources = directory / "no-production-sources"
        empty_sources.mkdir()
        classes = directory / "test-classes"
        classes.mkdir()
        subprocess.run([javac, "-encoding", "UTF-8", "-source", "8", "-target", "8",
                        "-sourcepath", str(empty_sources), "-classpath", classpath,
                        "-d", str(classes), *sources], cwd=directory, check=True, timeout=120)
        subprocess.run([java, "-Xmx512m", *options, "-classpath", str(classes) + os.pathsep + classpath,
                        "org.junit.runner.JUnitCore", *TESTS], cwd=directory, check=True, timeout=120)
    print("Packaged HTTP host/import regression tests passed.", flush=True)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        print(f"Packaged server check failed: {Path(error.cmd[0]).name} exited with {error.returncode}; see output above. Set JAVA_HOME to a full JDK if javac is unavailable.", file=sys.stderr)
        sys.exit(1)
    except (RuntimeError, OSError, zipfile.BadZipFile, ET.ParseError,
            subprocess.TimeoutExpired) as error:
        print(f"Packaged server check failed: {error}", file=sys.stderr)
        sys.exit(1)
