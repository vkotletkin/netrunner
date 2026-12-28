# Полезные JMX-метрики Kafka 4.3.0

Полный каталог Prometheus-имён, labels, PromQL и сценарии для ИИ: [PROMETHEUS-METRICS.md](PROMETHEUS-METRICS.md).

Kafka 4.3 работает только в KRaft. ZooKeeper-метрики (`kafka.server:type=SessionExpireListener` и т.п.) больше не нужны.

Источники: [Monitoring | Apache Kafka 4.3](https://kafka.apache.org/43/operations/monitoring/), KIP-1257, KIP-1190.

Имена Prometheus ниже соответствуют `jmx-exporter/kafka-4.3.yml` (`lowercaseOutputName: true`, `*PerSec` → `*_total`). Для rate используйте `rate(...[$__rate_interval])`.

## Алертить в первую очередь

Официальный минимум: `ActiveControllerCount`, `OfflinePartitionsCount`, `UncleanLeaderElectionsPerSec`. На практике этого мало: ISR и диски падают раньше, чем «нет контроллера».

| Что смотреть | JMX | Prometheus | Норма |
| --- | --- | --- | --- |
| Один active controller | `kafka.controller:type=KafkaController,name=ActiveControllerCount` | `kafka_controller_kafkacontroller_activecontrollercount` | сумма по кластеру = 1 |
| Offline partitions | `...,name=OfflinePartitionsCount` | `kafka_controller_kafkacontroller_offlinepartitionscount` | 0 |
| Unclean leader election | `kafka.controller:type=ControllerStats,name=UncleanLeaderElectionsPerSec` | `kafka_controller_controllerstats_uncleanleaderelections_total` | 0, иначе возможна потеря данных |
| Under min ISR | `kafka.server:type=ReplicaManager,name=UnderMinIsrPartitionCount` | `kafka_server_replicamanager_underminisrpartitioncount` | 0, иначе produce с `acks=all` начнёт падать |
| Under-replicated | `...,name=UnderReplicatedPartitions` | `kafka_server_replicamanager_underreplicatedpartitions` | 0 в стабильном кластере |
| Offline log dir | `kafka.log:type=LogManager,name=OfflineLogDirectoryCount` | `kafka_log_logmanager_offlinelogdirectorycount` | 0 |
| Fenced brokers | `kafka.controller:type=KafkaController,name=FencedBrokerCount` | `kafka_controller_kafkacontroller_fencedbrokercount` | 0 вне rolling restart |
| Active brokers | `...,name=ActiveBrokerCount` | `kafka_controller_kafkacontroller_activebrokercount` | равно числу брокеров |

## Насыщение брокера

| Что смотреть | JMX | Prometheus | Норма |
| --- | --- | --- | --- |
| Request handler idle | `kafka.server:type=KafkaRequestHandlerPool,name=RequestHandlerAvgIdlePercent` | `kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent` | > 0.3 |
| Network processor idle | `kafka.network:type=SocketServer,name=NetworkProcessorAvgIdlePercent` | `kafka_network_socketserver_networkprocessoravgidle_percent` | > 0.3 |
| Request queue | `kafka.network:type=RequestChannel,name=RequestQueueSize` | `kafka_network_requestchannel_requestqueuesize` | около 0 |
| Produce / Fetch p99 | `kafka.network:type=RequestMetrics,name=TotalTimeMs,request=Produce\|FetchConsumer` | `kafka_network_requestmetrics_totaltimems{quantile="0.99"}` | смотреть относительно baseline |
| Разбивка latency | `RequestQueueTimeMs`, `LocalTimeMs`, `RemoteTimeMs`, `ResponseSendTimeMs` | те же имена + `quantile` | `RemoteTimeMs` растёт при `acks=all` и медленных follower |
| Ошибки запросов | `kafka.network:type=RequestMetrics,name=ErrorsPerSec,request=...,error=...` | `kafka_network_requestmetrics_errors_total` | всё кроме `error=NONE` ≈ 0 |

`RequestHandlerAvgIdlePercent` в JMX — Yammer Meter, атрибут `MeanRate`. В exporter он уже превращён в gauge 0..1.

## Трафик

Брать **кумулятивный** `Count`, не `OneMinuteRate`. Rate в Prometheus считается через `rate()`.

| Что смотреть | JMX | Prometheus |
| --- | --- | --- |
| Messages in | `kafka.server:type=BrokerTopicMetrics,name=MessagesInPerSec` | `kafka_server_brokertopicmetrics_messagesin_total` |
| Bytes in / out | `BytesInPerSec` / `BytesOutPerSec` | `..._bytesin_total` / `..._bytesout_total` |
| Replication bytes | `ReplicationBytesInPerSec` / `ReplicationBytesOutPerSec` | без label `topic` |
| Failed produce / fetch | `FailedProduceRequestsPerSec` / `FailedFetchRequestsPerSec` | `..._failedproducerequests_total` |
| Rejected bytes | `BytesRejectedPerSec` | batch больше `max.message.bytes` |

Per-topic MBean содержит `topic=...`. Агрегат без `topic` тоже есть. На дашборде кластерный трафик суммируется по per-topic series (`topic=~".+"`), чтобы не удвоить агрегат.

## KRaft (обязательно для 4.3)

| Что смотреть | JMX | Prometheus | Зачем |
| --- | --- | --- | --- |
| Raft leader / epoch / state | `kafka.server:type=raft-metrics` | `kafka_server_raft_metrics_current_leader`, `_current_epoch`, `_current_state` | split-brain / частые выборы |
| Commit latency | `commit-latency-avg`, `commit-latency-max` | `kafka_server_raft_metrics_commit_latency_avg` | metadata log тормозит controller |
| Broker metadata lag | `kafka.server:type=broker-metadata-metrics` attr `last-applied-record-lag-ms` | `kafka_server_broker_metadata_metrics_last_applied_record_lag_ms` | брокер отстаёт от metadata log |
| Controller metadata lag | `KafkaController,name=LastAppliedRecordLagMs` | `kafka_controller_kafkacontroller_lastappliedrecordlagms` | на active controller = 0 |
| Controller idle (4.2+) | `kafka.controller:type=ControllerEventManager,name=AvgIdleRatio` | `kafka_controller_controllereventmanager_avgidleratio` | 0 = поток всегда занят, 1 = простаивает |
| Metadata loader idle (4.2+) | `kafka.server:type=MetadataLoader,name=AvgIdleRatio` | `kafka_server_metadataloader_avgidleratio` | брокер медленно применяет metadata |
| Event queue | `ControllerEventManager,name=EventQueueTimeMs` | `kafka_controller_controllereventmanager_eventqueuetimems` | wait в очереди controller растёт при failover |
| Metadata errors | `KafkaController,name=MetadataErrorCount` | `kafka_controller_kafkacontroller_metadataerrorcount` | 0 |

## Репликация

| Что смотреть | JMX | Prometheus | Норма |
| --- | --- | --- | --- |
| ISR shrink / expand | `IsrShrinksPerSec` / `IsrExpandsPerSec` | `..._isrshrinks_total` / `..._isrexpands_total` | 0 вне отказов |
| Max replica lag | `kafka.server:type=ReplicaFetcherManager,name=MaxLag,clientId=Replica` | `kafka_server_replicafetchermanager_maxlag` | порядка размера produce batch |
| Leaders / partitions | `LeaderCount` / `PartitionCount` | `..._leadercount` / `..._partitioncount` | примерно равномерно |
| Preferred imbalance | `PreferredReplicaImbalanceCount` | `..._preferredreplicaimbalancecount` | 0 после rebalance |
| Reassignment | `ReassigningPartitions` | `..._reassigningpartitions` | 0 вне reassignment |

`FetcherLagMetrics` per replica/partition в дефолтный scrape не входят: слишком высокая cardinality. Для lag consumer group JMX брокера недостаточно — нужен отдельный exporter (`kafka_exporter`) или client metrics.

## Диск и retention (новое в 4.3)

KIP-1257 добавил процент заполнения retention, а не только размер в байтах.

| Что смотреть | JMX | Когда полезно |
| --- | --- | --- |
| Partition size % of `retention.bytes` | `kafka.log:type=Log,name=RetentionSizeInPercent,topic=...,partition=...` | обычные топики; 0 если retention безлимитный; может быть > 100 при delayed cleanup |
| Total / local % для tiered storage | `kafka.log.remote:type=RemoteLogManager,name=RetentionSizeInPercent` и `LocalRetentionSizeInPercent` | отдельно давление на local disk |
| Offline dirs / recovery | `OfflineLogDirectoryCount`, `remainingLogsToRecover`, `LogDirectoryOffline` | диск умер или брокер ещё поднимается |
| Log flush | `kafka.log:type=LogFlushStats,name=LogFlushRateAndTimeMs` | p99 flush |

Per-partition series лежат в `jmx-exporter/kafka-4.3-partitions.yml`. На кластере с тысячами партиций их нельзя мешать с основным scrape без лимитов.

## Consumer groups (протокол 4.x)

| Что смотреть | JMX | Prometheus |
| --- | --- | --- |
| Groups by state | `kafka.server:type=group-coordinator-metrics,name=consumer-group-count,state=...` | `kafka_server_group_coordinator_metrics_consumer_group_count` |
| Rebalance rate | `...,name=consumer-group-rebalance-rate` | `..._consumer_group_rebalance_rate` |
| Coordinator idle | `...,name=thread-idle-ratio-avg` | `..._thread_idle_ratio_avg` |
| Classic groups | `kafka.coordinator.group:type=GroupMetadataManager,name=NumGroups` | `kafka_coordinator_group_groupmetadatamanager_numgroups` |

Частые rebalance при стабильном трафике обычно значат session timeout / GC pause на клиентах, не проблему диска брокера.

## Share groups

Имеет смысл только если включён share consumer. Иначе series пустые.

- `kafka.server:type=ShareGroupMetrics,name=RecordAcknowledgementsPerSec`
- `kafka.server:type=share-coordinator-metrics,name=thread-idle-ratio-avg`
- `...,name=write-latency-avg`

`SharePartitionMetrics` per group/topic/partition в дефолтный конфиг не входят.

## JVM

Kafka без JVM-метрик мониторить нельзя: длинный GC выглядит как ISR shrink и rebalance.

- heap used/max
- GC collection time
- process CPU
- open file descriptors

## Что сознательно не собираем по умолчанию

- Per-partition `Log Size` / offsets / `FetcherLagMetrics` / `kafka.cluster:type=Partition`
- RequestMetrics с `version=`
- Quota per user/client-id
- Client producer/consumer MBeans (это другой процесс, не брокер)
- ZooKeeper
- `OneMinuteRate` / `FiveMinuteRate` — дублируют `Count` и хуже для Prometheus

## Consumer lag

На брокере нет нормальной cluster-wide метрики consumer lag в Apache Kafka 4.3. Lag смотреть в `kafka_exporter`: `kafka_consumergroup_lag`, `kafka_consumergroup_lag_sum`, `kafka_consumergroup_members`. Подробности в [PROMETHEUS-METRICS.md](PROMETHEUS-METRICS.md).
