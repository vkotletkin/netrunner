package ru.kotletkin.netrunner.rabbitmq;

import com.rabbitmq.http.client.Client;
import com.rabbitmq.http.client.ClientParameters;
import org.springframework.boot.rabbitmq.autoconfigure.RabbitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.MalformedURLException;
import java.net.URISyntaxException;

@Configuration
public class RabbitManagementConfig {

    @Bean
    public Client rabbitManagementClient(RabbitManagementProperties management, RabbitProperties rabbit) {
        try {
            return new Client(new ClientParameters()
                    .url(management.managementUrl())
                    .username(rabbit.getUsername())
                    .password(rabbit.getPassword()));
        } catch (MalformedURLException | URISyntaxException e) {
            throw new IllegalStateException(
                    "Invalid RabbitMQ management URL: " + management.managementUrl(), e);
        }
    }
}
