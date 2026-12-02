package ru.kotletkin.netrunner.ssh;

import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.connection.channel.direct.Session;
import net.schmizz.sshj.transport.verification.PromiscuousVerifier;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * SSH к именованным хостам из netrunner.ssh.hosts — exec команд (мониторинг ресурсов и т.п.).
 */
@Service
public class SshSessionService {

    private static final int DEFAULT_TIMEOUT_SEC = 30;

    private final Map<String, SshHostProperties.Host> hostsByName;

    public SshSessionService(SshHostProperties properties) {
        Map<String, SshHostProperties.Host> map = new LinkedHashMap<>();
        for (SshHostProperties.Host host : properties.getHosts()) {
            if (!StringUtils.hasText(host.getName())) {
                throw new IllegalStateException("netrunner.ssh.hosts[].name is required");
            }
            if (!StringUtils.hasText(host.getHost())) {
                throw new IllegalStateException("host is required for ssh entry: " + host.getName());
            }
            if (!StringUtils.hasText(host.getUsername())) {
                throw new IllegalStateException("username is required for ssh entry: " + host.getName());
            }
            if (map.put(host.getName(), host) != null) {
                throw new IllegalStateException("Duplicate ssh host name: " + host.getName());
            }
        }
        this.hostsByName = Map.copyOf(map);
    }

    public List<Map<String, Object>> listHosts() {
        return hostsByName.values().stream()
                .map(h -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", h.getName());
                    row.put("host", h.getHost());
                    row.put("port", h.getPort());
                    row.put("username", h.getUsername());
                    row.put("auth", StringUtils.hasText(h.getPrivateKeyPath()) ? "private-key" : "password");
                    return row;
                })
                .toList();
    }

    public Map<String, Object> exec(String name, String command) {
        return exec(name, command, DEFAULT_TIMEOUT_SEC);
    }

    public Map<String, Object> exec(String name, String command, int timeoutSec) {
        SshHostProperties.Host cfg = hostsByName.get(name);
        if (cfg == null) {
            throw new IllegalArgumentException(
                    "Unknown ssh host '%s'. Known: %s".formatted(name, hostsByName.keySet()));
        }
        if (!StringUtils.hasText(command)) {
            throw new IllegalArgumentException("command must not be blank");
        }

        try (SSHClient client = connect(cfg);
             Session session = client.startSession()) {
            Session.Command cmd = session.exec(command);
            cmd.join(timeoutSec, TimeUnit.SECONDS);

            String stdout = new String(cmd.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(cmd.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("host", name);
            result.put("command", command);
            result.put("exitStatus", cmd.getExitStatus());
            result.put("stdout", stdout);
            result.put("stderr", stderr);
            return result;
        } catch (IOException e) {
            throw new IllegalStateException("SSH exec failed on '%s': %s".formatted(name, e.getMessage()), e);
        }
    }

    private SSHClient connect(SshHostProperties.Host cfg) throws IOException {
        SSHClient client = new SSHClient();
        if (StringUtils.hasText(cfg.getKnownHostsPath())) {
            client.loadKnownHosts(Path.of(cfg.getKnownHostsPath()).toFile());
        } else {
            // Для личного мониторинга удобно; в проде лучше known_hosts
            client.addHostKeyVerifier(new PromiscuousVerifier());
        }
        client.connect(cfg.getHost(), cfg.getPort());

        if (StringUtils.hasText(cfg.getPrivateKeyPath())) {
            Path key = Path.of(cfg.getPrivateKeyPath());
            if (!Files.isRegularFile(key)) {
                client.disconnect();
                throw new IllegalStateException("SSH private key not found: " + key);
            }
            KeyProvider keys = client.loadKeys(key.toString());
            client.authPublickey(cfg.getUsername(), keys);
        } else if (StringUtils.hasText(cfg.getPassword())) {
            client.authPassword(cfg.getUsername(), cfg.getPassword());
        } else {
            client.disconnect();
            throw new IllegalStateException(
                    "Configure private-key-path or password for ssh host: " + cfg.getName());
        }
        return client;
    }
}
