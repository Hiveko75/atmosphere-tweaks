"""Configure one analysis over the original files and check its published inventory."""

import json
import os
from pathlib import Path
import subprocess
import sys
import time
from urllib.parse import urlencode
from urllib.request import urlopen

PROJECT = "Hiveko75_atmosphere-tweaks"
OUTPUT = Path("build/sonar")


def api(endpoint, **params):
    url = f"https://sonarcloud.io/api/{endpoint}?{urlencode(params)}"
    with urlopen(url, timeout=30) as response:
        return json.load(response)


def latest():
    return api("project_analyses/search", project=PROJECT, ps=1)["analyses"][0]


def modules():
    # The newest target consuming a shared folder supplies its classpath.
    owners = {}
    for spec in sorted(Path("versions").glob("*.properties"),
                       key=lambda p: tuple(map(int, p.stem.split(".")))):
        props = dict(line.split("=", 1) for line in spec.read_text().splitlines()
                     if "=" in line and not line.startswith("#"))
        owners[Path("src")] = (spec.stem, props["java"])
        for folder in props["folders"].split():
            owners[Path("platform", folder)] = (spec.stem, props["java"])
    return owners


def configure():
    settings = {
        "sonar.projectKey": PROJECT,
        "sonar.organization": "hiveko75",
        "sonar.sources": "Build.java,tools,.github",
        "sonar.java.binaries": str((OUTPUT / "tool").resolve()),
        "sonar.java.source": "25",
        "sonar.java.jdkHome": os.environ["JAVA_HOME_25_X64"],
        "sonar.sourceEncoding": "UTF-8",
    }
    names = []
    for folder, (version, java) in modules().items():
        name = folder.name.replace(".", "_")
        names.append(name)
        out = (OUTPUT / version).resolve()
        libs = (out / "libraries").read_text()
        sources = ["main"] if folder.name == "src" else ["java", "resources"]
        prefix = name + ".sonar."
        settings[prefix + "projectBaseDir"] = folder.as_posix()
        settings[prefix + "sources"] = ",".join(s for s in sources if (folder / s).is_dir())
        settings[prefix + "java.source"] = java
        settings[prefix + "java.jdkHome"] = os.environ[f"JAVA_HOME_{java}_X64"]
        settings[prefix + "java.binaries"] = str(out / "main")
        settings[prefix + "java.libraries"] = libs
        if (folder / "test").is_dir():
            settings[prefix + "tests"] = "test"
            # Sonar resolves tests separately. Include the same mod classes as analysisBytecode.
            settings[prefix + "java.test.binaries"] = f"{out / 'test'},{out / 'main'}"
            settings[prefix + "java.test.libraries"] = libs
        print(f"{folder} uses Minecraft {version}, Java {java}")
    settings["sonar.modules"] = ",".join(names)
    Path("sonar-project.properties").write_text("".join(f"{k}={v}\n" for k, v in settings.items()))
    (OUTPUT / "previous").write_text(latest()["key"])


def inventory():
    page = 1
    result = []
    while True:
        data = api("components/tree", component=PROJECT, qualifiers="FIL,UTS", ps=500, p=page)
        result.extend((c["path"], c["qualifier"]) for c in data["components"]
                      if c.get("language") == "java")
        if page * 500 >= data["paging"]["total"]:
            return sorted(result)
        page += 1


def verify():
    revision = os.environ["GITHUB_SHA"]
    previous = (OUTPUT / "previous").read_text()
    files = subprocess.check_output(["git", "ls-tree", "-r", "--name-only", "-z", revision],
                                    text=True).split("\0")
    expected = sorted((p, "UTS" if "/test/" in p else "FIL") for p in files if p.endswith(".java"))
    for _ in range(60):
        analysis = latest()
        if analysis["key"] != previous and analysis.get("revision") == revision:
            actual = inventory()
            if latest()["key"] != analysis["key"]:
                raise SystemExit("Analysis changed during verification")
            if actual != expected or not expected:
                print("Missing:", sorted(set(expected) - set(actual)))
                print("Unexpected:", sorted(set(actual) - set(expected)))
                raise SystemExit(f"Java inventory mismatch: {len(actual)} reported, {len(expected)} tracked")
            tests = sum(kind == "UTS" for _, kind in actual)
            message = (f"SonarQube analysis {analysis['key']} verified {len(actual)}/{len(expected)} "
                       f"Java files ({len(actual) - tests} source, {tests} test) at {revision}.")
            print(message)
            with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
                print(message, file=summary)
            return
        time.sleep(10)
    raise SystemExit(f"No new SonarQube analysis for {revision} within ten minutes")


if __name__ == "__main__":
    {"configure": configure, "verify": verify}[sys.argv[1]]()
