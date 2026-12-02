package ru.kotletkin.netrunner.kubernetes;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(KubernetesClusterProperties.class)
public class KubernetesConfig {
}
