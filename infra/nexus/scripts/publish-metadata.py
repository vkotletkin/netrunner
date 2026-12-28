#!/usr/bin/env python3
"""Publish maven-metadata.xml for artifacts uploaded by raw HTTP PUT.

Nexus 3.68 stores raw PUT files, but it does not rebuild Maven metadata.
Version ranges then fail with 'No versions available'.
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import os
import sys
import urllib.error
import urllib.request
from collections import defaultdict
from pathlib import Path
from xml.sax.saxutils import escape


SKIP_SUFFIXES = (
    ".sha1",
    ".md5",
    ".sha256",
    ".sha512",
    ".asc",
    ".lastUpdated",
)


def is_artifact_file(path: Path) -> bool:
    name = path.name
    if name.startswith("maven-metadata") or name in {"_remote.repositories", "resolver-status.properties"}:
        return False
    return not name.endswith(SKIP_SUFFIXES)


def collect_versions(repo: Path, prefix: str = "") -> dict[tuple[str, str, str], set[str]]:
    grouped: dict[tuple[str, str, str], set[str]] = defaultdict(set)
    search_root = repo / prefix if prefix else repo
    for file_path in search_root.rglob("*"):
        if not file_path.is_file() or not is_artifact_file(file_path):
            continue
        version_dir = file_path.parent
        artifact_dir = version_dir.parent
        group_dir = artifact_dir.parent
        if repo not in group_dir.parents and group_dir != repo:
            continue
        artifact = artifact_dir.name
        version = version_dir.name
        if not file_path.name.startswith(f"{artifact}-"):
            continue
        group_path = group_dir.relative_to(repo).as_posix()
        hosted = "maven-snapshots" if "SNAPSHOT" in version else "maven-releases"
        grouped[(hosted, group_path, artifact)].add(version)
    return grouped


def metadata_xml(group_path: str, artifact: str, versions: list[str]) -> bytes:
    latest = versions[-1]
    group_id = group_path.replace("/", ".")
    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        "<metadata>",
        f"  <groupId>{escape(group_id)}</groupId>",
        f"  <artifactId>{escape(artifact)}</artifactId>",
        "  <versioning>",
        f"    <latest>{escape(latest)}</latest>",
        f"    <release>{escape(latest)}</release>",
        "    <versions>",
    ]
    for version in versions:
        lines.append(f"      <version>{escape(version)}</version>")
    lines.extend(["    </versions>", "  </versioning>", "</metadata>", ""])
    return "\n".join(lines).encode("utf-8")


def put(url: str, payload: bytes, user: str, password: str) -> None:
    request = urllib.request.Request(url, data=payload, method="PUT")
    token = base64.b64encode(f"{user}:{password}".encode("utf-8")).decode("ascii")
    request.add_header("Authorization", f"Basic {token}")
    request.add_header("Content-Type", "application/xml")
    try:
        with urllib.request.urlopen(request) as response:
            if response.status not in {200, 201, 204}:
                raise RuntimeError(f"Unexpected status {response.status} for {url}")
    except urllib.error.HTTPError as exc:
        raise RuntimeError(f"PUT {url} failed: HTTP {exc.code}") from exc


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", required=True)
    parser.add_argument("--prefix", default="")
    parser.add_argument("--nexus-url", default=os.environ.get("NEXUS_URL", "http://localhost:8081"))
    parser.add_argument("--user", default=os.environ.get("NEXUS_ADMIN_USER", "admin"))
    parser.add_argument("--password", default=os.environ.get("NEXUS_ADMIN_PASSWORD", "admin123"))
    args = parser.parse_args()

    repo = Path(args.repo).expanduser().resolve()
    grouped = collect_versions(repo, args.prefix)
    published = 0
    for (hosted, group_path, artifact), versions in sorted(grouped.items()):
        ordered = sorted(versions)
        payload = metadata_xml(group_path, artifact, ordered)
        base = f"{args.nexus_url.rstrip('/')}/repository/{hosted}/{group_path}/{artifact}/maven-metadata.xml"
        put(base, payload, args.user, args.password)
        sha1 = hashlib.sha1(payload).hexdigest().encode("ascii")
        put(base + ".sha1", sha1, args.user, args.password)
        published += 1
        if published % 50 == 0:
            print(f"Published metadata for {published} artifacts...", flush=True)
    print(f"Published maven-metadata.xml for {published} artifacts.")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:  # noqa: BLE001
        print(str(exc), file=sys.stderr)
        sys.exit(1)
