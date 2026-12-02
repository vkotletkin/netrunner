package ru.kotletkin.netrunner.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;
import ru.kotletkin.netrunner.health.HealthCheckService;

import java.util.List;
import java.util.Map;

@Service
public class HealthTools {

    private final HealthCheckService healthChecks;

    public HealthTools(HealthCheckService healthChecks) {
        this.healthChecks = healthChecks;
    }

    @McpTool(
            name = "health_list_services",
            description = "Список сервисов с настроенными health URL (netrunner.health.services)."
    )
    public List<Map<String, String>> listServices() {
        return healthChecks.listServices();
    }

    @McpTool(
            name = "health_check",
            description = "Проверить health одного сервиса по имени: GET url через RestClient "
                    + "(обычно /actuator/health). Возвращает ok, httpStatus, body, latencyMs."
    )
    public Map<String, Object> check(
            @McpToolParam(description = "Имя сервиса из health_list_services", required = true)
            String service
    ) {
        return healthChecks.check(service);
    }

    @McpTool(
            name = "health_check_all",
            description = "Проверить health всех настроенных сервисов."
    )
    public List<Map<String, Object>> checkAll() {
        return healthChecks.checkAll();
    }
}
