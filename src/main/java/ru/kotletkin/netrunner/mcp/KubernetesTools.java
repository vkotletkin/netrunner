package ru.kotletkin.netrunner.mcp;

import io.fabric8.kubernetes.api.model.Namespace;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;
import ru.kotletkin.netrunner.kubernetes.KubernetesClientRegistry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Узкие read-only тулы для мульти-кластерного доступа через kubeconfig registry.
 */
@Service
public class KubernetesTools {

    private final KubernetesClientRegistry registry;

    public KubernetesTools(KubernetesClientRegistry registry) {
        this.registry = registry;
    }

    @McpTool(
            name = "k8s_list_clusters",
            description = "Список настроенных Kubernetes-кластеров (по имени из netrunner.kubernetes.clusters)."
    )
    public List<Map<String, String>> listClusters() {
        return registry.clusterNames().stream()
                .map(name -> Map.of(
                        "name", name,
                        "kubeconfig", registry.kubeconfigPath(name).toString()
                ))
                .toList();
    }

    @McpTool(
            name = "k8s_list_namespaces",
            description = "Список namespaces в указанном Kubernetes-кластере. Только чтение."
    )
    public List<Map<String, String>> listNamespaces(
            @McpToolParam(description = "Имя кластера из k8s_list_clusters", required = true)
            String cluster
    ) {
        List<Namespace> namespaces = registry.client(cluster).namespaces().list().getItems();
        return namespaces.stream()
                .map(ns -> {
                    Map<String, String> row = new LinkedHashMap<>();
                    row.put("name", ns.getMetadata().getName());
                    row.put("phase", ns.getStatus() != null ? ns.getStatus().getPhase() : null);
                    return row;
                })
                .toList();
    }
}
