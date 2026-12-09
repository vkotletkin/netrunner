package ru.kotletkin.netrunner.health;

import jakarta.validation.constraints.NotBlank;

public record ServiceUnderHealthCheck(
        @NotBlank String name,
        @NotBlank String url,
        @NotBlank String description) {
}
