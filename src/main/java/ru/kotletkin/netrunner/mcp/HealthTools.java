package ru.kotletkin.netrunner.mcp;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Service;
import ru.kotletkin.netrunner.health.HealthCheckResult;
import ru.kotletkin.netrunner.health.HealthCheckService;
import ru.kotletkin.netrunner.health.HealthTarget;

import java.util.Collection;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HealthTools {

    private final HealthCheckService healthChecks;

    @McpTool(
            name = "health_list_services",
            description = "Список сервисов с настроенными health URL (netrunner.health.services): name, url, description."
    )
    public Collection<HealthTarget> listServices() {
        return healthChecks.getAllHealthTargets();
    }

    @McpTool(
            name = "health_check",
            description = "Проверить health одного сервиса по имени: GET url через RestClient "
                    + "(обычно /actuator/health). Возвращает ok, httpStatus, body, error, latencyMs. "
                    + "Имя должно быть из health_list_services."
    )
    public HealthCheckResult check(
            @McpToolParam(description = "Имя сервиса из health_list_services", required = true)
            String service
    ) {
        return healthChecks.checkHealthTargetByName(service);
    }

    @McpTool(
            name = "health_check_all",
            description = "Проверить health всех настроенных сервисов. Проверки идут параллельно."
    )
    public List<HealthCheckResult> checkAll() {
        return healthChecks.checkAllHealthTargets();
    }
}
