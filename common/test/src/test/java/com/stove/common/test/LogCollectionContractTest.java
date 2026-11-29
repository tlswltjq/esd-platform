package com.stove.common.test;

import static com.stove.common.test.DeploymentFiles.APPS_COMPOSE;
import static com.stove.common.test.DeploymentFiles.appDirectories;
import static com.stove.common.test.DeploymentFiles.asMap;
import static com.stove.common.test.DeploymentFiles.loadYaml;
import static com.stove.common.test.DeploymentFiles.repoRoot;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 컨테이너 스택의 앱 로그가 수집기에 닿는 조건(결정 structured-logs-in-containers-only·log-collection-by-file-mount).
 *
 * <p>수집은 앱 하나가 아니라 Compose 의 앱 서비스 전부에 걸친 성질이다. 서비스 하나가 빠지면 그 앱의 로그만 조용히
 * 모이지 않거나(표시 없음) 평문으로 들어가 수준·traceId 로 걸러지지 않는다(형식 없음). 어느 쪽도 기동은 멀쩡하다.
 */
class LogCollectionContractTest {

    private static final String FORMAT_SETTING = "LOGGING_STRUCTURED_FORMAT_CONSOLE";
    private static final List<String> SOURCE_LABELS =
            List.of("com.docker.compose.project", "com.docker.compose.service");

    @Test
    @DisplayName("Compose의 앱 서비스 전부가 ECS 형식으로 로그를 내고 줄마다 프로젝트·서비스 이름을 싣는다")
    void everyAppServiceEmitsCollectableLogs() {
        Map<String, Object> services = asMap(loadYaml(repoRoot().resolve(APPS_COMPOSE)).get("services"));
        List<String> problems = new ArrayList<>();
        int checked = 0;

        for (Path app : appDirectories()) {
            String name = app.getFileName().toString();
            Map<String, Object> service = asMap(services.get(name));
            if (service.isEmpty()) {
                continue;   // compose 에 없는 앱은 이 계약의 대상이 아니다
            }
            checked++;
            Object format = asMap(service.get("environment")).get(FORMAT_SETTING);
            if (!"ecs".equals(format)) {
                problems.add("%s: %s=%s".formatted(name, FORMAT_SETTING, format));
            }
            Map<String, Object> logging = asMap(service.get("logging"));
            Object labels = asMap(logging.get("options")).get("labels");
            List<String> carried = labels == null ? List.of() : List.of(labels.toString().split(","));
            if (!"json-file".equals(logging.get("driver")) || !carried.containsAll(SOURCE_LABELS)) {
                problems.add("%s: logging driver=%s labels=%s".formatted(name, logging.get("driver"), labels));
            }
        }

        assertThat(checked).as("검사한 앱 서비스 수 — 0개를 훑고 통과하지 않는다").isGreaterThanOrEqualTo(9);
        assertThat(problems)
                .as("""
                        수집되지 않거나 평문으로 수집되는 앱 서비스.
                          고치는 법: %s 의 서비스 environment 에 %s: ecs,
                                     logging 에 driver: json-file 과 options.labels: %s"""
                        .formatted(APPS_COMPOSE, FORMAT_SETTING, String.join(",", SOURCE_LABELS)))
                .isEmpty();
    }
}
