#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
NEXUS_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ROOT_DIR="$(cd "${NEXUS_DIR}/../.." && pwd)"

if [[ -f "${NEXUS_DIR}/.env" ]]; then
  # shellcheck disable=SC1091
  set -a
  source "${NEXUS_DIR}/.env"
  set +a
fi

NEXUS_PORT="${NEXUS_PORT:-8081}"
NEXUS_URL="${NEXUS_URL:-http://localhost:${NEXUS_PORT}}"
NEXUS_ADMIN_USER="${NEXUS_ADMIN_USER:-admin}"
NEXUS_ADMIN_PASSWORD="${NEXUS_ADMIN_PASSWORD:-admin123}"
M2_REPO="${M2_REPO:-${HOME}/.m2/repository}"
NEXUS_CONTAINER="${NEXUS_CONTAINER:-nexus}"

nexus_auth() {
  printf '%s:%s' "${NEXUS_ADMIN_USER}" "${NEXUS_ADMIN_PASSWORD}"
}

wait_for_nexus() {
  local timeout="${1:-600}"
  local started
  started="$(date +%s)"
  echo "Waiting for Nexus at ${NEXUS_URL} (timeout ${timeout}s)..."
  while true; do
    if curl -fsS "${NEXUS_URL}/service/rest/v1/status" >/dev/null 2>&1; then
      echo "Nexus is up."
      return 0
    fi
    if (( "$(date +%s)" - started >= timeout )); then
      echo "Nexus did not become ready in ${timeout}s" >&2
      docker logs --tail 80 "${NEXUS_CONTAINER}" >&2 || true
      return 1
    fi
    sleep 5
  done
}

initial_admin_password() {
  docker exec "${NEXUS_CONTAINER}" cat /nexus-data/admin.password 2>/dev/null || true
}
