# Nexus 3.68 для airgap Maven

Локальный Sonatype Nexus **3.68.1** (без PostgreSQL) и заливка артефактов из `~/.m2/repository`.
После проверки Nexus переводится в airgap-режим: proxy `maven-central` выключается, группа `maven-public` смотрит только в hosted-репозитории.

Полный `.m2` заливать не обязательно. Для проверки достаточно артефактов текущего проекта.

## Что внутри

| Путь | Назначение |
| --- | --- |
| `docker-compose.yml` | Nexus 3.68.1, порт `8081` |
| `scripts/up.sh` | Поднять Nexus и выставить пароль/anonymous |
| `scripts/seed-project-m2.sh` | Собрать мини-репозиторий из локального `.m2` |
| `scripts/upload-m2.sh` | Залить `.m2` (весь или `--prefix` / seed) в Nexus |
| `scripts/verify-airgap.sh` | Скачать артефакт и прогнать Maven в изолированной Docker-сети |
| `scripts/bootstrap.sh` | Все шаги подряд |
| `maven/settings.xml` | Maven mirror на `maven-public` |
| `docker/Dockerfile.*` | Варианты сборки Spring Boot 4.x |

Образ `sonatype/nexus3:3.68.1` — `linux/amd64`. На Apple Silicon Docker Desktop запускает его через эмуляцию.

## Быстрый старт

```bash
cd infra/nexus
cp .env.example .env
./scripts/bootstrap.sh
```

UI: http://localhost:8081  
логин: `admin` / `admin123` (см. `.env`)

Maven:

```bash
export NEXUS_URL=http://localhost:8081
export NEXUS_ADMIN_USER=admin
export NEXUS_ADMIN_PASSWORD=admin123
mvn -s infra/nexus/maven/settings.xml -DskipTests dependency:resolve
```

## Заливка

Только зависимости текущего проекта (рекомендуется для проверки):

```bash
./scripts/seed-project-m2.sh
./scripts/upload-m2.sh --repo ./.seed-m2
```

Часть локального `.m2`:

```bash
./scripts/upload-m2.sh --prefix org/springframework/boot --limit 200
```

Весь локальный репозиторий (долго, десятки тысяч файлов):

```bash
./scripts/upload-m2.sh --repo "$HOME/.m2/repository"
```

`seed-project-m2.sh` зеркалирует локальный `.m2` через `file://` и складывает в `.seed-m2` только артефакты текущего проекта.

Скрипт заливает jar/pom и checksums (`.sha1`/`.md5`). При raw PUT Nexus 3.68 сам checksums и `maven-metadata.xml` не создаёт, поэтому после заливки metadata публикуется отдельно.
Пропускаются локальные `maven-metadata*.xml`, `_remote.repositories` и `*.lastUpdated`.
Release-артефакты идут в `maven-releases`, SNAPSHOT — в `maven-snapshots`.

## Airgap

После заливки:

```bash
AIRGAP=1 ./scripts/configure-nexus.sh
./scripts/verify-airgap.sh
```

Проверка идёт в Docker-сети `nexus-airgap` (`internal: true`): Maven Central недоступен, артефакты качаются только из `http://nexus:8081`.

На этой машине проверка залила зависимости текущего проекта (не весь `~/.m2`): Maven в изолированном контейнере скачал их из Nexus. `mvn compile` доходит до javac; текущий исходник `RabbitManagementConfig` не собирается, потому что в `pom.xml` нет compile-зависимости на RabbitMQ autoconfigure. Это ошибка проекта, хранилище артефакты отдаёт.

В CI той же среды:

```xml
<mirror>
  <id>nexus</id>
  <url>http://nexus:8081/repository/maven-public/</url>
  <mirrorOf>*</mirrorOf>
</mirror>
```

Базовые Docker-образы (`maven`, `eclipse-temurin`, сам Nexus) в airgap нужно заранее положить в локальный registry.

## Dockerfile для Spring Boot 4.x

Контекст сборки — корень репозитория.

1. `docker/Dockerfile.ci-maven` — CI-образ Maven + JDK 25, `settings.xml` уже внутри.
2. `docker/Dockerfile.multistage` — сборка jar в Maven и запуск на JRE 25.
3. `docker/Dockerfile.layered` — слои Spring Boot 4 через `jarmode=tools`.
4. `docker/Dockerfile.cached` — `dependency:go-offline` + BuildKit cache `.m2`.
5. `docker/Dockerfile.runtime` — только упаковка уже собранного `target/*.jar`.

Пример:

```bash
docker build -f infra/nexus/docker/Dockerfile.multistage \
  --build-arg NEXUS_URL=http://nexus:8081 \
  --network nexus-airgap \
  -t netrunner:local .
```

`Dockerfile.runtime` не ходит в Maven: его можно собирать даже без сети, если jar уже есть.

## Остановка

```bash
docker compose -f infra/nexus/docker-compose.yml down
```

Данные Nexus хранятся в volume `nexus-data`.
