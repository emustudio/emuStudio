#!/usr/bin/env python3

import argparse
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request
from pathlib import Path
from urllib.parse import urlparse


FLATPAK_DIR = Path(__file__).resolve().parent
REPO_ROOT = FLATPAK_DIR.parents[1]
MANIFEST = FLATPAK_DIR / "net.emustudio.emuStudio.json"
MAVEN_SOURCES = FLATPAK_DIR / "maven-sources.json"
DEVELOPMENT_SOURCE = FLATPAK_DIR / ".development-source"
DEVELOPMENT_MARKER = FLATPAK_DIR / ".development-source.marker"
RUNTIME_VERSION = "26.08"
GRADLE_VERSION = "8.14.4"
GRADLE_ARCHIVE = f"gradle-{GRADLE_VERSION}-bin.zip"
GRADLE_SHA256 = "f1771298a70f6db5a29daf62378c4e18a17fc33c9ba6b14362e0cdf40610380d"
SIBLING_COMMITS = {
    "emuLib": "ccc362b4b63be85ebefe92b6f437c94492a77c6d",
    "edigen": "ba5881c89335dfbc933f6a9b6164b819e756f2dd",
    "edigen-gradle-plugin": "12a7d936aa4c2e10b475c8866ff2f172f0737967",
}
REPOSITORIES = (
    "plugins.gradle.org",
    "repo.maven.apache.org",
    "www.jetbrains.com",
    "cache-redirector.jetbrains.com",
)
DOWNLOAD_RE = re.compile(r"Downloading (https?://\S+) to \S+")
LOCAL_RESOURCE_RE = re.compile(
    r"Found locally available resource with matching checksum:\s*\[(https?://[^,\]]+),"
)


def sibling_root():
    override = os.environ.get("EMUSTUDIO_SIBLING_ROOT")
    if override:
        candidate = Path(override).resolve()
        if all((candidate / name).is_dir() for name in SIBLING_COMMITS):
            return candidate
        raise RuntimeError(f"EMUSTUDIO_SIBLING_ROOT lacks required checkouts: {candidate}")

    for ancestor in (REPO_ROOT, *REPO_ROOT.parents):
        candidate = ancestor.parent
        if all((candidate / name).is_dir() for name in SIBLING_COMMITS):
            return candidate
    raise RuntimeError("Refresh needs local emuLib, edigen and edigen-gradle-plugin checkouts")


def source_entries(log_text):
    urls = sorted(set(DOWNLOAD_RE.findall(log_text) + LOCAL_RESOURCE_RE.findall(log_text)))
    entries = []
    snapshots = {}
    for url in urls:
        parsed = urlparse(url)
        if parsed.hostname not in REPOSITORIES or "/distributions/gradle-" in parsed.path:
            continue
        request = urllib.request.Request(url, headers={"User-Agent": "emuStudio-flatpak-source-generator"})
        with urllib.request.urlopen(request, timeout=60) as response:
            data = response.read()
        relative = Path(parsed.hostname) / parsed.path.lstrip("/")
        if parsed.query:
            relative = relative.with_name(relative.name + "-" + hashlib.sha256(parsed.query.encode()).hexdigest()[:12])
        if relative.name == "maven-metadata.xml":
            snapshot = Path("maven-metadata") / relative
            snapshots[snapshot] = data if data.endswith(b"\n") else data + b"\n"
            location = {"path": snapshot.as_posix()}
        else:
            location = {"url": url, "sha256": hashlib.sha256(data).hexdigest()}
        entries.append({
            "type": "file",
            **location,
            "dest": (Path("repositories") / relative.parent).as_posix(),
            "dest-filename": relative.name,
        })
    if not entries:
        raise RuntimeError("No Maven or plugin repository downloads were found in Gradle output")
    return entries, snapshots


def refresh_dependencies():
    siblings = sibling_root()
    with tempfile.TemporaryDirectory(prefix="emustudio-flatpak-gradle-") as temporary:
        build_root = Path(temporary)
        for name, commit in SIBLING_COMMITS.items():
            archive = subprocess.run(
                ["git", "archive", commit], cwd=siblings / name, check=True, stdout=subprocess.PIPE,
            )
            with tarfile.open(fileobj=io.BytesIO(archive.stdout)) as source:
                source.extractall(build_root / name, filter="data")

        log_path = build_root / "resolution.log"
        env = os.environ.copy()
        env["GRADLE_USER_HOME"] = str(build_root / "gradle-home")
        command = [
            str(REPO_ROOT / "gradlew"), "--no-daemon", "--refresh-dependencies", "--info",
            f"-Dmaven.repo.local={build_root / 'maven-local'}",
            f"-PemuLibPath={build_root / 'emuLib'}",
            f"-PedigenPath={build_root / 'edigen'}",
            f"-PedigenPluginPath={build_root / 'edigen-gradle-plugin'}",
            ":application:installDist",
        ]
        with log_path.open("w", encoding="utf-8") as log:
            completed = subprocess.run(command, cwd=REPO_ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
        log_text = log_path.read_text(encoding="utf-8", errors="replace")
        if completed.returncode:
            sys.stderr.write("Clean Gradle dependency resolution failed. Log excerpt:\n")
            sys.stderr.writelines(line for line in log_text.splitlines(keepends=True)
                                  if re.search(r"FAILURE:|What went wrong|Could not|UnknownHost|BUILD FAILED", line))
            raise RuntimeError("Gradle installDist resolution failed")
        entries, snapshots = source_entries(log_text)
    for snapshot, data in snapshots.items():
        path = MAVEN_SOURCES.parent / snapshot
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
    MAVEN_SOURCES.write_text(json.dumps(entries, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(entries)} pinned Maven/plugin source files to {MAVEN_SOURCES}")


def tracked_files():
    result = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
        cwd=REPO_ROOT, check=True, stdout=subprocess.PIPE,
    )
    for raw_path in result.stdout.split(b"\0"):
        if not raw_path:
            continue
        relative = Path(os.fsdecode(raw_path))
        if relative.parts[:5] == ("application", "src", "main", "files", "tools"):
            continue
        if relative.parts[:2] == ("packaging", "flatpak") and relative.parts[2:3] == (".development-source",):
            continue
        source = REPO_ROOT / relative
        if source.is_file() or source.is_symlink():
            yield relative, source


def prepare_development_source():
    if DEVELOPMENT_SOURCE.exists():
        if not DEVELOPMENT_MARKER.is_file():
            raise RuntimeError(f"Refusing to replace unmarked directory: {DEVELOPMENT_SOURCE}")
        shutil.rmtree(DEVELOPMENT_SOURCE)
    DEVELOPMENT_SOURCE.mkdir(parents=True)
    DEVELOPMENT_MARKER.write_text("generated\n", encoding="utf-8")
    for relative, source in tracked_files():
        destination = DEVELOPMENT_SOURCE / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        if source.is_symlink():
            destination.symlink_to(os.readlink(source))
        else:
            shutil.copy2(source, destination)


def git_source(url, destination, commit):
    return {"type": "git", "url": url, "commit": commit, "dest": destination}


def create_manifest():
    if not MAVEN_SOURCES.is_file():
        raise RuntimeError(f"Missing pinned sources file: {MAVEN_SOURCES}; run --refresh first")

    prepare_development_source()
    sources = [{"type": "dir", "path": ".development-source", "dest": "emuStudio"}]

    for name in ("emuLib", "edigen", "edigen-gradle-plugin"):
        sources.append(git_source(f"https://github.com/emustudio/{name}.git", name, SIBLING_COMMITS[name]))

    manifest = {
        "id": "net.emustudio.emuStudio",
        "runtime": "org.freedesktop.Platform",
        "runtime-version": RUNTIME_VERSION,
        "sdk": "org.freedesktop.Sdk",
        "sdk-extensions": [
            "org.freedesktop.Sdk.Extension.openjdk11",
            "org.freedesktop.Sdk.Extension.openjdk21",
        ],
        "command": "emuStudio",
        "cleanup": ["/share/emustudio-build"],
        "finish-args": [
            "--share=ipc",
            "--socket=x11",
            "--socket=pulseaudio",
            "--filesystem=xdg-documents/emuStudio:create",
            "--env=JAVA_HOME=/app/jre",
            "--env=PATH=/app/jre/bin:/app/bin:/usr/bin",
        ],
        "modules": [
            {
                "name": "gradle-distribution",
                "buildsystem": "simple",
                "build-commands": [
                    "install -d /app/share/emustudio-build",
                    f"unzip -q {GRADLE_ARCHIVE} -d /app/share/emustudio-build",
                ],
                "sources": [{
                    "type": "file",
                    "url": f"https://services.gradle.org/distributions/{GRADLE_ARCHIVE}",
                    "sha256": GRADLE_SHA256,
                    "dest-filename": GRADLE_ARCHIVE,
                }],
            },
            {
                "name": "offline-maven-repository",
                "buildsystem": "simple",
                "build-commands": [
                    "install -d /app/share/emustudio-build",
                    "cp -a repositories /app/share/emustudio-build/",
                ],
                "sources": [MAVEN_SOURCES.name],
            },
            {
                "name": "openjdk21-runtime",
                "buildsystem": "simple",
                "build-commands": ["/usr/lib/sdk/openjdk21/install.sh"],
            },
            {
                "name": "emuStudio",
                "buildsystem": "simple",
                "build-options": {
                    "env": {
                        "JAVA_HOME": "/usr/lib/sdk/openjdk21/jvm/openjdk-21",
                        "PATH": "/usr/lib/sdk/openjdk21/bin:/usr/bin",
                        "GRADLE_USER_HOME": "/tmp/emustudio-gradle-home",
                    },
                },
                "build-commands": [
                    "mkdir -p /tmp/emustudio-gradle-home",
                    f"cd emuStudio && /app/share/emustudio-build/gradle-{GRADLE_VERSION}/bin/gradle"
                    " --no-daemon --offline -I packaging/flatpak/offline-repositories.gradle"
                    " -Porg.gradle.java.installations.paths=/usr/lib/sdk/openjdk11/jvm/openjdk-11"
                    " -PemuLibPath=../emuLib -PedigenPath=../edigen -PedigenPluginPath=../edigen-gradle-plugin"
                    " :application:installDist",
                    "install -d /app/share/emustudio",
                    "cp -a emuStudio/application/build/install/emuStudio/. /app/share/emustudio/",
                    "install -Dm755 emuStudio/packaging/flatpak/emuStudio /app/bin/emuStudio",
                    "install -Dm644 emuStudio/packaging/flatpak/net.emustudio.emuStudio.desktop /app/share/applications/net.emustudio.emuStudio.desktop",
                    "install -Dm644 emuStudio/packaging/flatpak/net.emustudio.emuStudio.metainfo.xml /app/share/metainfo/net.emustudio.emuStudio.metainfo.xml",
                    "install -Dm644 emuStudio/resources/logo/emustudio.svg /app/share/icons/hicolor/scalable/apps/net.emustudio.emuStudio.svg",
                    "install -Dm644 emuStudio/application/src/main/files/LICENSE /app/share/licenses/net.emustudio.emuStudio/COPYING",
                ],
                "sources": sources,
            },
        ],
    }
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {MANIFEST} using the current emuStudio checkout")


def main():
    parser = argparse.ArgumentParser(description="Prepare pinned Flatpak Gradle sources and manifests.")
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--development", action="store_true", help="Use a clean local dir source for CI/development")
    modes.add_argument("--refresh", action="store_true", help="Resolve dependencies in a clean Gradle home and update Maven sources")
    args = parser.parse_args()
    if args.refresh:
        refresh_dependencies()
    else:
        create_manifest()


if __name__ == "__main__":
    try:
        main()
    except (OSError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f"prepare-sources: {error}", file=sys.stderr)
        sys.exit(1)
