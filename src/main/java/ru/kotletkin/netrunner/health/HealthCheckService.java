package ru.kotletkin.netrunner.health;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class HealthCheckService {

    private final RestClient restClient;
    private final Map<String, ServiceUnderHealthCheck> serviceUnderHealthChecks;

    // Last initialization in services list is more important
    public HealthCheckService(RestClient healthRestClient, HealthCheckProperties properties) {
        this.restClient = healthRestClient;
        this.serviceUnderHealthChecks = Collections.unmodifiableMap(
                properties.serviceUnderHealthChecks().stream().distinct()
                        .collect(Collectors.toMap(
                                ServiceUnderHealthCheck::name,
                                Function.identity(),
                                (_, replacement) -> replacement,
                                LinkedHashMap::new
                        ))
        );
    }

    private static long elapsedMs(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    public Collection<ServiceUnderHealthCheck> getAllServiceUnderHealthChecks() {
        return serviceUnderHealthChecks.values();
    }

    public UrlCheck checkServiceByName(String name) {
        ServiceUnderHealthCheck serviceUnderHealthCheck = serviceUnderHealthChecks.get(name);
        if (serviceUnderHealthCheck == null) {
            // TODO: refactor exception
            throw new RuntimeException(name + " not found");
        }
        return checkUrl(serviceUnderHealthCheck.name(), serviceUnderHealthCheck.url());
    }

    public List<UrlCheck> checkAllServices() {
        List<UrlCheck> urlChecks = new ArrayList<>();
        serviceUnderHealthChecks.keySet().forEach(i -> urlChecks.add(checkServiceByName(i)));
        return urlChecks;
    }

    private UrlCheck checkUrl(String name, String url) {
        long started = System.nanoTime();
        try {
            ResponseEntity<String> response = restClient.get()
                    .uri(URI.create(url))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (_, _) -> {
                    })
                    .toEntity(String.class);
            return new UrlCheck(
                    name,
                    url,
                    response.getStatusCode().is2xxSuccessful(),
                    response.getStatusCode().value(),
                    response.getBody(),
                    null,
                    elapsedMs(started));
        } catch (RestClientException | IllegalArgumentException e) {
            return new UrlCheck(name, url, false, null, null, e.getMessage(), elapsedMs(started));
        }
    }
}
