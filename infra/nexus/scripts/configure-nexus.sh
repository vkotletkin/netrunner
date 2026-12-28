#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

AIRGAP="${AIRGAP:-0}"

wait_for_nexus 600

CURRENT_PASSWORD="${NEXUS_ADMIN_PASSWORD}"
if ! curl -fsS -u "$(nexus_auth)" "${NEXUS_URL}/service/rest/v1/security/users?userId=admin" >/dev/null 2>&1; then
  INIT_PASSWORD="$(initial_admin_password)"
  if [[ -z "${INIT_PASSWORD}" ]]; then
    echo "Cannot read initial admin password and configured password does not work." >&2
    exit 1
  fi
  echo "Changing initial admin password..."
  curl -fsS -u "admin:${INIT_PASSWORD}" \
    -H "Content-Type: text/plain" \
    -X PUT \
    --data "${NEXUS_ADMIN_PASSWORD}" \
    "${NEXUS_URL}/service/rest/v1/security/users/admin/change-password"
  CURRENT_PASSWORD="${NEXUS_ADMIN_PASSWORD}"
fi

echo "Enabling anonymous read access..."
curl -fsS -u "admin:${CURRENT_PASSWORD}" \
  -H "Content-Type: application/json" \
  -X PUT \
  --data '{"enabled":true,"userId":"anonymous","realmName":"NexusAuthorizingRealm"}' \
  "${NEXUS_URL}/service/rest/v1/security/anonymous" >/dev/null

if [[ "${AIRGAP}" == "1" ]]; then
  echo "Switching Nexus to airgap mode: maven-central offline, group without proxy..."

  proxy_json="$(curl -fsS -u "admin:${CURRENT_PASSWORD}" \
    "${NEXUS_URL}/service/rest/v1/repositories/maven/proxy/maven-central")"
  echo "${proxy_json}" | jq '.online = false' | curl -fsS -u "admin:${CURRENT_PASSWORD}" \
    -H "Content-Type: application/json" \
    -X PUT \
    --data @- \
    "${NEXUS_URL}/service/rest/v1/repositories/maven/proxy/maven-central" >/dev/null

  group_json="$(curl -fsS -u "admin:${CURRENT_PASSWORD}" \
    "${NEXUS_URL}/service/rest/v1/repositories/maven/group/maven-public")"
  echo "${group_json}" | jq '.group.memberNames = ["maven-releases", "maven-snapshots"]' | \
    curl -fsS -u "admin:${CURRENT_PASSWORD}" \
      -H "Content-Type: application/json" \
      -X PUT \
      --data @- \
      "${NEXUS_URL}/service/rest/v1/repositories/maven/group/maven-public" >/dev/null
fi

echo "Nexus configured."
echo "UI: ${NEXUS_URL}"
echo "Maven public: ${NEXUS_URL}/repository/maven-public/"
echo "Admin: ${NEXUS_ADMIN_USER} / (password from .env)"
