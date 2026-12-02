package ru.kotletkin.netrunner.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;
import ru.kotletkin.netrunner.ssh.SshSessionService;

import java.util.List;
import java.util.Map;

@Service
public class SshTools {

    private final SshSessionService ssh;

    public SshTools(SshSessionService ssh) {
        this.ssh = ssh;
    }

    @McpTool(
            name = "ssh_list_hosts",
            description = "Список SSH-хостов, настроенных в netrunner.ssh.hosts."
    )
    public List<Map<String, Object>> listHosts() {
        return ssh.listHosts();
    }

    @McpTool(
            name = "ssh_exec",
            description = "Выполнить команду по SSH на именованном хосте. "
                    + "Для мониторинга ресурсов используй read-only команды: uptime, free -h, df -h, "
                    + "top -b -n 1, journalctl -n 50 --no-pager, ss -tlnp. Не используй разрушающие команды."
    )
    public Map<String, Object> exec(
            @McpToolParam(description = "Имя хоста из ssh_list_hosts", required = true)
            String host,
            @McpToolParam(description = "Shell-команда, например: free -h", required = true)
            String command
    ) {
        return ssh.exec(host, command);
    }
}
