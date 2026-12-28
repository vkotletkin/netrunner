Партиция «в порядке» со стороны Kafka, если у неё есть лидер, реплики в ISR, offsets двигаются и **чужой консьюмер может
прочитать сообщения с того offset, на котором стоит ClickHouse**. Это проверяется отдельно от ClickHouse.

Подставьте свои `bootstrap`, топик и номер проблемной партиции. Ниже партиция `3`.

**1. Есть ли лидер и живые реплики**

```bash
kafka-topics.sh --bootstrap-server <broker>:9092 \
  --describe --topic <topic>
```

У здоровой партиции будет примерно так:

```text
Topic: events  Partition: 3  Leader: 2  Replicas: 2,1,3  Isr: 2,1,3
```

Плохие признаки:

- `Leader: none` — партиция offline, читать нельзя;
- `Isr` короче `Replicas` — реплики отстают;
- партиция попала в `--unavailable-partitions` или `--under-min-isr-partitions`.

Дополнительно:

```bash
kafka-topics.sh --bootstrap-server <broker>:9092 \
  --describe --topic <topic> --unavailable-partitions

kafka-topics.sh --bootstrap-server <broker>:9092 \
  --describe --topic <topic> --under-replicated-partitions

kafka-topics.sh --bootstrap-server <broker>:9092 \
  --describe --topic <topic> --under-min-isr-partitions
```

Если эти три команды пустые, кластер считает партицию доступной.

**2. Есть ли в партиции сообщения и растёт ли лог**

```bash
kafka-get-offsets.sh --bootstrap-server <broker>:9092 \
  --topic <topic> --partitions 3 --time earliest

kafka-get-offsets.sh --bootstrap-server <broker>:9092 \
  --topic <topic> --partitions 3 --time latest
```

Запустите `latest` дважды с паузой. Если продюсер пишет в эту партицию, `latest` должен расти. Если `latest` стоит, а в
другие партиции пишут — либо в эту партицию ничего не попадает, либо high watermark не двигается.

Сравните с остальными партициями того же топика: у здоровой партиции `earliest` и `latest` выглядят так же осмысленно,
как у соседних.

**3. Главная проверка: партицию реально можно прочитать**

Читайте **без** группы ClickHouse. Иначе можно устроить rebalance и отобрать партиции у ClickHouse.

Сначала возьмите offset, на котором застрял ClickHouse:

```bash
kafka-consumer-groups.sh --bootstrap-server <broker>:9092 \
  --describe --group <clickhouse_group>
```

Потом прочитайте несколько сообщений именно с этой партиции и этого offset:

```bash
kafka-console-consumer.sh --bootstrap-server <broker>:9092 \
  --topic <topic> \
  --partition 3 \
  --offset <CURRENT-OFFSET_из_describe> \
  --max-messages 5 \
  --timeout-ms 15000 \
  --property print.partition=true \
  --property print.offset=true \
  --property print.timestamp=true \
  --property print.key=true
```

Как читать результат:

- сообщения пришли — брокер партицию отдаёт, данные на этом offset читаются;
- ошибка `Offset out of range` — committed offset ClickHouse уже вне лога, обычно из‑за retention;
- таймаут и пустой вывод, а `latest` больше `CURRENT-OFFSET` — консьюмер до сообщений не дотягивается: нет лидера,
  watermark стоит, сеть до лидера этой партиции;
- сообщения пришли, но payload битый/не тот формат — Kafka партицию отдаёт, ломается уже разбор в ClickHouse.

Если `CURRENT-OFFSET` уже удалён retention’ом, читайте с начала доступного лога:

```bash
kafka-console-consumer.sh --bootstrap-server <broker>:9092 \
  --topic <topic> --partition 3 --offset earliest \
  --max-messages 5 --timeout-ms 15000
```

**4. Отделить «партиция жива» от «ClickHouse её читает»**

```bash
kafka-consumer-groups.sh --bootstrap-server <broker>:9092 \
  --describe --group <clickhouse_group>
```

Смотрите только группу ClickHouse:

| Что видно                                                | Вывод                                                    |
|----------------------------------------------------------|----------------------------------------------------------|
| У партиции есть `CONSUMER-ID`, `CURRENT-OFFSET` растёт   | ClickHouse партицию читает                               |
| `CONSUMER-ID` есть, `CURRENT-OFFSET` стоит, `LAG` растёт | Партиция назначена, но ClickHouse offset не двигает      |
| `CONSUMER-ID` пустой                                     | Этой партиции сейчас никто из группы не читает           |
| У других групп по этой партиции lag маленький            | Партицию в принципе читают, проблема в группе ClickHouse |

**5. Если консольный консьюмер тоже не читает**

Тогда уже смотреть брокер-лидер этой партиции: диск, `CorruptRecordException`, обрезка лога. Это проверка для тех, у
кого есть доступ к диску брокера:

```bash
kafka-dump-log.sh \
  --files /var/lib/kafka/data/<topic>-3/<segment>.log \
  --deep-iteration
```

В дампе у батчей должно быть `isvalid: true`. `isvalid: false` значит повреждённый лог.

Для вашего спора достаточно пунктов 1–4. Если `--describe` топика показывает лидера и ISR, консольный консьюмер читает
сообщения с offset ClickHouse, а у группы ClickHouse на этой партиции `CURRENT-OFFSET` не двигается — партиция в Kafka
корректна, застревает чтение на стороне ClickHouse.

Если пришлёте вывод `--describe` топика и `--describe` группы ClickHouse, можно сразу сказать, на каком из этих шагов
всё ломается.