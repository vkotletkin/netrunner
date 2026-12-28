#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

if [[ ! -f "${NEXUS_DIR}/.env" ]]; then
  cp "${NEXUS_DIR}/.env.example" "${NEXUS_DIR}/.env"
  # Expand HOME in the copied file for local use.
  sed -i.bak "s|\${HOME}|${HOME}|g" "${NEXUS_DIR}/.env" && rm -f "${NEXUS_DIR}/.env.bak"
fi

cd "${NEXUS_DIR}"
docker compose up -d
wait_for_nexus 600
"${SCRIPT_DIR}/configure-nexus.sh"
