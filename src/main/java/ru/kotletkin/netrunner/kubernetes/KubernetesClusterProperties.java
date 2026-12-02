package ru.kotletkin.netrunner.kubernetes;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Список кластеров: каждому — свой kubeconfig.
 *
 * <pre>
 * netrunner.kubernetes.clusters[0].name=prod
 * netrunner.kubernetes.clusters[0].kubeconfig=/path/to/prod.kubeconfig
 * </pre>
 */
@ConfigurationProperties(prefix = "netrunner.kubernetes")
public class KubernetesClusterProperties {

    private List<Cluster> clusters = new ArrayList<>();

    public List<Cluster> getClusters() {
        return clusters;
    }

    public void setClusters(List<Cluster> clusters) {
        this.clusters = clusters;
    }

    public static class Cluster {
        private String name;
        private String kubeconfig;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getKubeconfig() {
            return kubeconfig;
        }

        public void setKubeconfig(String kubeconfig) {
            this.kubeconfig = kubeconfig;
        }
    }
}
