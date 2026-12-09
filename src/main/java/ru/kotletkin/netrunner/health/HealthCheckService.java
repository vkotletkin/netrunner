package ru.kotletkin.netrunner.health;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class HealthCheckService {

    private final RestClient restClient;
    private final Map<String, HealthTarget> healthTargets;

    // Last initialization in services list is more important
    public HealthCheckService(RestClient healthRestClient, HealthCheckProperties properties) {
        this.restClient = healthRestClient;
        this.healthTargets = Collections.unmodifiableMap(
                properties.healthTargets().stream().distinct()
                        .collect(Collectors.toMap(
                                HealthTarget::name,
                                Function.identity(),
                                (_, replacement) -> replacement,
                                LinkedHashMap::new
                        ))
        );
    }

    private static long elapsedMs(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    public Collection<HealthTarget> getAllServiceUnderHealthChecks() {
        return healthTargets.values();
    }

    public HealthCheckResult checkServiceByName(String name) {
        HealthTarget healthTarget = healthTargets.get(name);
        if (healthTarget == null) {
            throw new IllegalArgumentException(String.format("Service under health check with name '%s' does not exist", name));
        }
        return checkUrl(healthTarget.name(), healthTarget.url());
    }

    public List<HealthCheckResult> checkAllServices() {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<HealthCheckResult>> futures = healthTargets.values().stream()
                    .map(target ->
                            CompletableFuture.supplyAsync(
                                    () -> checkUrl(target.name(), target.url()), executor))
                    .toList();
            return futures.stream()
                    .map(CompletableFuture::join)
                    .toList();
        }
    }

    private HealthCheckResult checkUrl(String name, String url) {
        long started = System.nanoTime();
        try {
            ResponseEntity<String> response = restClient.get()
                    .uri(URI.create(url))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (_, _) -> {
                    })
                    .toEntity(String.class);
            return new HealthCheckResult(
                    name,
                    url,
                    response.getStatusCode().is2xxSuccessful(),
                    response.getStatusCode().value(),
                    response.getBody(),
                    null,
                    elapsedMs(started));
        } catch (RestClientException | IllegalArgumentException e) {
            return new HealthCheckResult(name, url, false, null, null, e.getMessage(), elapsedMs(started));
        }
    }
}
