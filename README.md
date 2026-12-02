# netrunner

Spring Boot MCP-сервер для своих тулов (OpenCode и др.). Инфра-админку удобно подключать **отдельными** готовыми MCP — ниже популярные варианты.

## Внешние MCP для администрирования

### PostgreSQL
- [crystaldba/postgres-mcp](https://github.com/crystaldba/postgres-mcp) — Postgres MCP Pro: схема, SQL, EXPLAIN, health, slow queries; лучше с `--access-mode=restricted` + read-only роль
- [Supabase MCP](https://mcp.supabase.com) — если база в Supabase (hosted)
- [Neon MCP](https://mcp.neon.tech) — если база в Neon (hosted)
- ~~`@modelcontextprotocol/server-postgres`~~ — archived, не использовать

### ClickHouse
- [ClickHouse/mcp-clickhouse](https://github.com/ClickHouse/mcp-clickhouse) — официальный: `list_databases`, `list_tables`, `run_query`; write выключен по умолчанию
- [Доки: setup MCP](https://clickhouse.com/docs/guides/use-cases/ai-ml/MCP/claude-desktop)

### RabbitMQ
- [amazon-mq/mcp-server-rabbitmq](https://github.com/amazon-mq/mcp-server-rabbitmq) — очереди/exchanges/bindings, health, multi-broker; мутации за `--allow-mutative-tools`

### Kubernetes (namespaces / ресурсы)
- [manusa/kubernetes-mcp-server](https://github.com/manusa/kubernetes-mcp-server) — CRUD ресурсов, pods/logs/events, read-only / non-destructive режимы
- [flux159/mcp-server-kubernetes](https://github.com/Flux159/mcp-server-kubernetes) — pods, deployments, services
- [strowk/mcp-k8s-go](https://github.com/strowk/mcp-k8s-go) — browse pods/logs/events/namespaces
- [yanmxa/multicluster-mcp-server](https://github.com/yanmxa/multicluster-mcp-server) — несколько кластеров

### Метрики / observability (вместо SSH/htop)
- [prometheus/prometheus-mcp](https://github.com/prometheus/prometheus-mcp) — PromQL, targets, alerts
- [pab1it0/prometheus-mcp-server](https://github.com/pab1it0/prometheus-mcp-server) — альтернатива под Prometheus
- [signoz/signoz-mcp-server](https://github.com/signoz/signoz-mcp-server) — SigNoz: метрики, трейсы, логи через MCP

## Безопасность

- Отдельный read-only пользователь / ServiceAccount, не admin.
- Для K8s/Rabbit — read-only флаги сервера + RBAC.
- Готовые MCP лучше держать в OpenCode рядом; в netrunner — только узкие доменные тулы.
