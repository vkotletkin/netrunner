#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

"${SCRIPT_DIR}/up.sh"
"${SCRIPT_DIR}/seed-project-m2.sh"
"${SCRIPT_DIR}/upload-m2.sh" --repo "${NEXUS_DIR}/.seed-m2"
AIRGAP=1 "${SCRIPT_DIR}/configure-nexus.sh"
"${SCRIPT_DIR}/verify-airgap.sh"
