package ru.kotletkin.netrunner.health;

public record HealthCheckResult(
        String name,
        String url,
        boolean ok,
        Integer httpStatus,
        String body,
        String error,
        long latencyMs
) {
}
