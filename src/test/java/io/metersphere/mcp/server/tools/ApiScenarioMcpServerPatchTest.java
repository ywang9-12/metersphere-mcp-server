package io.metersphere.mcp.server.tools;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.metersphere.mcp.server.utils.JSON;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiScenarioMcpServerPatchTest {

    private static final String ROOT_CLASS =
            "io.metersphere.api.dto.definition.request.MsScenario";
    private static final String STEP_CLASS =
            "io.metersphere.api.dto.definition.request.sampler.MsHTTPSamplerProxy";

    @Test
    void appliesSupportedPatchOperationsInMemory() {
        ObjectNode request = baseRequest();

        ApiScenarioMcpServer.applyOperation(request, Map.of("op", "set_name", "value", "新名称"));

        Map<String, Object> environment = new LinkedHashMap<>();
        environment.put("op", "set_environment");
        environment.put("environmentId", "env-2");
        environment.put("environmentType", "ENV");
        ApiScenarioMcpServer.applyOperation(request, environment);

        ApiScenarioMcpServer.applyOperation(request, Map.of(
                "op", "update_step",
                "stepId", "step-1",
                "changes", Map.of("name", "更新后的步骤", "enable", true)));
        ApiScenarioMcpServer.applyOperation(request, Map.of(
                "op", "add_step",
                "parentStepId", "step-1",
                "step", Map.of(
                        "id", "step-2",
                        "name", "新增步骤",
                        "type", "HTTPSamplerProxy",
                        "clazzName", STEP_CLASS,
                        "hashTree", java.util.List.of())));
        ApiScenarioMcpServer.applyOperation(request, Map.of(
                "op", "set_definition_field",
                "path", "/hashTree/0/name",
                "value", "通过 JSON Pointer 修改"));

        ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(request.get("scenarioDefinition"));

        assertThat(request.path("name").asText()).isEqualTo("新名称");
        assertThat(request.path("environmentId").asText()).isEqualTo("env-2");
        assertThat(request.path("environmentType").asText()).isEqualTo("ENV");
        assertThat(request.at("/scenarioDefinition/hashTree/0/name").asText())
                .isEqualTo("通过 JSON Pointer 修改");
        assertThat(request.at("/scenarioDefinition/hashTree/0/enable").asBoolean()).isTrue();
        assertThat(request.at("/scenarioDefinition/hashTree/0/hashTree/0/id").asText())
                .isEqualTo("step-2");

        ApiScenarioMcpServer.applyOperation(request, Map.of("op", "delete_step", "stepId", "step-2"));
        assertThat(request.at("/scenarioDefinition/hashTree/0/hashTree").size()).isZero();
    }

    @Test
    void rejectsUnknownOperationAndMissingStep() {
        ObjectNode request = baseRequest();

        assertThatThrownBy(() -> ApiScenarioMcpServer.applyOperation(request, Map.of("op", "drop_everything")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不支持的 patch op");
        assertThatThrownBy(() -> ApiScenarioMcpServer.applyOperation(
                request, Map.of("op", "delete_step", "stepId", "missing-step")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("找不到 stepId");
    }

    @Test
    void addsDefiniteRootTypeWhenMissing() {
        ObjectNode definition = (ObjectNode) baseRequest().get("scenarioDefinition");
        definition.remove("clazzName");

        ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(definition);

        assertThat(definition.path("clazzName").asText()).isEqualTo(ROOT_CLASS);
    }

    @Test
    void rejectsWrongRootType() {
        ObjectNode definition = (ObjectNode) baseRequest().get("scenarioDefinition");
        definition.put("clazzName", "io.example.WrongRoot");

        assertThatThrownBy(() -> ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(definition))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scenarioDefinition.clazzName");
    }

    @Test
    void rejectsStepWithoutPolymorphicTypeInsteadOfGuessing() {
        ObjectNode definition = (ObjectNode) baseRequest().get("scenarioDefinition");
        ((ObjectNode) definition.at("/hashTree/0")).remove("clazzName");

        assertThatThrownBy(() -> ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(definition))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scenarioDefinition.hashTree[0]")
                .hasMessageContaining("缺少 clazzName")
                .hasMessageContaining("type=HTTPSamplerProxy");
    }

    @Test
    void validatesAuthManagerTypeAndHashTreeShape() {
        ObjectNode missingAuthType = (ObjectNode) baseRequest().get("scenarioDefinition");
        ((ObjectNode) missingAuthType).putObject("authManager").put("type", "BasicAuth");
        assertThatThrownBy(() -> ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(missingAuthType))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scenarioDefinition.authManager")
                .hasMessageContaining("clazzName");

        ObjectNode invalidTree = (ObjectNode) baseRequest().get("scenarioDefinition");
        ((ObjectNode) invalidTree).putObject("hashTree");
        assertThatThrownBy(() -> ApiScenarioMcpServer.validateAndNormalizeScenarioDefinition(invalidTree))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("hashTree")
                .hasMessageContaining("数组");
    }

    private static ObjectNode baseRequest() {
        return (ObjectNode) JSON.parseObject(
                """
                {
                  "name": "原场景",
                  "environmentId": "env-1",
                  "scenarioDefinition": {
                    "clazzName": "%s",
                    "type": "scenario",
                    "hashTree": [
                      {
                        "id": "step-1",
                        "name": "步骤一",
                        "type": "HTTPSamplerProxy",
                        "clazzName": "%s",
                        "hashTree": []
                      }
                    ]
                  }
                }
                """.formatted(ROOT_CLASS, STEP_CLASS),
                ObjectNode.class);
    }
}
