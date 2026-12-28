#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

SEED_DIR="${SEED_DIR:-${NEXUS_DIR}/.seed-m2}"
SETTINGS_FILE="${NEXUS_DIR}/.seed-settings.xml"
PROJECT_DIR="${PROJECT_DIR:-${ROOT_DIR}}"
SERVE_PORT="${SERVE_PORT:-8099}"
SERVE_PID=""

cleanup() {
  if [[ -n "${SERVE_PID}" ]] && kill -0 "${SERVE_PID}" >/dev/null 2>&1; then
    kill "${SERVE_PID}" >/dev/null 2>&1 || true
    wait "${SERVE_PID}" 2>/dev/null || true
  fi
}
trap cleanup EXIT

if [[ ! -d "${M2_REPO}" ]]; then
  echo "Local repository not found: ${M2_REPO}" >&2
  exit 1
fi

rm -rf "${SEED_DIR}"
mkdir -p "${SEED_DIR}"

python3 "${SCRIPT_DIR}/serve-m2.py" --repo "${M2_REPO}" --port "${SERVE_PORT}" >/tmp/serve-m2.log 2>&1 &
SERVE_PID=$!

for _ in $(seq 1 30); do
  if curl -fsS "http://127.0.0.1:${SERVE_PORT}/org/springframework/boot/spring-boot-starter-parent/4.2.0/spring-boot-starter-parent-4.2.0.pom" >/dev/null 2>&1; then
    break
  fi
  sleep 0.2
done

if ! curl -fsS "http://127.0.0.1:${SERVE_PORT}/org/springframework/boot/spring-boot-starter-parent/maven-metadata.xml" >/dev/null; then
  echo "Local .m2 HTTP mirror did not start. See /tmp/serve-m2.log" >&2
  cat /tmp/serve-m2.log >&2 || true
  exit 1
fi

cat > "${SETTINGS_FILE}" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<settings>
  <localRepository>${SEED_DIR}</localRepository>
  <mirrors>
    <mirror>
      <id>local-m2-http</id>
      <url>http://127.0.0.1:${SERVE_PORT}/</url>
      <mirrorOf>*</mirrorOf>
    </mirror>
  </mirrors>
</settings>
EOF

echo "Seeding project artifacts from ${M2_REPO} into ${SEED_DIR}"
cd "${PROJECT_DIR}"

if command -v mvn >/dev/null 2>&1; then
  MVN=(mvn -B -s "${SETTINGS_FILE}" -Dmaven.repo.local="${SEED_DIR}")
elif [[ -x "${PROJECT_DIR}/mvnw" ]]; then
  MVN=("${PROJECT_DIR}/mvnw" -B -s "${SETTINGS_FILE}" -Dmaven.repo.local="${SEED_DIR}")
else
  echo "Maven is not available on PATH" >&2
  exit 1
fi

# Источник — локальный .m2 через HTTP-зеркало. Maven Central не используется.
"${MVN[@]}" -DskipTests dependency:resolve dependency:resolve-plugins dependency:go-offline
# annotationProcessorPaths (lombok, spring-boot-configuration-processor) go-offline не всегда забирает.
# compile может упасть на исходниках проекта — к этому моменту процессоры уже должны быть в seed.
set +e
"${MVN[@]}" -DskipTests compile
compile_rc=$?
set -e
if [[ ! -d "${SEED_DIR}/org/springframework/boot/spring-boot-configuration-processor" ]]; then
  echo "Seed is missing spring-boot-configuration-processor" >&2
  exit 1
fi
if [[ "${compile_rc}" -ne 0 ]]; then
  echo "Seed compile finished with code ${compile_rc}; artifacts were still collected."
fi

echo "Seed repository is ready: ${SEED_DIR}"
find "${SEED_DIR}" -type f \( -name '*.jar' -o -name '*.pom' \) | wc -l | awk '{print "seed jar/pom files:", $1}'
