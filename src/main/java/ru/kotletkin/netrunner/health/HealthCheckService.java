package ru.kotletkin.netrunner.health;

import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Пример проверки health других сервисов через {@link RestClient}.
 *
 * <pre>{@code
 * // Суть вызова:
 * ResponseEntity<String> response = restClient.get()
 *         .uri("http://orders:8080/actuator/health")
 *         .retrieve()
 *         .toEntity(String.class);
 * // 2xx + body {"status":"UP"} → сервис жив
 * }</pre>
 */
@Service
public class HealthCheckService {

    private final RestClient restClient;
    private final Map<String, HealthCheckProperties.Service> servicesByName;

    public HealthCheckService(RestClient healthRestClient, HealthCheckProperties properties) {
        this.restClient = healthRestClient;

        Map<String, HealthCheckProperties.Service> map = new LinkedHashMap<>();
        for (HealthCheckProperties.Service service : properties.getServices()) {
            if (!StringUtils.hasText(service.getName()) || !StringUtils.hasText(service.getUrl())) {
                throw new IllegalStateException("netrunner.health.services[] requires name and url");
            }
            if (map.put(service.getName(), service) != null) {
                throw new IllegalStateException("Duplicate health service name: " + service.getName());
            }
        }
        this.servicesByName = Map.copyOf(map);
    }

    public List<Map<String, String>> listServices() {
        return servicesByName.values().stream()
                .map(s -> Map.of("name", s.getName(), "url", s.getUrl()))
                .toList();
    }

    public Map<String, Object> check(String name) {
        HealthCheckProperties.Service service = servicesByName.get(name);
        if (service == null) {
            throw new IllegalArgumentException(
                    "Unknown service '%s'. Known: %s".formatted(name, servicesByName.keySet()));
        }
        return checkUrl(service.getName(), service.getUrl());
    }

    public Map<String, Object> checkUrl(String name, String url) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("url", url);
        long started = System.nanoTime();
        try {
            ResponseEntity<String> response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .toEntity(String.class);

            result.put("ok", response.getStatusCode().is2xxSuccessful());
            result.put("httpStatus", response.getStatusCode().value());
            result.put("body", response.getBody());
        } catch (RestClientException e) {
            result.put("ok", false);
            result.put("error", e.getMessage());
        }
        result.put("latencyMs", (System.nanoTime() - started) / 1_000_000);
        return result;
    }

    public List<Map<String, Object>> checkAll() {
        return servicesByName.keySet().stream()
                .map(this::check)
                .toList();
    }
}
