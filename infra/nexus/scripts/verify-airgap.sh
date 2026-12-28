#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/common.sh"

VERIFY_M2="${NEXUS_DIR}/.verify-m2"
SETTINGS_FILE="${NEXUS_DIR}/.verify-settings.xml"
SAMPLE_POM="org/springframework/boot/spring-boot-starter-parent/4.2.0/spring-boot-starter-parent-4.2.0.pom"
SAMPLE_JAR_PATH=""

wait_for_nexus 120

echo "=== 1. Direct download from Nexus ==="
pom_code="$(curl -sS -o /tmp/nexus-sample.pom -w '%{http_code}' \
  "${NEXUS_URL}/repository/maven-public/${SAMPLE_POM}")"
echo "GET ${SAMPLE_POM} -> HTTP ${pom_code}"
if [[ "${pom_code}" != "200" ]]; then
  echo "Sample POM is not available in Nexus" >&2
  exit 1
fi
head -n 5 /tmp/nexus-sample.pom

SAMPLE_JAR="org/springframework/boot/spring-boot/4.2.0/spring-boot-4.2.0.jar"
jar_code="$(curl -sS -o /tmp/nexus-sample.jar -w '%{http_code}' \
  "${NEXUS_URL}/repository/maven-public/${SAMPLE_JAR}")"
echo "GET ${SAMPLE_JAR} -> HTTP ${jar_code}"
if [[ "${jar_code}" != "200" ]]; then
  echo "Sample JAR is not available in Nexus" >&2
  exit 1
fi
sha1_code="$(curl -sS -o /tmp/nexus-sample.jar.sha1 -w '%{http_code}' \
  "${NEXUS_URL}/repository/maven-public/${SAMPLE_JAR}.sha1")"
echo "GET ${SAMPLE_JAR}.sha1 -> HTTP ${sha1_code}"
if [[ "${sha1_code}" != "200" ]]; then
  echo "Sample JAR checksum is not available in Nexus" >&2
  exit 1
fi

echo "=== 2. Isolated Docker network: Maven Central must be unreachable ==="
docker run --rm --network nexus-airgap curlimages/curl:8.11.1 \
  -fsS --max-time 8 https://repo.maven.apache.org/maven2/ >/dev/null 2>&1 && {
    echo "Airgap network still has internet access" >&2
    exit 1
  } || echo "Maven Central is unreachable from nexus-airgap (expected)."

echo "=== 3. Isolated Docker network: Nexus must be reachable ==="
docker run --rm --network nexus-airgap curlimages/curl:8.11.1 \
  -fsS --max-time 15 "http://nexus:8081/repository/maven-public/${SAMPLE_POM}" | head -n 3

echo "=== 4. Maven resolve inside Docker using only Nexus ==="
rm -rf "${VERIFY_M2}"
mkdir -p "${VERIFY_M2}"
cat > "${SETTINGS_FILE}" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<settings>
  <mirrors>
    <mirror>
      <id>nexus</id>
      <url>http://nexus:8081/repository/maven-public/</url>
      <mirrorOf>*</mirrorOf>
    </mirror>
  </mirrors>
</settings>
EOF

docker run --rm \
  --network nexus-airgap \
  -v "${ROOT_DIR}:/workspace" \
  -v "${VERIFY_M2}:/root/.m2/repository" \
  -v "${SETTINGS_FILE}:/root/.m2/settings.xml:ro" \
  -w /workspace \
  maven:3.9.15-eclipse-temurin-25 \
  mvn -B -s /root/.m2/settings.xml -DskipTests dependency:resolve dependency:resolve-plugins

echo "=== 4b. Compile against Nexus: missing artifacts must not be the failure reason ==="
set +e
docker run --rm \
  --network nexus-airgap \
  -v "${ROOT_DIR}:/workspace" \
  -v "${VERIFY_M2}:/root/.m2/repository" \
  -v "${SETTINGS_FILE}:/tmp/settings.xml:ro" \
  -w /workspace \
  maven:3.9.15-eclipse-temurin-25 \
  mvn -B -s /tmp/settings.xml -DskipTests compile > /tmp/nexus-compile.log 2>&1
compile_rc=$?
set -e
if grep -q "Could not find artifact" /tmp/nexus-compile.log; then
  echo "Compile failed because Nexus is missing artifacts:" >&2
  grep "Could not find artifact" /tmp/nexus-compile.log >&2
  exit 1
fi
if [[ "${compile_rc}" -eq 0 ]]; then
  echo "Compile succeeded using only Nexus."
else
  echo "Compile reached javac using Nexus artifacts (project sources may still fail)."
  grep -E "COMPILATION ERROR|cannot find symbol|package .* does not exist" /tmp/nexus-compile.log | head -10 || true
fi

echo "=== 5. Confirm artifacts landed in the empty local repo from Nexus ==="
resolved_count="$(find "${VERIFY_M2}" -type f -name '*.jar' | wc -l | tr -d ' ')"
echo "Downloaded jars into isolated .m2: ${resolved_count}"
if [[ "${resolved_count}" -lt 10 ]]; then
  echo "Too few jars downloaded from Nexus" >&2
  exit 1
fi

# Контрольный артефакт проекта
if [[ ! -f "${VERIFY_M2}/org/springframework/boot/spring-boot-starter-webmvc/"*"/spring-boot-starter-webmvc-"*".jar" ]] \
  && ! find "${VERIFY_M2}/org/springframework/boot/spring-boot-starter-webmvc" -name '*.jar' | grep -q .; then
  echo "spring-boot-starter-webmvc was not pulled from Nexus" >&2
  exit 1
fi

echo "Airgap verification succeeded."
