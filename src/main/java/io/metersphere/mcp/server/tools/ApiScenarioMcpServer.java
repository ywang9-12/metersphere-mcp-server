package io.metersphere.mcp.server.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import io.metersphere.mcp.server.tools.params.ResultHolder;
import io.metersphere.mcp.server.utils.JSON;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * MeterSphere 2.10.18-lts-hotfix API automation scenario tools.
 *
 * <p>For large scenarios, agents should NOT send the complete scenarioDefinition back to the MCP server.
 * patchApiScenario reads the current definition server-side, applies small semantic operations, and only then
 * submits the resulting native SaveApiScenarioRequest to MeterSphere.</p>
 */
@Service
public class ApiScenarioMcpServer {

    private static final String SCENARIO_ROOT_CLASS =
            "io.metersphere.api.dto.definition.request.MsScenario";

    @Tool(description = "查询 MeterSphere 2.10.18 项目下的接口自动化场景列表。返回场景基本信息，并由服务端开启环境信息查询。用于选择环境、复用场景结构和查找可参考场景。")
    public String listApiScenarios(
            @ToolParam(description = "项目ID") String projectId,
            @ToolParam(description = "当前页码，默认1", required = false) Integer current,
            @ToolParam(description = "每页数量，默认20，建议不超过100", required = false) Integer pageSize,
            @ToolParam(description = "场景名称关键词，可选", required = false) String keyword,
            @ToolParam(description = "场景模块ID，可选", required = false) String moduleId) {
        if (isBlank(projectId)) return "Project ID不能为空";
        int page = current != null && current > 0 ? current : 1;
        int size = pageSize != null && pageSize > 0 ? Math.min(pageSize, 100) : 20;
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("projectId", projectId);
        request.put("selectEnvironment", true);
        if (!isBlank(keyword)) request.put("name", keyword);
        if (!isBlank(moduleId)) request.put("moduleId", moduleId);
        return MsHttpClient.post(URLConstants.API_SCENARIO_LIST + "/" + page + "/" + size, JSON.toJSONString(request));
    }

    @Tool(description = "根据接口自动化场景ID获取 MeterSphere 2.10.18 场景详情。返回场景元数据、环境等信息；如需完整场景定义，使用 getApiScenarioDefinition。")
    public String getApiScenario(@ToolParam(description = "接口自动化场景ID") String scenarioId) {
        if (isBlank(scenarioId)) return "场景ID不能为空";
        return MsHttpClient.get(URLConstants.API_SCENARIO_DETAIL + "/" + MsHttpClient.pathSegment(scenarioId));
    }

    @Tool(description = "获取 MeterSphere 2.10.18 接口自动化场景的完整场景定义。仅在需要分析具体步骤结构时调用；不要把完整结果原样传回 updateApiScenario，优先使用 patchApiScenario。")
    public String getApiScenarioDefinition(@ToolParam(description = "接口自动化场景ID") String scenarioId) {
        if (isBlank(scenarioId)) return "场景ID不能为空";
        return MsHttpClient.get(URLConstants.API_SCENARIO_DEFINITION + "/" + MsHttpClient.pathSegment(scenarioId));
    }

    @Tool(description = "查询 MeterSphere 2.10.18 项目的接口自动化场景模块树。创建场景前用于确定 apiScenarioModuleId。")
    public String listApiScenarioModules(@ToolParam(description = "项目ID") String projectId) {
        if (isBlank(projectId)) return "Project ID不能为空";
        return MsHttpClient.get(URLConstants.API_SCENARIO_MODULE_LIST + "/" + MsHttpClient.pathSegment(projectId));
    }

    @Tool(description = "分层、分页查询 MeterSphere 2.10.18 接口自动化场景步骤。默认只返回顶层步骤的 summary 索引，不递归展开全部子孙节点。通过 parentStepId 查询指定步骤的直接子节点；type 可筛选步骤类型；summary=false 返回当前层级步骤的完整 JSON。建议先不传 parentStepId 查看顶层骨架，再逐层展开。")
    public String listApiScenarioSteps(
            @ToolParam(description = "接口自动化场景ID") String scenarioId,
            @ToolParam(description = "父步骤ID；不传表示查询场景顶层步骤", required = false) String parentStepId,
            @ToolParam(description = "步骤类型过滤，可选；匹配 type/testElementType/elementType", required = false) String type,
            @ToolParam(description = "是否只返回摘要字段，默认true；false返回当前层级完整步骤对象", required = false) Boolean summary,
            @ToolParam(description = "页码，从1开始，默认1", required = false) Integer current,
            @ToolParam(description = "每页数量，默认50，最大100", required = false) Integer pageSize) {
        if (isBlank(scenarioId)) return "场景ID不能为空";
        try {
            JsonNode root = parseResponseJson(MsHttpClient.get(
                    URLConstants.API_SCENARIO_DEFINITION + "/" + MsHttpClient.pathSegment(scenarioId)), "获取场景定义失败");
            JsonNode definition = extractScenarioDefinition(root);
            JsonNode parent = definition;
            if (!isBlank(parentStepId)) {
                parent = findObjectById(definition, parentStepId);
                if (parent == null) return "找不到 parentStepId: " + parentStepId;
            }

            java.util.List<JsonNode> directSteps = getDirectChildSteps(parent);
            java.util.List<JsonNode> filtered = new java.util.ArrayList<>();
            for (JsonNode step : directSteps) {
                if (isBlank(type) || matchesStepType(step, type)) filtered.add(step);
            }

            int page = current != null && current > 0 ? current : 1;
            int size = pageSize != null && pageSize > 0 ? Math.min(pageSize, 100) : 50;
            int from = (int) Math.min((long) (page - 1) * size, filtered.size());
            int to = Math.min(from + size, filtered.size());
            boolean summaryOnly = summary == null || summary;

            java.util.List<Object> result = new java.util.ArrayList<>();
            for (int i = from; i < to; i++) {
                JsonNode step = filtered.get(i);
                if (summaryOnly) {
                    result.add(summarizeStep(step));
                } else {
                    // 只返回当前层级步骤本体，不把其子树一并展开；更深层级继续用 parentStepId 查询。
                    ObjectNode shallow = (ObjectNode) step.deepCopy();
                    shallow.remove("hashTree");
                    result.add(shallow);
                }
            }

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("scenarioId", scenarioId);
            response.put("parentStepId", isBlank(parentStepId) ? null : parentStepId);
            response.put("type", isBlank(type) ? null : type);
            response.put("summary", summaryOnly);
            response.put("current", page);
            response.put("pageSize", size);
            response.put("total", filtered.size());
            response.put("totalPages", (filtered.size() + size - 1) / size);
            response.put("hasMore", to < filtered.size());
            response.put("steps", result);
            return JSON.toJSONString(response);
        } catch (Exception e) {
            return "查询场景步骤失败: " + e.getMessage();
        }
    }

    @Tool(description = "按 stepId 获取单个 MeterSphere 场景步骤。MCP Server 在服务端读取完整 Definition，只返回匹配步骤，不要求 Agent 传输完整场景 JSON。")
    public String getApiScenarioStep(@ToolParam(description = "接口自动化场景ID") String scenarioId, @ToolParam(description = "步骤ID") String stepId) {
        if (isBlank(scenarioId) || isBlank(stepId)) return "scenarioId和stepId不能为空";
        try {
            JsonNode root = parseResponseJson(MsHttpClient.get(
                    URLConstants.API_SCENARIO_DEFINITION + "/" + MsHttpClient.pathSegment(scenarioId)), "获取场景定义失败");
            JsonNode definition = extractScenarioDefinition(root);
            ObjectNode step = findObjectById(definition, stepId);
            if (step == null) return "找不到 stepId: " + stepId;
            return JSON.toJSONString(step);
        } catch (Exception e) {
            return "查询场景步骤失败: " + e.getMessage();
        }
    }

    @Tool(description = "创建 MeterSphere 2.10.18 接口自动化场景。principal 可选；未提供时 MCP 使用当前 AK/SK 对应的 MeterSphere 用户ID自动填充。scenarioDefinition 根节点必须是 MsScenario；MCP 会在缺失时自动补充根节点 clazzName。非空 hashTree 中每个步骤及多态子对象必须保留从 MeterSphere 原始定义获取的 clazzName。不要传 id。")
    public String createApiScenario(
            @ToolParam(description = "SaveApiScenarioRequest JSON，包含 projectId、name、apiScenarioModuleId、environmentId、scenarioDefinition；principal 可选，省略时 MCP 自动获取当前用户ID。scenarioDefinition 可从现有场景定义复制并调整；不要省略步骤的 clazzName，不要传 id。") String requestJson) {
        return writeScenario(URLConstants.API_SCENARIO_CREATE, requestJson, "创建场景");
    }

    @Tool(description = "更新 MeterSphere 2.10.18 接口自动化场景。必须传真实存在的场景 id（禁止全零 UUID）及完整 scenarioDefinition。principal 可选；未提供时 MCP 读取原场景并保留原负责人，不会擅自更换负责人。根节点缺少 clazzName 时 MCP 自动补充 MsScenario；步骤及多态子对象必须保留原始 clazzName。大型场景优先使用 patchApiScenario。")
    public String updateApiScenario(
            @ToolParam(description = "SaveApiScenarioRequest 完整 JSON，id 必须是 getApiScenario 返回的真实场景ID；principal 可省略（MCP 会保留原负责人）；scenarioDefinition 必须保留从 getApiScenarioDefinition 获取的 clazzName") String requestJson) {
        return writeScenario(URLConstants.API_SCENARIO_UPDATE, requestJson, "更新场景");
    }

    @Tool(name = "patchApiScenario", description = "修改已有 MeterSphere 2.10.18 接口自动化场景。MCP Server 会在服务端读取当前场景定义，执行小型 patch 操作，再提交完整 Definition；Agent 不需要传输几十万字符的 scenarioDefinition。推荐用于所有已有场景修改。operations 支持 set_name、set_environment、update_step、add_step、delete_step、set_definition_field。")
    public String patchApiScenario(
            @ToolParam(description = "已有场景ID") String scenarioId,
            @ToolParam(description = "小型 JSON 操作列表，例如 {\"operations\":[{\"op\":\"set_name\",\"value\":\"新名称\"},{\"op\":\"update_step\",\"stepId\":\"步骤ID\",\"changes\":{\"name\":\"新名称\"}}]}") String operationsJson) {
        if (isBlank(scenarioId)) return "场景ID不能为空";
        if (isBlank(operationsJson)) return "operationsJson不能为空";
        try {
            Map<String, Object> opsRoot = JSON.parseMap(operationsJson);
            Object rawOps = opsRoot.get("operations");
            if (!(rawOps instanceof java.util.List<?> operations) || operations.isEmpty()) {
                return "patch失败: operations 必须是非空数组";
            }

            String detailRaw = MsHttpClient.get(
                    URLConstants.API_SCENARIO_DETAIL + "/" + MsHttpClient.pathSegment(scenarioId));
            JsonNode detail = parseResponseJson(detailRaw, "获取场景详情失败");
            ObjectNode request = detailAsRequest(detail, scenarioId);

            String definitionRaw = MsHttpClient.get(
                    URLConstants.API_SCENARIO_DEFINITION + "/" + MsHttpClient.pathSegment(scenarioId));
            JsonNode definition = parseResponseJson(definitionRaw, "获取场景定义失败");
            JsonNode actualDefinition = extractScenarioDefinition(definition);
            if (actualDefinition == null || actualDefinition.isNull()) {
                return "patch失败: 无法从 getApiScenarioDefinition 响应中找到 scenarioDefinition";
            }
            request.set("scenarioDefinition", actualDefinition.deepCopy());
            request.put("id", scenarioId);
            if (!request.hasNonNull("versionId") || isBlank(request.path("versionId").asText())) {
                return "patch失败: 当前场景详情没有 versionId，MeterSphere v2.10.18 更新需要 versionId；请先确认 getApiScenario 返回了版本信息";
            }

            for (Object raw : operations) {
                if (!(raw instanceof Map<?, ?> operation)) {
                    return "patch失败: operations 中存在非对象元素";
                }
                applyOperation(request, operation);
            }

            validateAndNormalizeScenarioDefinition(request.get("scenarioDefinition"));
            String result = MsHttpClient.postMultipartJson(URLConstants.API_SCENARIO_UPDATE, "request", JSON.toJSONString(request));
            return "patchApiScenario 已在 MCP Server 内完成本地合并并提交。\n" + result;
        } catch (Exception e) {
            return "patch失败: " + e.getMessage();
        }
    }

    @Tool(description = "调试 MeterSphere 2.10.18 接口自动化场景。requestJson 对应 RunDefinitionRequest；通常先通过 getApiScenarioDefinition 获取场景定义，再设置 scenarioId、projectId、environmentId、testElement 等。返回 MeterSphere 调试结果。")
    public String debugApiScenario(
            @ToolParam(description = "RunDefinitionRequest 的完整 JSON") String requestJson) {
        if (isBlank(requestJson)) return "requestJson不能为空";
        try {
            Map<String, Object> request = JSON.parseMap(requestJson);
            if (request.isEmpty()) return "requestJson不能为空对象";
            return MsHttpClient.postMultipartJson(URLConstants.API_SCENARIO_DEBUG, "request", JSON.toJSONString(request));
        } catch (Exception e) {
            return "requestJson不是合法JSON: " + e.getMessage();
        }
    }

    @Tool(description = "执行已经保存的 MeterSphere 2.10.18 接口自动化场景。requestJson 对应 RunScenarioRequest；通常传 projectId、ids、executeType/runMode 等。")
    public String runApiScenario(
            @ToolParam(description = "RunScenarioRequest 的完整 JSON，例如 {\"projectId\":\"...\",\"ids\":[\"scenarioId\"]}") String requestJson) {
        if (isBlank(requestJson)) return "requestJson不能为空";
        try {
            Map<String, Object> request = JSON.parseMap(requestJson);
            if (request.isEmpty()) return "requestJson不能为空对象";
            return MsHttpClient.post(URLConstants.API_SCENARIO_RUN, JSON.toJSONString(request));
        } catch (Exception e) {
            return "requestJson不是合法JSON: " + e.getMessage();
        }
    }

    static void applyOperation(ObjectNode request, Map<?, ?> operation) {
        String op = stringValue(operation.get("op"));
        switch (op) {
            case "set_name" -> {
                require(operation, "value");
                request.put("name", stringValue(operation.get("value")));
            }
            case "set_environment" -> {
                if (operation.containsKey("environmentId")) request.put("environmentId", stringValue(operation.get("environmentId")));
                if (operation.containsKey("environmentType")) request.put("environmentType", stringValue(operation.get("environmentType")));
                if (operation.containsKey("environmentGroupId")) request.put("environmentGroupId", stringValue(operation.get("environmentGroupId")));
                if (operation.containsKey("environmentJson")) request.set("environmentJson", JSON.parseObject(JSON.toJSONString(operation.get("environmentJson")), JsonNode.class));
            }
            case "update_step" -> {
                String stepId = requiredString(operation, "stepId");
                ObjectNode step = findObjectById(request.get("scenarioDefinition"), stepId);
                if (step == null) throw new IllegalArgumentException("找不到 stepId: " + stepId);
                JsonNode changes = JSON.parseObject(JSON.toJSONString(operation.get("changes")), JsonNode.class);
                if (!changes.isObject()) throw new IllegalArgumentException("update_step.changes 必须是对象");
                step.setAll((ObjectNode) changes);
            }
            case "delete_step" -> {
                String stepId = requiredString(operation, "stepId");
                if (!removeObjectById(request.get("scenarioDefinition"), stepId)) throw new IllegalArgumentException("找不到 stepId: " + stepId);
            }
            case "add_step" -> {
                String parentStepId = requiredString(operation, "parentStepId");
                JsonNode step = JSON.parseObject(JSON.toJSONString(operation.get("step")), JsonNode.class);
                if (step == null || !step.isObject()) throw new IllegalArgumentException("add_step.step 必须是对象");
                ObjectNode parent = findObjectById(request.get("scenarioDefinition"), parentStepId);
                if (parent == null) throw new IllegalArgumentException("找不到 parentStepId: " + parentStepId);
                String arrayField = operation.containsKey("arrayField") ? stringValue(operation.get("arrayField")) : "hashTree";
                JsonNode child = parent.get(arrayField);
                ArrayNode array;
                if (child == null || !child.isArray()) {
                    array = parent.putArray(arrayField);
                } else {
                    array = (ArrayNode) child;
                }
                int index = operation.containsKey("index") ? Integer.parseInt(stringValue(operation.get("index"))) : array.size();
                if (index < 0 || index > array.size()) index = array.size();
                array.insert(index, step);
            }
            case "set_definition_field" -> {
                String path = requiredString(operation, "path");
                JsonNode value = JSON.parseObject(JSON.toJSONString(operation.get("value")), JsonNode.class);
                setByPointer(request.get("scenarioDefinition"), path, value);
            }
            default -> throw new IllegalArgumentException("不支持的 patch op: " + op);
        }
    }

    private static ObjectNode detailAsRequest(JsonNode detail, String scenarioId) {
        JsonNode data = unwrapData(detail);
        if (!data.isObject()) throw new IllegalArgumentException("场景详情不是 JSON 对象");
        ObjectNode request = (ObjectNode) data.deepCopy();
        request.put("id", scenarioId);
        // 查询接口可能返回数据库展示字段，unknown fields 对 SaveApiScenarioRequest 会被忽略。
        return request;
    }

    private static JsonNode extractScenarioDefinition(JsonNode root) {
        JsonNode data = unwrapData(root);
        JsonNode candidate;
        if (data.isObject() && data.has("scenarioDefinition")) {
            candidate = data.get("scenarioDefinition");
        } else if (root.isObject() && root.has("scenarioDefinition")) {
            candidate = root.get("scenarioDefinition");
        } else {
            candidate = data;
        }
        if (candidate != null && candidate.isTextual()) {
            try {
                return JSON.parseObject(candidate.asText(), JsonNode.class);
            } catch (Exception ignored) {
                // Keep the original node so the caller can report a useful validation error.
            }
        }
        return candidate;
    }

    private static JsonNode unwrapData(JsonNode root) {
        if (root.isObject() && root.has("data")) return root.get("data");
        return root;
    }

    private static JsonNode parseResponseJson(String raw, String prefix) {
        if (isBlank(raw)) throw new IllegalArgumentException(prefix + ": MeterSphere 返回空响应");
        try {
            return JSON.parseObject(raw, JsonNode.class);
        } catch (Exception e) {
            throw new IllegalArgumentException(prefix + ": " + raw);
        }
    }

    /**
     * MeterSphere 的场景定义采用树形结构，步骤的直接子节点挂在父节点 hashTree 下。
     * 这里只读取当前节点的 hashTree，不递归扫描步骤配置、断言、请求参数等内部 JSON。
     */
    private static java.util.List<JsonNode> getDirectChildSteps(JsonNode parent) {
        java.util.List<JsonNode> result = new java.util.ArrayList<>();
        if (parent == null || parent.isNull()) return result;
        JsonNode children = parent.path("hashTree");
        if (children.isArray()) {
            for (JsonNode child : children) {
                if (isStepNode(child)) result.add(child);
            }
        } else if (children.isObject()) {
            if (isStepNode(children)) result.add(children);
            else {
                Iterator<JsonNode> values = children.elements();
                while (values.hasNext()) {
                    JsonNode child = values.next();
                    if (isStepNode(child)) result.add(child);
                }
            }
        }
        return result;
    }

    private static boolean isStepNode(JsonNode node) {
        if (node == null || !node.isObject() || isBlank(node.path("id").asText())) return false;
        return node.has("name") || node.has("type") || node.has("testElementType")
                || node.has("elementType") || node.has("@class");
    }

    private static boolean matchesStepType(JsonNode step, String type) {
        String expected = type.trim();
        return expected.equalsIgnoreCase(step.path("type").asText())
                || expected.equalsIgnoreCase(step.path("testElementType").asText())
                || expected.equalsIgnoreCase(step.path("elementType").asText())
                || expected.equalsIgnoreCase(step.path("@class").asText());
    }

    private static Map<String, Object> summarizeStep(JsonNode step) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("stepId", step.path("id").asText());
        copyIfPresent(step, item, "name");
        copyIfPresent(step, item, "type");
        copyIfPresent(step, item, "testElementType");
        copyIfPresent(step, item, "elementType");
        copyIfPresent(step, item, "enable");
        copyIfPresent(step, item, "enabled");
        item.put("hasChildren", !getDirectChildSteps(step).isEmpty());
        item.put("childrenCount", getDirectChildSteps(step).size());
        return item;
    }

    private static void copyIfPresent(JsonNode source, Map<String, Object> target, String field) {
        if (source.has(field) && !source.get(field).isNull()) target.put(field, source.get(field));
    }

    private static ObjectNode findObjectById(JsonNode node, String id) {
        if (node == null) return null;
        if (node.isObject()) {
            JsonNode nodeId = node.get("id");
            if (nodeId != null && id.equals(nodeId.asText())) return (ObjectNode) node;
            JsonNode children = node.get("hashTree");
            if (children != null) {
                ObjectNode found = findObjectById(children, id);
                if (found != null) return found;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                ObjectNode found = findObjectById(child, id);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean removeObjectById(JsonNode node, String id) {
        if (node == null) return false;
        if (node.isArray()) {
            ArrayNode array = (ArrayNode) node;
            for (int i = 0; i < array.size(); i++) {
                JsonNode child = array.get(i);
                if (child.isObject() && id.equals(child.path("id").asText())) {
                    array.remove(i);
                    return true;
                }
                if (removeObjectById(child, id)) return true;
            }
        } else if (node.isObject()) {
            for (Map.Entry<String, JsonNode> entry : node.properties()) {
                if (removeObjectById(entry.getValue(), id)) return true;
            }
        }
        return false;
    }

    private static void setByPointer(JsonNode root, String pointer, JsonNode value) {
        if (root == null || !(root.isObject() || root.isArray())) throw new IllegalArgumentException("scenarioDefinition 不是可修改对象");
        if (pointer == null || !pointer.startsWith("/")) throw new IllegalArgumentException("path 必须使用 JSON Pointer，例如 /hashTree/0/name");
        String[] parts = pointer.substring(1).split("/", -1);
        JsonNode current = root;
        for (int i = 0; i < parts.length - 1; i++) {
            String part = parts[i].replace("~1", "/").replace("~0", "~");
            current = current.isArray() ? current.get(Integer.parseInt(part)) : current.get(part);
            if (current == null) throw new IllegalArgumentException("path 不存在: " + pointer);
        }
        String leaf = parts[parts.length - 1].replace("~1", "/").replace("~0", "~");
        if (current.isArray()) ((ArrayNode) current).set(Integer.parseInt(leaf), value);
        else if (current.isObject()) ((ObjectNode) current).set(leaf, value);
        else throw new IllegalArgumentException("path 父节点不可修改: " + pointer);
    }

    /**
     * 使用 MCP 当前配置的 AK/SK 调用 MeterSphere 已有的用户密钥校验接口，
     * 该接口与 getUser 工具使用同一身份来源，返回当前用户ID。
     */
    private static String getCurrentMeterSphereUserId() {
        String raw = MsHttpClient.get(URLConstants.USER_KEY_VALIDATE);
        try {
            ResultHolder holder = JSON.parseObject(raw, ResultHolder.class);
            if (holder == null || holder.getCode() != 200 || holder.getData() == null) {
                return null;
            }
            String userId = String.valueOf(holder.getData()).trim();
            return isBlank(userId) || "null".equalsIgnoreCase(userId) ? null : userId;
        } catch (Exception e) {
            throw new IllegalArgumentException("解析 MeterSphere 当前用户校验结果失败: " + raw, e);
        }
    }

    /**
     * 更新请求未提供 principal 时，从当前场景详情中读取并沿用原负责人。
     */
    private static String getExistingScenarioPrincipal(String scenarioId) {
        if (isBlank(scenarioId)) return null;
        String raw = MsHttpClient.get(
                URLConstants.API_SCENARIO_DETAIL + "/" + MsHttpClient.pathSegment(scenarioId));
        JsonNode detail = parseResponseJson(raw, "读取原场景负责人失败");
        JsonNode data = unwrapData(detail);
        if (data == null || !data.isObject()) return null;
        String principal = data.path("principal").asText(null);
        return isBlank(principal) ? null : principal;
    }

    private String writeScenario(String path, String requestJson, String operation) {
        if (isBlank(requestJson)) return operation + "失败: requestJson不能为空";
        try {
            JsonNode parsed = JSON.parseObject(requestJson, JsonNode.class);
            if (parsed == null || !parsed.isObject()) return operation + "失败: requestJson必须是JSON对象";
            ObjectNode request = (ObjectNode) parsed;
            if (!request.hasNonNull("projectId") || isBlank(request.path("projectId").asText())) {
                return operation + "失败: requestJson缺少 projectId";
            }
            if (!request.hasNonNull("name") || isBlank(request.path("name").asText())) {
                return operation + "失败: requestJson缺少 name";
            }
            boolean update = URLConstants.API_SCENARIO_UPDATE.equals(path) || path.endsWith("/update");
            if (update) {
                String id = request.path("id").asText("");
                if (isBlank(id)) return operation + "失败: update request 缺少 id；请使用 getApiScenario 返回的真实场景ID";
                if ("00000000-0000-0000-0000-000000000000".equalsIgnoreCase(id)) {
                    return operation + "失败: id 不能是全零 UUID。请先调用 getApiScenario 获取真实场景ID，不能使用占位ID更新";
                }
                try {
                    if (new UUID(0L, 0L).equals(UUID.fromString(id))) {
                        return operation + "失败: id 不能是全零 UUID，请使用真实场景ID";
                    }
                } catch (IllegalArgumentException ignored) {
                    // MeterSphere IDs are normally UUIDs; leave non-UUID IDs to the server for compatibility.
                }
            } else {
                // 创建时由 MeterSphere 生成场景 ID，避免 Agent 误传占位 id。
                request.remove("id");
            }

            // principal 是 MeterSphere 数据库非空字段。创建时默认使用当前 AK/SK 对应用户；
            // 更新时默认保留原场景负责人，避免无意覆盖负责人。
            if (isBlank(request.path("principal").asText(""))) {
                if (update) {
                    String existingPrincipal = getExistingScenarioPrincipal(request.path("id").asText());
                    if (isBlank(existingPrincipal)) {
                        return operation + "失败: 未能从原场景详情中读取 principal。为避免覆盖负责人，请在 requestJson 中显式提供 principal（MeterSphere 用户ID）";
                    }
                    request.put("principal", existingPrincipal);
                } else {
                    String currentUserId = getCurrentMeterSphereUserId();
                    if (isBlank(currentUserId)) {
                        return operation + "失败: 无法通过当前 AccessKey/SecretKey 获取 MeterSphere 用户ID，请检查 getUser 工具及 AK/SK 权限，或在 requestJson 中显式提供 principal";
                    }
                    request.put("principal", currentUserId);
                }
            }

            JsonNode definition = request.get("scenarioDefinition");
            if (definition == null || !definition.isObject()) {
                return operation + "失败: scenarioDefinition 必须是 JSON 对象";
            }
            validateAndNormalizeScenarioDefinition(definition);
            return MsHttpClient.postMultipartJson(path, "request", JSON.toJSONString(request));
        } catch (IllegalArgumentException e) {
            return operation + "失败: " + e.getMessage();
        } catch (Exception e) {
            return operation + "失败: requestJson不是合法JSON或提交失败: " + e.getMessage();
        }
    }

    /**
     * MeterSphere 的 MsTestElement 使用 clazzName 作为 Jackson 多态类型标识。
     * 根节点类型可以无歧义地确定为 MsScenario，因此允许自动补齐；步骤类型不猜测，
     * 缺失时在 MCP 层指出具体 JSON 路径，避免向后端提交必然无法反序列化的定义。
     */
    static void validateAndNormalizeScenarioDefinition(JsonNode definition) {
        if (definition == null || !definition.isObject()) {
            throw new IllegalArgumentException("scenarioDefinition 必须是 JSON 对象");
        }
        ObjectNode root = (ObjectNode) definition;
        String rootClass = root.path("clazzName").asText("");
        String expectedRootClass = SCENARIO_ROOT_CLASS;
        if (isBlank(rootClass)) {
            root.put("clazzName", expectedRootClass);
        } else if (!expectedRootClass.equals(rootClass)) {
            throw new IllegalArgumentException("scenarioDefinition.clazzName 应为 " + expectedRootClass + "，实际为 " + rootClass);
        }
        validateTypedChildren(root, "scenarioDefinition");
    }

    private static void validateTypedChildren(JsonNode parent, String parentPath) {
        JsonNode hashTree = parent.get("hashTree");
        if (hashTree != null && !hashTree.isNull()) {
            if (!hashTree.isArray()) throw new IllegalArgumentException(parentPath + ".hashTree 必须是数组");
            for (int i = 0; i < hashTree.size(); i++) {
                JsonNode child = hashTree.get(i);
                String childPath = parentPath + ".hashTree[" + i + "]";
                if (!child.isObject()) throw new IllegalArgumentException(childPath + " 必须是对象");
                if (isBlank(child.path("clazzName").asText(""))) {
                    String type = child.path("type").asText("未知类型");
                    String name = child.path("name").asText("");
                    throw new IllegalArgumentException(childPath + " 缺少 clazzName（type=" + type + (isBlank(name) ? "" : "，name=" + name) + "）。请从 getApiScenarioDefinition 获取同类型节点的 clazzName，不要猜测。");
                }
                validateTypedChildren(child, childPath);
            }
        }
        // authManager 本身也是 MsTestElement 多态对象，必须保留 clazzName。
        JsonNode authManager = parent.get("authManager");
        if (authManager != null && authManager.isObject() && isBlank(authManager.path("clazzName").asText(""))) {
            throw new IllegalArgumentException(parentPath + ".authManager 缺少 clazzName；请保留从 getApiScenarioDefinition 获取的认证管理器类型信息");
        }
    }

    private static void require(Map<?, ?> map, String key) {
        if (!map.containsKey(key)) throw new IllegalArgumentException("缺少字段: " + key);
    }

    private static String requiredString(Map<?, ?> map, String key) {
        require(map, key);
        String value = stringValue(map.get(key));
        if (isBlank(value)) throw new IllegalArgumentException(key + " 不能为空");
        return value;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
