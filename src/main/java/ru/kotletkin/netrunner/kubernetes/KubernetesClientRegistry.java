package ru.kotletkin.netrunner.kubernetes;

import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Держит отдельный {@link KubernetesClient} на каждый именованный kubeconfig.
 * Spring Cloud Kubernetes для этого не нужен — он про «я уже внутри одного кластера».
 */
@Slf4j
@Component
public class KubernetesClientRegistry {

    private final Map<String, Path> kubeconfigByCluster;
    private final Map<String, KubernetesClient> clients = new ConcurrentHashMap<>();

    public KubernetesClientRegistry(KubernetesClusterProperties properties) {
        Map<String, Path> map = new LinkedHashMap<>();
        for (KubernetesClusterProperties.Cluster cluster : properties.getClusters()) {
            if (cluster.getName() == null || cluster.getName().isBlank()) {
                throw new IllegalStateException("netrunner.kubernetes.clusters[].name is required");
            }
            if (cluster.getKubeconfig() == null || cluster.getKubeconfig().isBlank()) {
                throw new IllegalStateException("kubeconfig is required for cluster: " + cluster.getName());
            }
            if (map.containsKey(cluster.getName())) {
                throw new IllegalStateException("Duplicate kubernetes cluster name: " + cluster.getName());
            }
            map.put(cluster.getName(), Path.of(cluster.getKubeconfig()).toAbsolutePath().normalize());
        }
        this.kubeconfigByCluster = Map.copyOf(map);
        if (map.isEmpty()) {
            log.info("No kubernetes clusters configured (netrunner.kubernetes.clusters)");
        } else {
            log.info("Registered kubernetes clusters: {}", map.keySet());
        }
    }

    public List<String> clusterNames() {
        return List.copyOf(kubeconfigByCluster.keySet());
    }

    public Path kubeconfigPath(String cluster) {
        Path path = kubeconfigByCluster.get(cluster);
        if (path == null) {
            throw new IllegalArgumentException(
                    "Unknown cluster '%s'. Known: %s".formatted(cluster, clusterNames()));
        }
        return path;
    }

    public KubernetesClient client(String cluster) {
        return clients.computeIfAbsent(cluster, this::createClient);
    }

    private KubernetesClient createClient(String cluster) {
        Path kubeconfig = kubeconfigPath(cluster);
        if (!Files.isRegularFile(kubeconfig)) {
            throw new IllegalStateException("Kubeconfig not found for cluster '%s': %s".formatted(cluster, kubeconfig));
        }
        try {
            String contents = Files.readString(kubeconfig);
            Config config = Config.fromKubeconfig(contents);
            log.info("Created KubernetesClient for cluster '{}' from {}", cluster, kubeconfig);
            return new KubernetesClientBuilder().withConfig(config).build();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read kubeconfig for cluster '%s': %s".formatted(cluster, kubeconfig), e);
        }
    }

    @PreDestroy
    void close() {
        clients.forEach((name, client) -> {
            try {
                client.close();
            } catch (Exception e) {
                log.warn("Failed to close KubernetesClient for cluster '{}': {}", name, e.toString());
            }
        });
        clients.clear();
    }
}
