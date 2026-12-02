package ru.kotletkin.netrunner.mcp;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Входной DTO для тула search_orders — Spring AI развернёт его в JSON Schema для модели.
 */
public record SearchOrdersRequest(
        @Schema(description = "ID пользователя", requiredMode = Schema.RequiredMode.REQUIRED)
        long userId,

        @Schema(description = "Статус заказа: NEW, PAID, CANCELLED. Если не указан — все статусы",
                requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        String status,

        @Schema(description = "Максимальное число записей (по умолчанию 20)",
                requiredMode = Schema.RequiredMode.NOT_REQUIRED)
        Integer limit
) {
}
