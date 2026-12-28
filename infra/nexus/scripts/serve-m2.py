#!/usr/bin/env python3
"""Serve a local Maven .m2 repository over HTTP and synthesize maven-metadata.xml.

A local .m2 stores metadata as maven-metadata-central.xml, while a remote
repository is expected to publish maven-metadata.xml. Version ranges fail
without that file, so this server generates it from the version directories.
"""

from __future__ import annotations

import argparse
import hashlib
import os
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from xml.sax.saxutils import escape


def is_version_dir(path: Path) -> bool:
    if not path.is_dir():
        return False
    name = path.name
    if name.startswith("."):
        return False
    return any(child.is_file() and not child.name.startswith("maven-metadata") for child in path.iterdir())


def build_metadata(artifact_dir: Path) -> bytes | None:
    versions = sorted(child.name for child in artifact_dir.iterdir() if is_version_dir(child))
    if not versions:
        return None
    group_artifact = artifact_dir.as_posix()
    artifact_id = artifact_dir.name
    group_id = artifact_dir.parent.as_posix().replace("/", ".")
    latest = versions[-1]
    body = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        "<metadata>",
        f"  <groupId>{escape(group_id)}</groupId>",
        f"  <artifactId>{escape(artifact_id)}</artifactId>",
        "  <versioning>",
        f"    <latest>{escape(latest)}</latest>",
        f"    <release>{escape(latest)}</release>",
        "    <versions>",
    ]
    for version in versions:
        body.append(f"      <version>{escape(version)}</version>")
    body.extend(
        [
            "    </versions>",
            "  </versioning>",
            "</metadata>",
            "",
        ]
    )
    # group_artifact is unused except as a sanity hint during debugging
    _ = group_artifact
    return "\n".join(body).encode("utf-8")


class M2Handler(SimpleHTTPRequestHandler):
    repo_root: Path

    def translate_path(self, path: str) -> str:
        translated = super().translate_path(path)
        return translated

    def do_GET(self) -> None:  # noqa: N802
        relative = self.path.split("?", 1)[0].lstrip("/")
        target = (self.repo_root / relative).resolve()
        try:
            target.relative_to(self.repo_root)
        except ValueError:
            self.send_error(403, "Forbidden")
            return

        if target.is_file():
            return super().do_GET()

        if relative.endswith("/maven-metadata.xml") or relative == "maven-metadata.xml":
            artifact_dir = target.parent
            payload = build_metadata(artifact_dir) if artifact_dir.is_dir() else None
            if payload is None:
                self.send_error(404, "Metadata not found")
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/xml")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)
            return

        if relative.endswith("/maven-metadata.xml.sha1"):
            artifact_dir = target.parent
            payload = build_metadata(artifact_dir) if artifact_dir.is_dir() else None
            if payload is None:
                self.send_error(404, "Metadata checksum not found")
                return
            digest = hashlib.sha1(payload).hexdigest().encode("ascii")
            self.send_response(200)
            self.send_header("Content-Type", "text/plain")
            self.send_header("Content-Length", str(len(digest)))
            self.end_headers()
            self.wfile.write(digest)
            return

        self.send_error(404, "Not found")

    def log_message(self, format: str, *args) -> None:  # noqa: A003
        if os.environ.get("SERVE_M2_VERBOSE") == "1":
            super().log_message(format, *args)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", required=True)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8099)
    args = parser.parse_args()

    repo_root = Path(args.repo).expanduser().resolve()
    if not repo_root.is_dir():
        raise SystemExit(f"Repository not found: {repo_root}")

    handler = type(
        "BoundM2Handler",
        (M2Handler,),
        {"repo_root": repo_root, "directory": str(repo_root)},
    )
    # SimpleHTTPRequestHandler uses cwd unless directory= is passed in 3.7+.
    def factory(*handler_args, **handler_kwargs):
        return handler(*handler_args, directory=str(repo_root), **handler_kwargs)

    server = ThreadingHTTPServer((args.host, args.port), factory)
    print(f"Serving {repo_root} on http://{args.host}:{args.port}", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
