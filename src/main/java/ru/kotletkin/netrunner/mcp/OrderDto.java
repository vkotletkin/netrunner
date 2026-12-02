package ru.kotletkin.netrunner.mcp;

/**
 * Выходной DTO заказа — сериализуется в JSON в ответе MCP-тула.
 */
public record OrderDto(
        long id,
        long userId,
        String status,
        String total
) {
}
