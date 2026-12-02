package ru.kotletkin.netrunner.health;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
@EnableConfigurationProperties(HealthCheckProperties.class)
public class HealthCheckConfig {

    @Bean
    RestClient healthRestClient(HealthCheckProperties properties) {
        Duration timeout = properties.getTimeout() != null ? properties.getTimeout() : Duration.ofSeconds(3);
        HttpClientSettings settings = HttpClientSettings.defaults()
                .withConnectTimeout(timeout)
                .withReadTimeout(timeout);
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.detect()
                .build(settings);
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }
}
