package ru.kotletkin.netrunner.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Пример MCP-тулов. При старте spring-ai-starter-mcp-server-webmvc
 * сам найдёт @McpTool-методы в Spring-бинах и отдаст их клиенту (OpenCode).
 */
@Service
public class DemoTools {

    @McpTool(
            name = "ping",
            description = "Проверка, что MCP-сервер netrunner жив. Возвращает pong и текущее время UTC."
    )
    public Map<String, String> ping() {
        return Map.of(
                "status", "pong",
                "server", "netrunner",
                "utc", Instant.now().toString()
        );
    }

    @McpTool(
            name = "echo",
            description = "Эхо: возвращает переданный текст как есть. Удобно для проверки аргументов."
    )
    public Map<String, String> echo(
            @McpToolParam(description = "Текст, который нужно вернуть", required = true)
            String message
    ) {
        return Map.of("echo", message);
    }

    @McpTool(
            name = "current_time",
            description = "Возвращает текущее время в указанной IANA-таймзоне (например Europe/Moscow, UTC)."
    )
    public Map<String, String> currentTime(
            @McpToolParam(description = "IANA timezone id, например Europe/Moscow", required = true)
            String timezone
    ) {
        ZoneId zone = ZoneId.of(timezone);
        ZonedDateTime now = ZonedDateTime.now(zone);
        return Map.of(
                "timezone", zone.getId(),
                "iso", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                "human", now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy HH:mm:ss", Locale.ENGLISH))
        );
    }

    @McpTool(
            name = "search_orders",
            description = "Поиск заказов пользователя по фильтрам. Пример аргументов: "
                    + "{\"request\":{\"userId\":42,\"status\":\"PAID\",\"limit\":10}}"
    )
    public List<OrderDto> searchOrders(
            @McpToolParam(description = "Фильтры поиска заказов", required = true)
            SearchOrdersRequest request
    ) {
        int limit = request.limit() == null || request.limit() <= 0 ? 20 : request.limit();

        // Демо-данные: в реальном туле здесь будет запрос в БД / сервис
        List<OrderDto> demo = List.of(
                new OrderDto(1001, request.userId(), "NEW", "1200.00"),
                new OrderDto(1002, request.userId(), "PAID", "3490.50"),
                new OrderDto(1003, request.userId(), "CANCELLED", "500.00"),
                new OrderDto(1004, request.userId(), "PAID", "990.00")
        );

        return demo.stream()
                .filter(order -> request.status() == null || request.status().isBlank()
                        || order.status().equalsIgnoreCase(request.status()))
                .limit(limit)
                .toList();
    }
}
