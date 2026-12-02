package ru.kotletkin.netrunner.ssh;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SshHostProperties.class)
public class SshConfig {
}
