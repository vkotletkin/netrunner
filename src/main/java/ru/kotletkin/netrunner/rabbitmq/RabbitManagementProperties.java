package ru.kotletkin.netrunner.rabbitmq;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "netrunner.rabbitmq")
public record RabbitManagementProperties(
        @DefaultValue("http://localhost:15672/api") String managementUrl
) {
}
