#!/usr/bin/env python3
"""Generate Grafana 13 classic dashboard JSON for Kafka 4.3 JMX metrics.

Uses a datasource template variable (${datasource}) instead of ${DS_PROMETHEUS}.
Classic schemaVersion 42 is still provisioned by Grafana 13.4 file providers.
"""

from __future__ import annotations

import json
from pathlib import Path

DS = {"type": "prometheus", "uid": "${datasource}"}
OUT = Path(__file__).resolve().parents[1] / "grafana" / "dashboards" / "kafka-4.3.json"

JOB = 'job=~"$job"'
INST = 'instance=~"$instance"'
TOPIC = 'topic=~"$topic"'
SEL = f"{JOB},{INST}"
SEL_TOPIC = f"{SEL},{TOPIC}"


def target(expr: str, legend: str, ref: str = "A", instant: bool = False) -> dict:
    t = {
        "datasource": DS,
        "editorMode": "code",
        "expr": expr,
        "legendFormat": legend,
        "range": not instant,
        "instant": instant,
        "refId": ref,
    }
    return t


def grid(x: int, y: int, w: int, h: int) -> dict:
    return {"h": h, "w": w, "x": x, "y": y}


def stat(pid: int, title: str, expr: str, x: int, y: int, w: int = 4, h: int = 4,
         unit: str = "short", thresholds: list | None = None, decimals: int | None = None) -> dict:
    steps = thresholds or [
        {"color": "green", "value": None},
    ]
    defaults = {
        "unit": unit,
        "thresholds": {"mode": "absolute", "steps": steps},
        "color": {"mode": "thresholds"},
        "mappings": [],
    }
    if decimals is not None:
        defaults["decimals"] = decimals
    return {
        "id": pid,
        "type": "stat",
        "title": title,
        "datasource": DS,
        "gridPos": grid(x, y, w, h),
        "fieldConfig": {"defaults": defaults, "overrides": []},
        "options": {
            "reduceOptions": {"calcs": ["lastNotNull"], "fields": "", "values": False},
            "orientation": "auto",
            "textMode": "auto",
            "colorMode": "value",
            "graphMode": "none",
            "justifyMode": "auto",
        },
        "targets": [target(expr, title, instant=True)],
    }


def timeseries(pid: int, title: str, targets: list, x: int, y: int, w: int = 12, h: int = 8,
               unit: str = "short", min_val: float | None = None, max_val: float | None = None) -> dict:
    defaults = {
        "unit": unit,
        "custom": {
            "drawStyle": "line",
            "lineInterpolation": "smooth",
            "lineWidth": 1,
            "fillOpacity": 12,
            "gradientMode": "opacity",
            "showPoints": "never",
            "spanNulls": False,
            "axisPlacement": "auto",
        },
        "color": {"mode": "palette-classic"},
        "thresholds": {"mode": "absolute", "steps": [{"color": "green", "value": None}]},
    }
    if min_val is not None:
        defaults["min"] = min_val
    if max_val is not None:
        defaults["max"] = max_val
    return {
        "id": pid,
        "type": "timeseries",
        "title": title,
        "datasource": DS,
        "gridPos": grid(x, y, w, h),
        "fieldConfig": {"defaults": defaults, "overrides": []},
        "options": {
            "legend": {"displayMode": "list", "placement": "bottom", "showLegend": True, "calcs": []},
            "tooltip": {"mode": "multi", "sort": "desc"},
        },
        "targets": targets,
    }


def row(pid: int, title: str, y: int) -> dict:
    return {
        "id": pid,
        "type": "row",
        "title": title,
        "collapsed": False,
        "gridPos": grid(0, y, 24, 1),
        "panels": [],
    }


def dashboard() -> dict:
    panels = []
    y = 0

    panels.append(row(1, "Cluster health", y))
    y += 1
    panels.extend([
        stat(10, "Active controllers",
             f"sum(kafka_controller_kafkacontroller_activecontrollercount{{{SEL}}})",
             0, y, thresholds=[
                 {"color": "red", "value": None},
                 {"color": "green", "value": 1},
                 {"color": "red", "value": 2},
             ]),
        stat(11, "Active brokers",
             f"max(kafka_controller_kafkacontroller_activebrokercount{{{SEL}}})",
             4, y),
        stat(12, "Fenced brokers",
             f"max(kafka_controller_kafkacontroller_fencedbrokercount{{{SEL}}})",
             8, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "red", "value": 1},
             ]),
        stat(13, "Offline partitions",
             f"max(kafka_controller_kafkacontroller_offlinepartitionscount{{{SEL}}})",
             12, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "red", "value": 1},
             ]),
        stat(14, "Under-replicated",
             f"sum(kafka_server_replicamanager_underreplicatedpartitions{{{SEL}}})",
             16, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "orange", "value": 1},
             ]),
        stat(15, "Under min ISR",
             f"sum(kafka_server_replicamanager_underminisrpartitioncount{{{SEL}}})",
             20, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "red", "value": 1},
             ]),
    ])
    y += 4
    panels.extend([
        stat(16, "Offline log dirs",
             f"sum(kafka_log_logmanager_offlinelogdirectorycount{{{SEL}}})",
             0, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "red", "value": 1},
             ]),
        stat(17, "Unclean elections / 15m",
             f"sum(increase(kafka_controller_controllerstats_uncleanleaderelections_total{{{SEL}}}[15m]))",
             4, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "red", "value": 1},
             ]),
        stat(18, "Preferred replica imbalance",
             f"max(kafka_controller_kafkacontroller_preferredreplicaimbalancecount{{{SEL}}})",
             8, y, thresholds=[
                 {"color": "green", "value": None},
                 {"color": "orange", "value": 1},
             ]),
        stat(19, "Global partitions",
             f"max(kafka_controller_kafkacontroller_globalpartitioncount{{{SEL}}})",
             12, y),
        stat(20, "Request handler idle",
             f"min(kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent{{{SEL}}})",
             16, y, unit="percentunit", decimals=2, thresholds=[
                 {"color": "red", "value": None},
                 {"color": "orange", "value": 0.3},
                 {"color": "green", "value": 0.5},
             ]),
        stat(21, "Network processor idle",
             f"min(kafka_network_socketserver_networkprocessoravgidle_percent{{{SEL}}})",
             20, y, unit="percentunit", decimals=2, thresholds=[
                 {"color": "red", "value": None},
                 {"color": "orange", "value": 0.3},
                 {"color": "green", "value": 0.5},
             ]),
    ])
    y += 4

    panels.append(row(2, "Throughput", y))
    y += 1
    panels.extend([
        timeseries(30, "Messages in / sec", [
            target(f"sum by (instance) (rate(kafka_server_brokertopicmetrics_messagesin_total{{{SEL_TOPIC}}}[$__rate_interval]))",
                   "{{instance}}"),
        ], 0, y, unit="ops"),
        timeseries(31, "Bytes in / out / sec", [
            target(f"sum(rate(kafka_server_brokertopicmetrics_bytesin_total{{{SEL_TOPIC}}}[$__rate_interval]))",
                   "bytes in", "A"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_bytesout_total{{{SEL_TOPIC}}}[$__rate_interval]))",
                   "bytes out", "B"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_replicationbytesin_total{{{SEL}}}[$__rate_interval]))",
                   "replication in", "C"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_replicationbytesout_total{{{SEL}}}[$__rate_interval]))",
                   "replication out", "D"),
        ], 12, y, unit="Bps"),
    ])
    y += 8
    panels.extend([
        timeseries(32, "Produce / fetch requests / sec", [
            target(f"sum(rate(kafka_server_brokertopicmetrics_totalproducerequests_total{{{SEL_TOPIC}}}[$__rate_interval]))",
                   "produce", "A"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_totalfetchrequests_total{{{SEL_TOPIC}}}[$__rate_interval]))",
                   "fetch", "B"),
        ], 0, y, unit="reqps"),
        timeseries(33, "Failed produce / fetch / rejected bytes", [
            target(f"sum(rate(kafka_server_brokertopicmetrics_failedproducerequests_total{{{SEL}}}[$__rate_interval]))",
                   "failed produce", "A"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_failedfetchrequests_total{{{SEL}}}[$__rate_interval]))",
                   "failed fetch", "B"),
            target(f"sum(rate(kafka_server_brokertopicmetrics_bytesrejected_total{{{SEL}}}[$__rate_interval]))",
                   "bytes rejected", "C"),
        ], 12, y, unit="ops"),
    ])
    y += 8
    panels.append(
        timeseries(34, "Top topics by bytes in", [
            target(
                f"topk(10, sum by (topic) (rate(kafka_server_brokertopicmetrics_bytesin_total{{{SEL_TOPIC}}}[$__rate_interval])))",
                "{{topic}}"),
        ], 0, y, w=24, unit="Bps")
    )
    y += 8

    panels.append(row(3, "Latency and saturation", y))
    y += 1
    panels.extend([
        timeseries(40, "Produce TotalTimeMs p99", [
            target(
                f"max by (instance) (kafka_network_requestmetrics_totaltimems{{{SEL},request=\"Produce\",quantile=\"0.99\"}})",
                "{{instance}}"),
        ], 0, y, unit="ms"),
        timeseries(41, "FetchConsumer TotalTimeMs p99", [
            target(
                f"max by (instance) (kafka_network_requestmetrics_totaltimems{{{SEL},request=\"FetchConsumer\",quantile=\"0.99\"}})",
                "{{instance}}"),
        ], 12, y, unit="ms"),
    ])
    y += 8
    panels.extend([
        timeseries(42, "Produce time breakdown p99", [
            target(f"max(kafka_network_requestmetrics_requestqueuetimems{{{SEL},request=\"Produce\",quantile=\"0.99\"}})",
                   "queue", "A"),
            target(f"max(kafka_network_requestmetrics_localtimems{{{SEL},request=\"Produce\",quantile=\"0.99\"}})",
                   "local", "B"),
            target(f"max(kafka_network_requestmetrics_remotetimems{{{SEL},request=\"Produce\",quantile=\"0.99\"}})",
                   "remote (acks)", "C"),
            target(f"max(kafka_network_requestmetrics_responsesendtimems{{{SEL},request=\"Produce\",quantile=\"0.99\"}})",
                   "response send", "D"),
        ], 0, y, unit="ms"),
        timeseries(43, "Idle ratios", [
            target(f"kafka_server_kafkarequesthandlerpool_requesthandleravgidle_percent{{{SEL}}}",
                   "handler {{instance}}", "A"),
            target(f"kafka_network_socketserver_networkprocessoravgidle_percent{{{SEL}}}",
                   "network {{instance}}", "B"),
            target(f"kafka_controller_controllereventmanager_avgidleratio{{{SEL}}}",
                   "controller {{instance}}", "C"),
            target(f"kafka_server_metadataloader_avgidleratio{{{SEL}}}",
                   "metadata loader {{instance}}", "D"),
        ], 12, y, unit="percentunit", min_val=0, max_val=1),
    ])
    y += 8
    panels.extend([
        timeseries(44, "Request queue / purgatory", [
            target(f"kafka_network_requestchannel_requestqueuesize{{{SEL}}}", "request queue {{instance}}", "A"),
            target(f"kafka_server_delayedoperationpurgatory_purgatorysize{{{SEL},delayedoperation=\"Produce\"}}",
                   "produce purgatory {{instance}}", "B"),
            target(f"kafka_server_delayedoperationpurgatory_purgatorysize{{{SEL},delayedoperation=\"Fetch\"}}",
                   "fetch purgatory {{instance}}", "C"),
        ], 0, y),
        timeseries(45, "Request errors / sec (excluding NONE)", [
            target(
                f"sum by (request, error) (rate(kafka_network_requestmetrics_errors_total{{{SEL},error!=\"NONE\"}}[$__rate_interval]))",
                "{{request}} {{error}}"),
        ], 12, y, unit="ops"),
    ])
    y += 8

    panels.append(row(4, "KRaft", y))
    y += 1
    panels.extend([
        timeseries(50, "Raft leader / epoch", [
            target(f"kafka_server_raft_metrics_current_leader{{{SEL}}}", "leader {{instance}}", "A"),
            target(f"kafka_server_raft_metrics_current_epoch{{{SEL}}}", "epoch {{instance}}", "B"),
        ], 0, y),
        timeseries(51, "Raft commit latency avg / max", [
            target(f"kafka_server_raft_metrics_commit_latency_avg{{{SEL}}}", "avg {{instance}}", "A"),
            target(f"kafka_server_raft_metrics_commit_latency_max{{{SEL}}}", "max {{instance}}", "B"),
        ], 12, y, unit="ms"),
    ])
    y += 8
    panels.extend([
        timeseries(52, "Metadata apply lag", [
            target(f"kafka_server_broker_metadata_metrics_last_applied_record_lag_ms{{{SEL}}}",
                   "broker {{instance}}", "A"),
            target(f"kafka_controller_kafkacontroller_lastappliedrecordlagms{{{SEL}}}",
                   "controller {{instance}}", "B"),
        ], 0, y, unit="ms"),
        timeseries(53, "Controller event queue", [
            target(f"kafka_controller_kafkacontroller_eventqueueoperationsstartedcount{{{SEL}}}",
                   "ops started {{instance}}", "A"),
            target(f"kafka_controller_controllereventmanager_eventqueuetimems{{{SEL},quantile=\"0.99\"}}",
                   "queue time p99 {{instance}}", "B"),
        ], 12, y),
    ])
    y += 8

    panels.append(row(5, "Replication and storage", y))
    y += 1
    panels.extend([
        timeseries(60, "ISR shrinks / expands / sec", [
            target(f"sum by (instance) (rate(kafka_server_replicamanager_isrshrinks_total{{{SEL}}}[$__rate_interval]))",
                   "shrink {{instance}}", "A"),
            target(f"sum by (instance) (rate(kafka_server_replicamanager_isrexpands_total{{{SEL}}}[$__rate_interval]))",
                   "expand {{instance}}", "B"),
        ], 0, y, unit="ops"),
        timeseries(61, "Replica max lag / reassignment", [
            target(f"max by (instance) (kafka_server_replicafetchermanager_maxlag{{{SEL}}})",
                   "max lag {{instance}}", "A"),
            target(f"kafka_server_replicamanager_reassigningpartitions{{{SEL}}}",
                   "reassigning {{instance}}", "B"),
        ], 12, y),
    ])
    y += 8
    panels.extend([
        timeseries(62, "Leaders / partitions per broker", [
            target(f"kafka_server_replicamanager_leadercount{{{SEL}}}", "leaders {{instance}}", "A"),
            target(f"kafka_server_replicamanager_partitioncount{{{SEL}}}", "partitions {{instance}}", "B"),
        ], 0, y),
        timeseries(63, "Log flush p99 / offline dirs", [
            target(f"kafka_log_logflushstats_logflushrateandtimems{{{SEL},quantile=\"0.99\"}}",
                   "flush p99 {{instance}}", "A"),
            target(f"kafka_log_logmanager_offlinelogdirectorycount{{{SEL}}}",
                   "offline dirs {{instance}}", "B"),
        ], 12, y, unit="ms"),
    ])
    y += 8

    panels.append(row(6, "Consumer groups", y))
    y += 1
    panels.extend([
        timeseries(70, "Consumer groups by state", [
            target(f"sum by (state) (kafka_server_group_coordinator_metrics_consumer_group_count{{{SEL}}})",
                   "{{state}}"),
        ], 0, y),
        timeseries(71, "Group rebalance rate / coordinator idle", [
            target(f"sum(kafka_server_group_coordinator_metrics_consumer_group_rebalance_rate{{{SEL}}})",
                   "consumer rebalance/s", "A"),
            target(f"min(kafka_server_group_coordinator_metrics_thread_idle_ratio_avg{{{SEL}}})",
                   "coordinator idle", "B"),
        ], 12, y),
    ])
    y += 8

    panels.append(row(7, "JVM", y))
    y += 1
    panels.extend([
        timeseries(80, "Heap used / max", [
            target(f"jvm_heap_memory_used_bytes{{{SEL}}}", "used {{instance}}", "A"),
            target(f"jvm_heap_memory_max_bytes{{{SEL}}}", "max {{instance}}", "B"),
        ], 0, y, unit="bytes"),
        timeseries(81, "GC time / process CPU", [
            target(f"sum by (instance) (rate(jvm_gc_collection_time_ms_total{{{SEL}}}[$__rate_interval]))",
                   "GC ms/s {{instance}}", "A"),
            target(f"jvm_process_cpu_load{{{SEL}}}", "CPU {{instance}}", "B"),
        ], 12, y),
    ])
    y += 8
    panels.append(
        timeseries(82, "Open file descriptors", [
            target(f"jvm_open_file_descriptors{{{SEL}}}", "open {{instance}}", "A"),
            target(f"jvm_max_file_descriptors{{{SEL}}}", "max {{instance}}", "B"),
        ], 0, y, w=24)
    )

    return {
        "annotations": {
            "list": [
                {
                    "builtIn": 1,
                    "datasource": {"type": "grafana", "uid": "-- Grafana --"},
                    "enable": True,
                    "hide": True,
                    "iconColor": "rgba(0, 211, 255, 1)",
                    "name": "Annotations & Alerts",
                    "type": "dashboard",
                }
            ]
        },
        "description": "Apache Kafka 4.3 KRaft broker/controller metrics via Prometheus JMX Exporter 1.7. Grafana 13.4.",
        "editable": True,
        "fiscalYearStartMonth": 0,
        "graphTooltip": 1,
        "id": None,
        "links": [],
        "liveNow": False,
        "panels": panels,
        "refresh": "15s",
        "schemaVersion": 42,
        "tags": ["kafka", "kraft", "jmx", "prometheus"],
        "templating": {
            "list": [
                {
                    "current": {},
                    "hide": 0,
                    "includeAll": False,
                    "label": "Datasource",
                    "name": "datasource",
                    "options": [],
                    "query": "prometheus",
                    "refresh": 1,
                    "regex": "",
                    "type": "datasource",
                },
                {
                    "current": {},
                    "datasource": DS,
                    "definition": "label_values(jvm_uptime_ms, job)",
                    "hide": 0,
                    "includeAll": True,
                    "label": "Job",
                    "multi": True,
                    "name": "job",
                    "options": [],
                    "query": "label_values(jvm_uptime_ms, job)",
                    "refresh": 2,
                    "regex": "",
                    "sort": 1,
                    "type": "query",
                },
                {
                    "current": {},
                    "datasource": DS,
                    "definition": "label_values(jvm_uptime_ms{job=~\"$job\"}, instance)",
                    "hide": 0,
                    "includeAll": True,
                    "label": "Instance",
                    "multi": True,
                    "name": "instance",
                    "options": [],
                    "query": "label_values(jvm_uptime_ms{job=~\"$job\"}, instance)",
                    "refresh": 2,
                    "regex": "",
                    "sort": 1,
                    "type": "query",
                },
                {
                    "current": {},
                    "datasource": DS,
                    "definition": "label_values(kafka_server_brokertopicmetrics_bytesin_total{job=~\"$job\"}, topic)",
                    "hide": 0,
                    "includeAll": True,
                    "allValue": ".+",
                    "label": "Topic",
                    "multi": True,
                    "name": "topic",
                    "options": [],
                    "query": "label_values(kafka_server_brokertopicmetrics_bytesin_total{job=~\"$job\"}, topic)",
                    "refresh": 2,
                    "regex": "",
                    "sort": 1,
                    "type": "query",
                },
            ]
        },
        "time": {"from": "now-1h", "to": "now"},
        "timepicker": {},
        "timezone": "browser",
        "title": "Kafka 4.3 KRaft",
        "uid": "kafka-43-kraft",
        "version": 1,
        "weekStart": "",
    }


def main() -> None:
    OUT.parent.mkdir(parents=True, exist_ok=True)
    data = dashboard()
    text = json.dumps(data, indent=2, ensure_ascii=False) + "\n"
    if "${DS_" in text or "__inputs" in text:
        raise SystemExit("Dashboard must not contain DS_* inputs")
    OUT.write_text(text, encoding="utf-8")
    print(f"Wrote {OUT} ({len(data['panels'])} panels)")


if __name__ == "__main__":
    main()
