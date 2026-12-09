package ru.kotletkin.netrunner.health;

import jakarta.validation.Valid;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.boot.context.properties.bind.Name;

import java.time.Duration;
import java.util.List;


@ConfigurationProperties(prefix = "netrunner.health")
public record HealthCheckProperties(
        @DefaultValue("3s") Duration timeout,
        @Name("services") @Valid List<ServiceUnderHealthCheck> serviceUnderHealthChecks
) {
}
