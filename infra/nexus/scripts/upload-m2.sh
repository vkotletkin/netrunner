#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

usage() {
  cat <<'EOF'
Upload Maven artifacts from a local .m2 repository into Nexus 3 hosted repos.

Usage:
  upload-m2.sh [--repo PATH] [--prefix REL] [--limit N] [--dry-run] [--skip-existing]

Options:
  --repo PATH       Local Maven repository (default: ~/.m2/repository)
  --prefix REL      Upload only this relative subtree, e.g. org/springframework
  --limit N         Stop after N uploaded files
  --dry-run         Print planned uploads without sending
  --skip-existing   Skip files that already exist in Nexus (default)
  --overwrite       Re-upload even if the file already exists
EOF
}

REPO="${M2_REPO}"
PREFIX=""
LIMIT=0
DRY_RUN=0
SKIP_EXISTING=1
UPLOADED=0
SKIPPED=0
FAILED=0
SEEN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --repo) REPO="$2"; shift 2 ;;
    --prefix) PREFIX="$2"; shift 2 ;;
    --limit) LIMIT="$2"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --skip-existing) SKIP_EXISTING=1; shift ;;
    --overwrite) SKIP_EXISTING=0; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown argument: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ ! -d "${REPO}" ]]; then
  echo "Local repository not found: ${REPO}" >&2
  exit 1
fi

wait_for_nexus 120

should_skip_file() {
  local name="$1"
  case "${name}" in
    *.asc) return 0 ;;
    *.lastUpdated|_remote.repositories|resolver-status.properties) return 0 ;;
    maven-metadata.xml|maven-metadata-*.xml|maven-metadata-*.xml.*) return 0 ;;
    archetype-catalog.xml|archetype-catalog-*.xml) return 0 ;;
    *.tmp) return 0 ;;
  esac
  return 1
}

is_checksum_file() {
  local name="$1"
  case "${name}" in
    *.sha1|*.md5|*.sha256|*.sha512) return 0 ;;
  esac
  return 1
}

repo_for_version() {
  local version="$1"
  if [[ "${version}" == *SNAPSHOT* ]]; then
    printf 'maven-snapshots'
  else
    printf 'maven-releases'
  fi
}

artifact_exists() {
  local url="$1"
  local code
  code="$(curl -sS -o /dev/null -w '%{http_code}' -u "$(nexus_auth)" -I "${url}" || true)"
  [[ "${code}" == "200" ]]
}

upload_file() {
  local file="$1"
  local rel="${file#${REPO}/}"
  local name version_dir version artifact_dir artifact group_path hosted url

  name="$(basename "${file}")"
  if should_skip_file "${name}"; then
    return 0
  fi

  version_dir="$(dirname "${file}")"
  version="$(basename "${version_dir}")"
  artifact_dir="$(dirname "${version_dir}")"
  artifact="$(basename "${artifact_dir}")"
  group_path="$(dirname "${artifact_dir}")"
  group_path="${group_path#${REPO}/}"

  # Maven layout: group/artifact/version/file
  if [[ "${group_path}" == "${artifact_dir}" || "${artifact}" == "." || "${version}" == "." ]]; then
    return 0
  fi

  local artifact_name="${name}"
  if is_checksum_file "${name}"; then
    artifact_name="${name%.*}"
  fi
  if [[ ! "${artifact_name}" =~ ^${artifact}- ]]; then
    return 0
  fi

  hosted="$(repo_for_version "${version}")"
  url="${NEXUS_URL}/repository/${hosted}/${rel}"

  SEEN=$((SEEN + 1))
  if [[ "${LIMIT}" -gt 0 && "${UPLOADED}" -ge "${LIMIT}" ]]; then
    return 2
  fi

  if [[ "${DRY_RUN}" -eq 1 ]]; then
    echo "DRY  ${hosted}  ${rel}"
    UPLOADED=$((UPLOADED + 1))
    return 0
  fi

  if [[ "${SKIP_EXISTING}" -eq 1 ]] && artifact_exists "${url}"; then
    SKIPPED=$((SKIPPED + 1))
    return 0
  fi

  if curl -fsS -u "$(nexus_auth)" --upload-file "${file}" "${url}" >/dev/null; then
    UPLOADED=$((UPLOADED + 1))
    if (( UPLOADED % 25 == 0 )); then
      echo "Uploaded ${UPLOADED} files..."
    fi
  else
    FAILED=$((FAILED + 1))
    echo "FAILED ${rel}" >&2
  fi
}

SEARCH_ROOT="${REPO}"
if [[ -n "${PREFIX}" ]]; then
  SEARCH_ROOT="${REPO}/${PREFIX}"
fi

if [[ ! -d "${SEARCH_ROOT}" ]]; then
  echo "Prefix path not found: ${SEARCH_ROOT}" >&2
  exit 1
fi

echo "Uploading from ${SEARCH_ROOT} to ${NEXUS_URL}"

while IFS= read -r -d '' file; do
  set +e
  upload_file "${file}"
  rc=$?
  set -e
  if [[ "${rc}" -eq 2 ]]; then
    break
  fi
done < <(find "${SEARCH_ROOT}" -type f -print0)

echo "Done. uploaded=${UPLOADED} skipped=${SKIPPED} failed=${FAILED} considered=${SEEN}"
if [[ "${FAILED}" -gt 0 ]]; then
  exit 1
fi

if [[ "${DRY_RUN}" -eq 0 ]]; then
  echo "Publishing maven-metadata.xml for uploaded artifacts..."
  meta_args=(--repo "${REPO}" --nexus-url "${NEXUS_URL}" --user "${NEXUS_ADMIN_USER}" --password "${NEXUS_ADMIN_PASSWORD}")
  if [[ -n "${PREFIX}" ]]; then
    meta_args+=(--prefix "${PREFIX}")
  fi
  python3 "${SCRIPT_DIR}/publish-metadata.py" "${meta_args[@]}"
fi
