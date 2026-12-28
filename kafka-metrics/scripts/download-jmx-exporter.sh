#!/usr/bin/env bash
set -euo pipefail

VERSION="${JMX_EXPORTER_VERSION:-1.7.0}"
DEST_DIR="${1:-/opt/jmx-exporter}"
JAR="jmx_prometheus_javaagent-${VERSION}.jar"
URL="https://github.com/prometheus/jmx_exporter/releases/download/${VERSION}/${JAR}"

mkdir -p "${DEST_DIR}"
curl -fsSL -o "${DEST_DIR}/${JAR}" "${URL}"

# Maven Central metadata stops at 1.0.1; a tiny file usually means an HTML error page.
size="$(wc -c < "${DEST_DIR}/${JAR}" | tr -d ' ')"
if [[ "${size}" -lt 1000000 ]]; then
  echo "Download looks too small (${size} bytes). Fetch the jar from GitHub Releases, not Maven Central." >&2
  exit 1
fi

echo "Installed ${DEST_DIR}/${JAR} (${size} bytes)"
