package ru.kotletkin.netrunner.health;

public record UrlCheck(
        String name,
        String url,
        boolean ok,
        Integer httpStatus,
        String body,
        String error,
        long latencyMs
) {
}
