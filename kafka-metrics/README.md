# Kafka 4.3 metrics

Мониторинг Apache Kafka **4.3.x** (KRaft): JMX → Prometheus JMX Exporter **1.7.0** → Prometheus **3.17.0** → Grafana **13.4.1**.

Рядом уже есть `node_exporter` на хостах и `kafka_exporter` для consumer lag. Этот каталог закрывает JMX брокера; lag и disk util в анализе брать из тех exporter’ов.

Какие метрики реально нужны — в [METRICS.md](METRICS.md).  
Полный каталог Prometheus-имён для анализа через MCP — в [PROMETHEUS-METRICS.md](PROMETHEUS-METRICS.md).

## Почему Java agent, а не remote JMX

Kafka 4.3 по умолчанию включает `JmxReporter` и **выключает** remote JMX. Java agent читает MBeans внутри JVM и отдаёт `/metrics` на `:7071`. Не нужно открывать `JMX_PORT` и RMI.

Скачать jar только с GitHub Releases. Maven Central для jmx_exporter остановился на 1.0.1.

```bash
./scripts/download-jmx-exporter.sh /opt/jmx-exporter
install -m 0644 jmx-exporter/kafka-4.3.yml /opt/jmx-exporter/kafka-4.3.yml
```

Дальше на каждом broker/controller:

```bash
set -a
source kafka/jmx.env
set +a
# поправьте KAFKA_JMX_EXPORTER_HOME при необходимости
bin/kafka-server-start.sh config/server.properties
```

Проверка:

```bash
curl -s localhost:7071/metrics | grep kafka_controller_kafkacontroller_activecontrollercount
```

На controller-only узле broker-метрики (`ReplicaManager`, `BrokerTopicMetrics`) отсутствуют — это нормально. KRaft/JVM series должны быть.

`KAFKA_OPTS` с Java agent наследуют и CLI-утилиты. Если `kafka-topics.sh` падает с `BindException: Address in use` на 7071, запускайте их с пустым `KAFKA_OPTS`.

## Конфиги

| Файл | Назначение |
| --- | --- |
| `jmx-exporter/kafka-4.3.yml` | основной scrape: health, traffic, latency, KRaft, groups, JVM |
| `jmx-exporter/kafka-4.3-partitions.yml` | опционально: per-partition size и `RetentionSizeInPercent` (KIP-1257) |
| `kafka/jmx.env` | `KAFKA_OPTS` для Java agent |
| `kafka/server-metrics.properties` | заметки по `metric.reporters` / `metrics.jmx.include` |
| `prometheus/alerts.yml` | базовые алерты |
| `grafana/dashboards/kafka-4.3.json` | дашборд Grafana 13 |
| `METRICS.md` | короткий список полезных метрик |
| `PROMETHEUS-METRICS.md` | полный каталог series, смысл, PromQL и сценарии для ИИ |

Per-partition scrape вешайте на отдельный порт/job. На больших кластерах он легко даёт десятки тысяч series.

## Grafana без `${DS_PROMETHEUS}`

Дашборд **не** содержит `__inputs` и `${DS_PROMETHEUS}`. Такие плейсхолдеры появляются только при экспорте «share externally» и **не** резолвятся file provisioning даже в Grafana 13.2+.

Вместо этого:

- переменная типа datasource: `datasource`
- панели ссылаются на `{"type":"prometheus","uid":"${datasource}"}`
- classic JSON, `schemaVersion: 42` — file provider Grafana 13.4 его загружает

Импорт вручную: Dashboards → Import → выбрать Prometheus в dropdown **Datasource**.

## Локальный стек Prometheus + Grafana

Kafka в compose нет: scrape идёт на Java agent хоста.

1. Поправьте targets в `prometheus/prometheus.yml`.
2. Запустите:

```bash
docker compose up -d
```

- Prometheus: http://localhost:9090
- Grafana: http://localhost:3000 (`admin` / `admin`)
- Datasource Prometheus создаётся с uid `prometheus`
- Дашборд: folder **Kafka** → **Kafka 4.3 KRaft**

## Prometheus scrape

```yaml
scrape_configs:
  - job_name: kafka
    static_configs:
      - targets: ["broker-1:7071", "broker-2:7071", "controller-1:7071"]
```

`evaluation_interval` и scrape лучше держать 15s: `$__rate_interval` в Grafana зависит от scrape interval datasource.

## Пересобрать дашборд

```bash
python3 scripts/generate-dashboard.py
```
