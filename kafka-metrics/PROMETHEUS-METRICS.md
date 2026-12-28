# Kafka 4.3 Prometheus metrics catalog

Каталог для анализа через Prometheus MCP. В кластере три источника:

| Job / источник | Что даёт |
| --- | --- |
| Kafka JMX Exporter `:7071` | брокер, controller, KRaft, JVM, process disk I/O |
| `node_exporter` на хостах | disk util/await/iowait, FS, page cache, NIC, CPU |
| `kafka_exporter` | consumer group lag, offsets, members, topic offsets |

Имена Kafka JMX соответствуют scrape `jmx-exporter/kafka-4.3.yml` (основной) и `jmx-exporter/kafka-4.3-partitions.yml` (опциональный, высокая cardinality).

Kafka: **4.3.x, только KRaft**.  
Exporter: Prometheus JMX Exporter **1.7.0**, Java agent `:7071`.  
`lowercaseOutputName: true`, `lowercaseOutputLabelNames: true`.  
JMX `*PerSec` + атрибут `Count` → Prometheus counter `*_total`. Rate считать через `rate()` / `increase()`, не через JMX `OneMinuteRate`.

Стандартные labels Prometheus: `job`, `instance`. Ниже указаны только дополнительные labels.

---

## Как анализировать

1. Сначала здоровье кластера: controller, offline partitions, under min ISR, offline disks, unclean elections.
2. Потом saturation: handler idle, network idle, request queue, latency breakdown.
3. Потом I/O: bytes in/out, `linux-disk-*`, flush, место на диске.
4. Потом KRaft metadata lag и controller idle.
5. Потом groups / JVM / GC.
6. Не делать вывод по одной метрике. ISR shrink + GC pause и ISR shrink + disk util=100% — разные инциденты.

Правила запросов:

- Counter: `rate(metric[$__rate_interval])` или `increase(metric[15m])`.
- Gauge: текущее значение, `max_over_time`, сравнение с baseline.
- Histogram Kafka экспортируется как summary без `_sum`: смотреть `{quantile="0.99"}` и `{quantile="0.999"}`.
- Per-topic series имеют label `topic`. Агрегат без `topic` — отдельная series. Не суммировать оба сразу.
- Controller-only узел не отдаёт `ReplicaManager` / `BrokerTopicMetrics`. Это нормально.
- Broker-only узел может не отдавать `ActiveControllerCount=1`. Active controller один на кластер.
- Отсутствие series ≠ ноль. Сначала проверить `up` нужного job и роль узла.
- Consumer lag брать из `kafka_exporter`, не из JMX брокера.
- Disk util / await / free space брать из `node_exporter`, не из Kafka JMX.
- Labels инстансов у трёх job могут отличаться. Для корреляции диска джойнить по hostname, не слепо по `instance` (`broker:7071` vs `host:9100`).

Полезные проверки наличия:

```promql
up{job="kafka"}
count by (instance) (kafka_server_replicamanager_leadercount)
count by (instance) (kafka_controller_kafkacontroller_activecontrollercount)
```

---

## 1. Доступность scrape и JVM

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `up` | gauge | job, instance | 1 если scrape успешен | брокер/exporter жив | 0 = процесс или agent недоступен |
| `jvm_uptime_ms` | gauge | | uptime JVM | рестарт брокера | резкое падение = restart |
| `jvm_heap_memory_used_bytes` | gauge | | used heap | давление памяти | устойчиво > 85% max — риск GC |
| `jvm_heap_memory_max_bytes` | gauge | | max heap | знаменатель heap ratio | |
| `jvm_heap_memory_committed_bytes` | gauge | | committed heap | | |
| `jvm_nonheap_memory_used_bytes` | gauge | | metaspace/code cache | утечки native/class | рост без предела |
| `jvm_gc_collection_count_total` | counter | `gc` | число GC | частота пауз | резкий рост young/full GC |
| `jvm_gc_collection_time_ms_total` | counter | `gc` | суммарное время GC, ms | длинный GC → ISR shrink, session timeout | `rate(...[5m])` десятки ms/s уже плохо |
| `jvm_process_cpu_load` | gauge | | CPU процесса 0..1 | saturation CPU | > 0.8 долго |
| `jvm_system_cpu_load` | gauge | | CPU хоста 0..1 | шум соседей / iowait косвенно | |
| `jvm_thread_count` | gauge | | число потоков | утечка threads | монотонный рост |
| `jvm_open_file_descriptors` | gauge | | открытые FD | Kafka держит сегменты логов | близко к max |
| `jvm_max_file_descriptors` | gauge | | лимит FD | | `open/max > 0.8` |

Heap ratio:

```promql
jvm_heap_memory_used_bytes / jvm_heap_memory_max_bytes
rate(jvm_gc_collection_time_ms_total[5m])
```

---

## 2. Здоровье кластера и controller

Смотреть на controller-узлах. На combined broker+controller метрики тоже есть.

| Prometheus | Type | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- |
| `kafka_controller_kafkacontroller_activecontrollercount` | gauge | 1 если этот узел active controller | кворум жив | **sum по кластеру = 1**. 0 или >1 — critical |
| `kafka_controller_kafkacontroller_activebrokercount` | gauge | число active brokers | состав кластера | равно ожидаемому числу брокеров |
| `kafka_controller_kafkacontroller_fencedbrokercount` | gauge | fenced brokers | брокер не в ISR/не registered | 0 вне restart |
| `kafka_controller_kafkacontroller_controlledshutdownbrokercount` | gauge | brokers в controlled shutdown | rolling restart | >0 только во время выкладки |
| `kafka_controller_kafkacontroller_offlinepartitionscount` | gauge | offline partitions | данные недоступны | **0** |
| `kafka_controller_kafkacontroller_globaltopiccount` | gauge | число топиков | inventory | резкое изменение |
| `kafka_controller_kafkacontroller_globalpartitioncount` | gauge | число партиций | capacity | |
| `kafka_controller_kafkacontroller_preferredreplicaimbalancecount` | gauge | лидер не preferred replica | перекос после failover | 0 после rebalance |
| `kafka_controller_kafkacontroller_metadataerrorcount` | gauge | ошибки обработки metadata log | порча/баг metadata | рост = critical |
| `kafka_controller_kafkacontroller_lastappliedrecordoffset` | gauge | offset применённой metadata | | |
| `kafka_controller_kafkacontroller_lastcommittedrecordoffset` | gauge | committed metadata offset | | applied отстаёт от committed |
| `kafka_controller_kafkacontroller_lastappliedrecordlagms` | gauge | lag применения metadata, ms | controller не успевает | на active controller ≈ 0 |
| `kafka_controller_kafkacontroller_timedoutbrokerheartbeatcount` | gauge | heartbeat timeout с старта | брокер пропадает | рост на active controller |
| `kafka_controller_kafkacontroller_newactivecontrollerscount` | gauge | сколько раз видели нового controller | flap выборов | рост вне maintenance |
| `kafka_controller_kafkacontroller_eventqueueoperationsstartedcount` | gauge | операции event queue | нагрузка controller | |
| `kafka_controller_kafkacontroller_eventqueueoperationstimedoutcount` | gauge | timeout операций queue | controller перегружен | рост |
| `kafka_controller_controllerstats_uncleanleaderelections_total` | counter | unclean elections | **возможна потеря данных** | increase за окно = 0 |
| `kafka_controller_controllerstats_electionfromeligibleleaderreplicas_total` | counter | election из ELR | | |
| `kafka_controller_kafkacontroller_eventqueueoperationsstartedcount` | gauge | операции event queue с старта | нагрузка controller | устойчивый рост |
| `kafka_controller_controllereventmanager_eventqueuetimems` | gauge | wait в очереди, `quantile` | | p99 растёт |
| `kafka_controller_controllereventmanager_eventqueueprocessingtimems` | gauge | processing time, `quantile` | | |
| `kafka_controller_controllereventmanager_avgidleratio` | gauge | idle controller thread 0..1 | saturation controller | **> 0.3**; < 0.3 долго = busy |

```promql
sum(kafka_controller_kafkacontroller_activecontrollercount)
max(kafka_controller_kafkacontroller_offlinepartitionscount)
increase(kafka_controller_controllerstats_uncleanleaderelections_total[15m])
```

---

## 3. KRaft quorum и metadata

Есть на brokers и controllers.

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_server_raft_metrics_current_state` | gauge | `state` | 1 для текущего состояния | роль в quorum | один leader среди voters |
| `kafka_server_raft_metrics_current_leader` | gauge | | id текущего leader, -1 unknown | | одинаковый leader на всех; -1 = нет quorum |
| `kafka_server_raft_metrics_current_epoch` | gauge | | epoch | выборы | частый рост = instability |
| `kafka_server_raft_metrics_current_vote` | gauge | | за кого голосовали | | |
| `kafka_server_raft_metrics_high_watermark` | gauge | | HW metadata log | | отстаёт от log-end-offset |
| `kafka_server_raft_metrics_log_end_offset` | gauge | | конец raft log | | |
| `kafka_server_raft_metrics_commit_latency_avg` | gauge | | avg commit metadata, ms | диск/сеть quorum | рост вместе с produce latency metadata |
| `kafka_server_raft_metrics_commit_latency_max` | gauge | | max commit latency | | смотреть значение, не rate |
| `kafka_server_raft_metrics_election_latency_avg` | gauge | | avg election ms | | |
| `kafka_server_raft_metrics_election_latency_max` | gauge | | max election ms | | |
| `kafka_server_raft_metrics_fetch_records_rate` | gauge | | records/s с leader | follower жив | 0 на follower долго |
| `kafka_server_raft_metrics_append_records_rate` | gauge | | append/s на leader | metadata write load | |
| `kafka_server_raft_metrics_poll_idle_ratio_avg` | gauge | | idle Raft IO thread | saturation raft | низкий idle |
| `kafka_server_raft_channel_metrics_incoming_byte_total` | counter | | raft network in | | |
| `kafka_server_raft_channel_metrics_outgoing_byte_total` | counter | | raft network out | | |
| `kafka_server_raft_channel_metrics_request_total` | counter | | raft requests | | |
| `kafka_server_raft_channel_metrics_response_total` | counter | | raft responses | | |
| `kafka_server_broker_metadata_metrics_last_applied_record_offset` | gauge | | applied metadata offset на broker | | |
| `kafka_server_broker_metadata_metrics_last_applied_record_timestamp` | gauge | | timestamp applied | | |
| `kafka_server_broker_metadata_metrics_last_applied_record_lag_ms` | gauge | | broker metadata lag ms | брокер работает на старой metadata | **> 30s** плохо |
| `kafka_server_broker_metadata_metrics_metadata_load_error_count` | gauge | | ошибки load delta | | рост |
| `kafka_server_broker_metadata_metrics_metadata_apply_error_count` | gauge | | ошибки apply image | | рост |
| `kafka_server_metadataloader_currentmetadataversion` | gauge | | metadata.version | rolling upgrade | одинаково на кластере после finalize |
| `kafka_server_metadataloader_currentcontrollerid` | gauge | | id controller, -1 unknown | | -1 |
| `kafka_server_metadataloader_handleloadsnapshotcount` | gauge | | сколько snapshot загружено | | частый рост |
| `kafka_server_metadataloader_avgidleratio` | gauge | | idle metadata loader 0..1 | брокер медленно применяет metadata | низкий idle + lag |
| `kafka_server_snapshotemitter_latestsnapshotgeneratedbytes` | gauge | | размер snapshot | | |
| `kafka_server_snapshotemitter_latestsnapshotgeneratedagems` | gauge | | возраст snapshot | | слишком старый snapshot |

`current_state` values: `leader`, `follower`, `observer`, `candidate`, `voted`, `unattached`.

```promql
kafka_server_raft_metrics_current_leader
kafka_server_broker_metadata_metrics_last_applied_record_lag_ms
kafka_server_raft_metrics_commit_latency_avg
```

---

## 4. Репликация партиций

Только brokers.

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_server_replicamanager_underreplicatedpartitions` | gauge | | ISR меньше числа реплик | replica lag / broker down | 0 в steady state |
| `kafka_server_replicamanager_underminisrpartitioncount` | gauge | | ISR < `min.insync.replicas` | `acks=all` начнёт фейлиться | **0** |
| `kafka_server_replicamanager_atminisrpartitioncount` | gauge | | ISR == min ISR | запас прочности исчерпан | предупреждение |
| `kafka_server_replicamanager_partitioncount` | gauge | | партиции на брокере | баланс | примерно равномерно |
| `kafka_server_replicamanager_leadercount` | gauge | | лидеры на брокере | баланс лидеров | примерно равномерно |
| `kafka_server_replicamanager_offlinereplicacount` | gauge | | offline replicas | | 0 |
| `kafka_server_replicamanager_reassigningpartitions` | gauge | | идёт reassignment | | 0 вне reassignment |
| `kafka_server_replicamanager_produceridcount` | gauge | | producer id на репликах | idempotent/txn producers | аномальный рост |
| `kafka_server_replicamanager_isrshrinks_total` | counter | | ISR shrink events | broker/disk/GC | 0 вне отказов |
| `kafka_server_replicamanager_isrexpands_total` | counter | | ISR expand events | replica догнала | после recovery |
| `kafka_server_replicamanager_failedisrupdates_total` | counter | | failed ISR update | | 0 |
| `kafka_server_replicafetchermanager_maxlag` | gauge | `clientid`, `broker` | max lag follower vs leader, messages | replica отстаёт | порядка размера produce batch |
| `kafka_server_replicafetchermanager_minfetchrate` | gauge | `clientid`, `broker` | min fetch rate replica | replica почти не читает | около 0 при живом leader — плохо |

```promql
sum(kafka_server_replicamanager_underreplicatedpartitions)
sum(kafka_server_replicamanager_underminisrpartitioncount)
max by (instance) (kafka_server_replicafetchermanager_maxlag)
rate(kafka_server_replicamanager_isrshrinks_total[5m])
```

---

## 5. Трафик топиков

`topic` есть у per-topic series. Без `topic` — агрегат брокера. Для кластера суммировать **либо** агрегаты, **либо** `topic=~".+"`, не оба.

| Prometheus | Type | Labels | Что делает | Зачем |
| --- | --- | --- | --- | --- |
| `kafka_server_brokertopicmetrics_messagesin_total` | counter | `topic?` | входящие records | нагрузка produce |
| `kafka_server_brokertopicmetrics_bytesin_total` | counter | `topic?` | bytes in от клиентов | сеть/диск write |
| `kafka_server_brokertopicmetrics_bytesout_total` | counter | `topic?` | bytes out клиентам | consume traffic |
| `kafka_server_brokertopicmetrics_bytesrejected_total` | counter | `topic?` | отвергнутые bytes | batch > `max.message.bytes` |
| `kafka_server_brokertopicmetrics_replicationbytesin_total` | counter | | bytes in от brokers | replication |
| `kafka_server_brokertopicmetrics_replicationbytesout_total` | counter | | bytes out к brokers | replication |
| `kafka_server_brokertopicmetrics_totalproducerequests_total` | counter | `topic?` | produce requests | |
| `kafka_server_brokertopicmetrics_totalfetchrequests_total` | counter | `topic?` | fetch requests | |
| `kafka_server_brokertopicmetrics_failedproducerequests_total` | counter | `topic?` | failed produce | ошибки записи |
| `kafka_server_brokertopicmetrics_failedfetchrequests_total` | counter | `topic?` | failed fetch | ошибки чтения |
| `kafka_server_brokertopicmetrics_producemessageconversions_total` | counter | `topic?` | convert produce | старый client protocol |
| `kafka_server_brokertopicmetrics_fetchmessageconversions_total` | counter | `topic?` | convert fetch | CPU на conversion |
| `kafka_server_brokertopicmetrics_reassignmentbytesin_total` | counter | | reassignment in | 0 вне reassignment |
| `kafka_server_brokertopicmetrics_reassignmentbytesout_total` | counter | | reassignment out | |
| `kafka_server_brokertopicmetrics_nokeycompactedtopicrecords_total` | counter | | compact topic без key | должно быть 0 |
| `kafka_server_brokertopicmetrics_invalidmagicnumberrecords_total` | counter | | битый magic | 0 |
| `kafka_server_brokertopicmetrics_invalidmessagecrcrecords_total` | counter | | CRC errors | диск/сеть/баг client |
| `kafka_server_brokertopicmetrics_invalidoffsetorsequencerecords_total` | counter | | дырки offset/sequence | 0 |

Tiered storage, если включён. Иначе series нет.

| Prometheus | Type | Labels | Что делает | Зачем |
| --- | --- | --- | --- | --- |
| `kafka_server_brokertopicmetrics_remotefetchbytes_total` | counter | `topic?` | чтение из remote | |
| `kafka_server_brokertopicmetrics_remotefetchrequests_total` | counter | `topic?` | remote fetch requests | |
| `kafka_server_brokertopicmetrics_remotefetcherrors_total` | counter | `topic?` | remote fetch errors | remote storage болен |
| `kafka_server_brokertopicmetrics_remotecopybytes_total` | counter | `topic?` | copy в remote | |
| `kafka_server_brokertopicmetrics_remotecopyrequests_total` | counter | `topic?` | copy requests | |
| `kafka_server_brokertopicmetrics_remotecopyerrors_total` | counter | `topic?` | copy errors | данные не уезжают в remote |
| `kafka_server_brokertopicmetrics_remotecopylagbytes` | gauge | `topic?` | ещё не скопировано | lag tiering |
| `kafka_server_brokertopicmetrics_remotecopylagsegments` | gauge | `topic?` | segments lag | |
| `kafka_server_brokertopicmetrics_remotedeleterequests_total` | counter | `topic?` | remote deletes | |
| `kafka_server_brokertopicmetrics_remotedeleteerrors_total` | counter | `topic?` | remote delete errors | |
| `kafka_server_brokertopicmetrics_remotedeletelagbytes` | gauge | `topic?` | delete lag | |
| `kafka_server_brokertopicmetrics_remotelogsizebytes` | gauge | `topic?` | размер remote log | |

```promql
sum(rate(kafka_server_brokertopicmetrics_bytesin_total{topic=~".+"}[5m]))
sum(rate(kafka_server_brokertopicmetrics_failedproducerequests_total{topic=~".+"}[5m]))
topk(10, sum by (topic) (rate(kafka_server_brokertopicmetrics_bytesin_total{topic=~".+"}[5m])))
```

---

## 6. Latency, очереди, saturation

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_network_requestmetrics_totaltimems_count_total` | counter | `request` | число Produce/Fetch и других request | mix нагрузки; `RequestsPerSec` в 4.3 только с `version=` и в scrape не входит | |
| `kafka_network_requestmetrics_errors_total` | counter | `request`, `error` | ошибки ответа | `error=NONE` = успех | всё кроме NONE ≈ 0 |
| `kafka_network_requestmetrics_totaltimems` | gauge | `request`, `quantile` | полное время request | SLO latency | сравнивать с baseline |
| `kafka_network_requestmetrics_requestqueuetimems` | gauge | `request`, `quantile` | ждал в request queue | broker overloaded | рост |
| `kafka_network_requestmetrics_localtimems` | gauge | `request`, `quantile` | обработка на лидере | диск/CPU local | рост при disk I/O |
| `kafka_network_requestmetrics_remotetimems` | gauge | `request`, `quantile` | ждал follower | `acks=all`, медленный replica | рост |
| `kafka_network_requestmetrics_responsequeuetimems` | gauge | `request`, `quantile` | ждал в response queue | | |
| `kafka_network_requestmetrics_responsesendtimems` | gauge | `request`, `quantile` | отправка ответа | сеть/client slow | |
| `kafka_network_requestmetrics_localtimems_count_total` | counter | `request` | число измерений local time | | |
| `kafka_network_requestchannel_requestqueuesize` | gauge | | request queue | handlers не успевают | около 0 |
| `kafka_network_requestchannel_responsequeuesize` | gauge | | response queue | | |
| `kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent` | gauge | | idle handlers 0..1 | главная saturation CPU/disk брокера | **> 0.3** |
| `kafka_network_socketserver_networkprocessoravgidle_percent` | gauge | | idle network processors | saturation сети | **> 0.3** |
| `kafka_server_delayedoperationpurgatory_purgatorysize` | gauge | `delayedoperation` | ждущие produce/fetch/share | produce ждёт acks; fetch ждёт данных | fetch высокий при long poll — норма |
| `kafka_server_delayedoperationpurgatory_numdelayedoperations` | gauge | `delayedoperation` | число delayed ops | | |
| `kafka_server_socket_server_metrics_connection_count` | gauge | `listener`, `networkprocessor` | открытые соединения | connection storm | резкий рост |

`delayedoperation`: `Produce`, `Fetch`, `ShareFetch`, …

Разбор produce latency:

- высокий `requestqueuetimems` → handlers/очередь;
- высокий `localtimems` → диск, log flush, CPU;
- высокий `remotetimems` → follower/replication/`acks=all`;
- высокий `responsesendtimems` → сеть или медленный client.

```promql
kafka_network_requestmetrics_totaltimems{request="Produce",quantile="0.99"}
kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent
sum by (request, error) (rate(kafka_network_requestmetrics_errors_total{error!="NONE"}[5m]))
```

---

## 7. Диск, flush, I/O

Kafka 4.3 на Linux отдаёт только process-level disk bytes. Page-cache metrics (`rchar`, `wchar`, `syscr`, `syscw`) есть с **4.4**. Util/await/iowait/free space брать из `node_exporter` на тех же хостах.

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_server_kafkaserver_linux_disk_read_bytes` | gauge* | | bytes, реально прочитанные с диска, без page cache | consume miss cache | `rate()`; высокий при cache miss |
| `kafka_server_kafkaserver_linux_disk_write_bytes` | gauge* | | bytes, записанные на диск | produce + flush | `rate()` сравнивать с bytes in |
| `kafka_log_logflushstats_logflushrateandtimems` | gauge | `quantile` | время flush log | диск не успевает | рост p99 |
| `kafka_log_logflushstats_logflushrateandtimems_count_total` | counter | | число flush | | |
| `kafka_log_logmanager_offlinelogdirectorycount` | gauge | | offline `log.dirs` | диск умер | **0** |
| `kafka_log_logmanager_logdirectoryoffline` | gauge | возможно dir labels | 1 = dir offline | какой каталог | 0 |
| `kafka_log_logcleaner_max_clean_time_secs` и cleaner gauges | gauge | | log compaction | compact topics | cleaner не успевает |
| `kafka_log_logcleanermanager_*` | gauge | | cleaner manager | dirty/uncleanable | |

\* JMX отдаёт накопительный gauge. Для скорости использовать `rate()`, как для counter. Только Linux.

Интерпретация I/O:

- `rate(write_bytes)` ≈ `rate(bytesin)` — запись доходит до диска.
- `rate(read_bytes)` << `rate(bytesout)` — consume из page cache, норма.
- `rate(read_bytes)` ≈ `rate(bytesout)` — cache miss, мало RAM или random consume.
- высокий `localtimems` + flush p99 + handler idle < 0.3 → диск.
- `offlinelogdirectorycount > 0` → critical, независимо от throughput.

```promql
rate(kafka_server_kafkaserver_linux_disk_write_bytes[5m])
rate(kafka_server_kafkaserver_linux_disk_read_bytes[5m])
kafka_log_logflushstats_logflushrateandtimems{quantile="0.99"}
kafka_log_logmanager_offlinelogdirectorycount
```

Per-partition, только optional scrape `kafka-4.3-partitions.yml`:

| Prometheus | Type | Labels | Что делает | Зачем |
| --- | --- | --- | --- | --- |
| `kafka_log_log_size` | gauge | `topic`, `partition` | размер партиции на диске | hot partition / disk fill |
| `kafka_log_log_retentionsizeinpercent` | gauge | `topic`, `partition` | % от `retention.bytes` (KIP-1257) | retention pressure; 0 если unlimited; может быть >100 |
| `kafka_log_log_numlogsegments` | gauge | `topic`, `partition` | число сегментов | слишком мелкий segment.bytes |
| `kafka_log_log_logstartoffset` | gauge | `topic`, `partition` | first offset | retention двигает start |
| `kafka_log_log_logendoffset` | gauge | `topic`, `partition` | last offset | вместе с start = объём сообщений |
| `kafka_log_remote_remotelogmanager_retentionsizeinpercent` | gauge | `topic`, `partition` | total local+remote % | tiered |
| `kafka_log_remote_remotelogmanager_localretentionsizeinpercent` | gauge | `topic`, `partition` | local % от `local.retention.bytes` | давление local disk |

```promql
topk(10, kafka_log_log_retentionsizeinpercent)
topk(10, kafka_log_log_size)
```

---

## 8. Consumer / streams / classic groups

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_server_group_coordinator_metrics_num_partitions` | gauge | `state` | `__consumer_offsets` partitions: loading/active/failed | coordinator health | `failed=0`, `loading` только после rebalance coordinator |
| `kafka_server_group_coordinator_metrics_partition_load_time_avg` | gauge | | avg load offsets metadata, ms | | |
| `kafka_server_group_coordinator_metrics_partition_load_time_max` | gauge | | max load time | | |
| `kafka_server_group_coordinator_metrics_thread_idle_ratio_avg` | gauge | | idle coordinator threads | coordinator saturation | низкий idle |
| `kafka_server_group_coordinator_metrics_event_queue_size` | gauge | | coordinator event queue | | устойчивый рост |
| `kafka_server_group_coordinator_metrics_event_queue_time_ms_p99` | gauge | | wait p99 | | |
| `kafka_server_group_coordinator_metrics_event_processing_time_ms_p99` | gauge | | processing p99 | | |
| `kafka_server_group_coordinator_metrics_group_count` | gauge | `protocol` | groups: consumer/classic/streams/share | inventory | |
| `kafka_server_group_coordinator_metrics_consumer_group_count` | gauge | `state` | consumer groups: empty/assigning/reconciling/stable/dead | rebalance storm | много `assigning`/`reconciling` |
| `kafka_server_group_coordinator_metrics_consumer_group_rebalance_rate` | gauge | | rebalance/s | клиенты flapping | рост при стабильном трафике |
| `kafka_server_group_coordinator_metrics_consumer_group_rebalance_count` | gauge | | cumulative rebalances | | |
| `kafka_server_group_coordinator_metrics_streams_group_count` | gauge | `state` | streams groups | | |
| `kafka_server_group_coordinator_metrics_streams_group_rebalance_rate` | gauge | | streams rebalance/s | | |
| `kafka_server_group_coordinator_metrics_offset_commit_rate` | gauge | | offset commit/s | | внезапный 0 при живых consumers |
| `kafka_server_group_coordinator_metrics_offset_commit_count` | gauge | | cumulative commits | | |
| `kafka_server_group_coordinator_metrics_offset_expiration_rate` | gauge | | expired offsets/s | | |
| `kafka_server_group_coordinator_metrics_offset_deletion_rate` | gauge | | admin delete offsets/s | | |
| `kafka_coordinator_group_groupmetadatamanager_numgroups` | gauge | | classic groups | | |
| `kafka_coordinator_group_groupmetadatamanager_numgroupsstable` | gauge | | classic stable | | |
| `kafka_coordinator_group_groupmetadatamanager_numgroupspreparingrebalance` | gauge | | classic preparing rebalance | | долго >0 |
| `kafka_coordinator_group_groupmetadatamanager_numoffsets` | gauge | | committed offsets | | |

Частые rebalance при ровном трафике чаще значат client GC / session timeout, не диск брокера. Проверять вместе с `jvm_gc_collection_time_ms_total` **клиентов**, если они scraped; на брокере смотреть coordinator idle и group states.

---

## 9. Transactions

| Prometheus | Type | Что делает | Зачем | Норма |
| --- | --- | --- | --- | --- |
| `kafka_server_transaction_coordinator_metrics_partition_load_time_avg` | gauge | load txn metadata avg ms | | |
| `kafka_server_transaction_coordinator_metrics_partition_load_time_max` | gauge | load txn metadata max ms | | |
| `kafka_server_addpartitionstotxnmanager_verificationfailurerate` | gauge | failed txn verification | rolls/reassignment дают краткий всплеск | steady 0 |
| `kafka_server_addpartitionstotxnmanager_verificationtimems` | gauge | verification latency | | |

---

## 10. Share groups

Пусто, если share consumers не используются.

| Prometheus | Type | Labels | Что делает | Зачем |
| --- | --- | --- | --- | --- |
| `kafka_server_brokertopicmetrics_totalsharefetchrequests_total` | counter | `topic?` | share fetch requests | |
| `kafka_server_brokertopicmetrics_failedsharefetchrequests_total` | counter | `topic?` | failed share fetch | |
| `kafka_server_brokertopicmetrics_totalshareacknowledgementrequests_total` | counter | `topic?` | share acks | |
| `kafka_server_brokertopicmetrics_failedshareacknowledgementrequests_total` | counter | `topic?` | failed share acks | |
| `kafka_server_sharegroupmetrics_recordacknowledgements_total` | counter | `acktype` | Accept/Release/Reject/Renew | много Reject/Release |
| `kafka_server_share_coordinator_metrics_thread_idle_ratio_avg` | gauge | | idle share coordinator | |
| `kafka_server_share_coordinator_metrics_write_rate` | gauge | | state writes/s | |
| `kafka_server_share_coordinator_metrics_write_latency_avg` | gauge | | write latency | |
| `kafka_server_share_coordinator_metrics_write_latency_max` | gauge | | max write latency | |
| `kafka_server_share_coordinator_metrics_num_partitions` | gauge | `state` | share-state partitions | `failed=0` |
| `kafka_server_sharesessioncache_sharesessionscount` | gauge | | cached share sessions | |
| `kafka_server_sharesessioncache_sharepartitionscount` | gauge | | cached share partitions | |
| `kafka_server_sharesessioncache_sharesessionevictions_total` | counter | | session evictions | |

---

## 11. OS-метрики node_exporter

`node_exporter` стоит на хостах отдельно. Нужен, чтобы отличить «Kafka пишет много» от «диск умер».

| Prometheus | Что делает | Зачем |
| --- | --- | --- |
| `node_disk_io_time_seconds_total` | время занятости диска | util ≈ `rate(...[5m])`; ~1.0 = диск забит |
| `node_disk_read_bytes_total` | bytes read устройства | сравнить с Kafka `linux_disk_read_bytes` |
| `node_disk_written_bytes_total` | bytes written устройства | сравнить с Kafka write |
| `node_disk_reads_completed_total` / `node_disk_writes_completed_total` | IOPS | мелкий random I/O |
| `node_disk_read_time_seconds_total` / `node_disk_write_time_seconds_total` | время I/O | await = time/completed |
| `node_cpu_seconds_total{mode="iowait"}` | CPU iowait | процессы ждут диск |
| `node_filesystem_avail_bytes` | свободно на FS `log.dirs` | < 10–15% — риск offline dir |
| `node_memory_Cached_bytes` | page cache | consume из кэша |
| `node_memory_Dirty_bytes` | dirty pages | flush не успевает |
| `node_network_receive_bytes_total` / `node_network_transmit_bytes_total` | NIC | сравнить с Kafka bytes in/out |

---

## 12. Consumer lag: kafka_exporter

JMX брокера lag consumer group не отдаёт. Для lag использовать `kafka_exporter`. Имена ниже — стандартный `danielqsj/kafka_exporter`. Если в Prometheus другие имена, сначала `count({__name__=~"kafka_consumergroup_.*"})`.

| Prometheus | Type | Labels | Что делает | Зачем | Норма / сигнал |
| --- | --- | --- | --- | --- | --- |
| `kafka_consumergroup_lag` | gauge | `consumergroup`, `topic`, `partition` | lag партиции: newest offset − committed offset | consumer не успевает | устойчивый рост |
| `kafka_consumergroup_lag_sum` | gauge | `consumergroup`, `topic` | сумма lag по топику | основной lag-сигнал группы | рост при живых members |
| `kafka_consumergroup_current_offset` | gauge | `consumergroup`, `topic`, `partition` | committed offset группы | | `-1` = offset не коммитили |
| `kafka_consumergroup_current_offset_sum` | gauge | `consumergroup`, `topic` | сумма committed offsets | | |
| `kafka_consumergroup_members` | gauge | `consumergroup` | число members | группа пустая / rebalance | `0` при lag > 0 = никто не читает |
| `kafka_topic_partition_current_offset` | gauge | `topic`, `partition` | log end offset | producer пишет | |
| `kafka_topic_partition_oldest_offset` | gauge | `topic`, `partition` | log start offset | retention | |
| `kafka_topic_partitions` | gauge | `topic` | число партиций топика | | |
| `kafka_brokers` | gauge | | число брокеров, которое видит exporter | exporter достучался до кластера | меньше ожидаемого |

Lag — gauge в сообщениях, не во времени. Сам по себе lag=100000 ничего не значит: смотреть скорость роста и produce rate.

```promql
sum by (consumergroup, topic) (kafka_consumergroup_lag_sum)
delta(kafka_consumergroup_lag_sum[15m])
kafka_consumergroup_members
```

Как читать вместе с брокером:

- lag растёт, `members=0` → consumers лежат или группа empty;
- lag растёт, members есть, broker healthy, handler idle нормальный → узкое место в consumer app / processing;
- lag растёт вместе с failed fetch / under min ISR / offline partitions → сначала чинить брокер;
- lag скачет вместе с `consumer_group_rebalance_rate` → rebalance storm, не «медленный диск»;
- `current_offset=-1` → группа топик не коммитила, lag может быть бессмысленным.

`kafka_consumergroupzookeeper_lag_zookeeper` для Kafka 4.3 не использовать: ZooKeeper нет.

---

## 13. Чего в стеке нет

Не делать вывод, что «всё хорошо», если этих series нет:

- per-replica `FetcherLagMetrics`;
- quotas per user/client-id;
- RequestMetrics per API version;
- producer/consumer client metrics самого приложения;
- ZooKeeper;
- Kafka 4.4 page-cache I/O metrics (`rchar`/`wchar`/`syscr`/`syscw`).
- На живом `apache/kafka:4.3.0` не зарегистрированы, хотя Kafka docs их ещё упоминают: `EventQueueSize`, `LeaderElectionRateAndTimeMs`, `TopicsToDeleteCount`, `remainingLogsToRecover`. Отсутствие series ≠ ноль.

---

## 14. Сценарии для ИИ

### Кластер недоступен / часть данных offline

Смотреть по порядку:

1. `up == 0`
2. `sum(activecontrollercount) != 1`
3. `offlinepartitionscount > 0`
4. `fencedbrokercount` / `activebrokercount`
5. `offlinelogdirectorycount > 0`
6. `raft current_leader == -1` или разные leaders

### Produce тормозит или падает

1. `rate(failedproducerequests_total)`
2. `errors_total{request="Produce",error!="NONE"}`
3. `underminisrpartitioncount`
4. Produce `totaltimems` p99 + breakdown queue/local/remote
5. handler idle, request queue
6. disk write rate, flush p99, node disk util

`NOT_ENOUGH_REPLICAS` / under min ISR — availability.  
Высокий `remotetimems` — follower.  
Высокий `localtimems` — local disk/CPU.

### Under-replicated / ISR shrink

1. `underreplicatedpartitions`, `maxlag`
2. `up` других брокеров
3. GC time на lagging broker
4. disk util / offline dirs на lagging broker
5. replication bytes

Краткий URP во время restart допустим. URP > 5 минут — инцидент.

### Диск

1. `offlinelogdirectorycount`
2. filesystem avail
3. Kafka read/write bytes
4. flush p99, produce localtime
5. retention percent, если partition scrape включён

### Controller / metadata

1. active controller count
2. raft epoch/leader
3. controller idle, event queue
4. broker metadata lag
5. metadata error counts

### Rebalance storm

1. `consumer_group_rebalance_rate`
2. groups in `assigning`/`reconciling`/`preparingrebalance`
3. coordinator idle / event queue
4. нет ли broker restart / GC / session timeout pattern

### Consumer lag растёт

1. `kafka_consumergroup_lag_sum` и `delta(...[15m])`
2. `kafka_consumergroup_members`
3. `kafka_server_group_coordinator_metrics_consumer_group_rebalance_rate` и group state
4. broker health: URP, under min ISR, failed fetch, handler idle
5. если брокер здоров — lag это проблема consumers, не Kafka disk

### Рестарт

`jvm_uptime_ms` упал → дальше смотреть URP, controller elections, offline partitions. `remainingLogsToRecover` в документации Kafka есть, на живом `apache/kafka:4.3.0` MBean не появился.

---

## 15. Имена: JMX → Prometheus

| JMX | Prometheus |
| --- | --- |
| `kafka.controller:type=KafkaController,name=ActiveControllerCount` | `kafka_controller_kafkacontroller_activecontrollercount` |
| `kafka.server:type=ReplicaManager,name=UnderReplicatedPartitions` | `kafka_server_replicamanager_underreplicatedpartitions` |
| `kafka.server:type=BrokerTopicMetrics,name=BytesInPerSec` Count | `kafka_server_brokertopicmetrics_bytesin_total` |
| `kafka.server:type=KafkaRequestHandlerPool,name=RequestHandlerAvgIdlePercent` MeanRate | `kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent` |
| `kafka.network:type=RequestMetrics,name=TotalTimeMs,request=Produce` 99thPercentile | `kafka_network_requestmetrics_totaltimems{request="Produce",quantile="0.99"}` |
| `kafka.server:type=raft-metrics` attr `current-leader` | `kafka_server_raft_metrics_current_leader` |
| `kafka.server:type=broker-metadata-metrics` attr `last-applied-record-lag-ms` | `kafka_server_broker_metadata_metrics_last_applied_record_lag_ms` |
| `kafka.server:type=KafkaServer,name=linux-disk-write-bytes` | `kafka_server_kafkaserver_linux_disk_write_bytes` |
| `kafka.server:type=group-coordinator-metrics` attr `consumer-group-count` tag `state=Stable` | `kafka_server_group_coordinator_metrics_consumer_group_count{state="stable"}` |
| `kafka.coordinator.group:type=GroupMetadataManager,name=NumGroups` | `kafka_coordinator_group_groupmetadatamanager_numgroups` |
| `kafka.log:type=Log,name=RetentionSizeInPercent,topic=t,partition=0` | `kafka_log_log_retentionsizeinpercent{topic="t",partition="0"}` |

Дефисы JMX становятся `_`. Регистр снимается.