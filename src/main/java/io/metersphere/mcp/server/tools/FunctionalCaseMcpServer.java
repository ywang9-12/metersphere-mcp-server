package io.metersphere.mcp.server.tools;

import com.fasterxml.jackson.databind.JsonNode;
import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import io.metersphere.mcp.server.utils.JSON;
import io.metersphere.mcp.server.utils.SimpleXlsxWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static io.metersphere.mcp.server.utils.JSON.toJSONString;

/**
 * MeterSphere 2.10.18-lts-hotfix 功能测试用例工具。
 *
 * <p>保持功能用例本身只读（不创建、不修改、不删除用例），
 * 但提供用例与自动化测试关联关系的查询/关联/解除，以及测试计划功能用例导出。</p>
 *
 * <p>关联关系对应 MeterSphere 的 {@code test_case_test} 表：test_type 取值
 * testcase=接口用例、automation=接口场景、performance=性能测试、uiAutomation=UI场景。</p>
 */
@Service
public class FunctionalCaseMcpServer {

    private static final Logger log = LoggerFactory.getLogger(FunctionalCaseMcpServer.class);

    private static final int MAX_BATCH_IDS = 200;
    private static final int MAX_FILE_NAME_LENGTH = 48;

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter OUTPUT_TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private static final Map<String, String> TEST_TYPE_LABELS = labels(
            "testcase", "接口用例",
            "automation", "接口场景",
            "performance", "性能测试",
            "uiAutomation", "UI场景");

    private static final Map<String, String> PLAN_CASE_STATUS_LABELS = labels(
            "Prepare", "未开始",
            "Pass", "通过",
            "Failure", "失败",
            "Blocking", "阻塞",
            "Skip", "跳过",
            "Underway", "进行中");

    private static final Map<String, String> CASE_STATUS_LABELS = labels(
            "Prepare", "未开始",
            "Underway", "进行中",
            "Completed", "已完成");

    private static final List<String> EXPORT_BASE_HEADERS = List.of(
            "用例ID", "用例编号", "用例名称", "所属模块", "优先级",
            "用例状态", "计划执行结果", "维护人", "执行人", "标签");

    private static final List<String> EXPORT_STEP_HEADERS = List.of("前置条件", "步骤描述", "预期结果");

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Tool(description = "查询指定 MeterSphere 项目的功能测试用例模块树。用于定位业务模块和用例范围。适用于 MeterSphere 2.10.18。")
    public String listCaseModules(
            @ToolParam(description = "MeterSphere 项目ID，可以从 getUser 返回的 workspaceAndProject 中获取") String projectId) {
        if (isBlank(projectId)) {
            return "Project ID不能为空";
        }
        return MsHttpClient.get(URLConstants.TEST_CASE_NODE_LIST + "/" + MsHttpClient.pathSegment(projectId));
    }

    @Tool(description = "查询 MeterSphere 2.10.18 指定项目下的功能测试用例。支持分页、关键词、模块ID、状态等条件。")
    public String listTestCases(
            @ToolParam(description = "项目ID") String projectId,
            @ToolParam(description = "当前页码，默认1", required = false) Integer current,
            @ToolParam(description = "每页数量，默认20，建议不超过100", required = false) Integer pageSize,
            @ToolParam(description = "用例名称关键词，可选", required = false) String keyword,
            @ToolParam(description = "模块ID，可选；可从 listCaseModules 获取", required = false) String moduleId,
            @ToolParam(description = "用例状态，可选", required = false) String status) {
        if (isBlank(projectId)) {
            return "Project ID不能为空";
        }

        int page = current != null && current > 0 ? current : 1;
        int size = pageSize != null && pageSize > 0 ? Math.min(pageSize, 100) : 20;

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("projectId", projectId);
        if (!isBlank(keyword)) {
            request.put("name", keyword);
        }
        if (!isBlank(moduleId)) {
            request.put("moduleId", moduleId);
        }
        if (!isBlank(status)) {
            request.put("status", status);
        }
        request.put("current", page);
        request.put("pageSize", size);

        return MsHttpClient.post(
                URLConstants.TEST_CASE_LIST + "/" + page + "/" + size,
                toJSONString(request));
    }

    @Tool(description = "根据测试用例ID获取 MeterSphere 2.10.18 功能测试用例详情。")
    public String getTestCase(
            @ToolParam(description = "测试用例ID，可以从 listTestCases 返回结果中获取") String caseId) {
        if (isBlank(caseId)) {
            return "测试用例ID不能为空";
        }
        return MsHttpClient.get(URLConstants.TEST_CASE_GET + "/" + MsHttpClient.pathSegment(caseId));
    }

    @Tool(description = "根据测试用例ID获取 MeterSphere 2.10.18 测试用例步骤及完整内容。用于提取业务前置条件、操作步骤和预期结果。")
    public String getTestCaseStep(
            @ToolParam(description = "测试用例ID") String caseId) {
        if (isBlank(caseId)) {
            return "测试用例ID不能为空";
        }
        return MsHttpClient.get(URLConstants.TEST_CASE_GET_STEP + "/" + MsHttpClient.pathSegment(caseId));
    }

    // ------------------------------------------------------------------
    // 关联关系
    // ------------------------------------------------------------------

    @Tool(description = "查询 MeterSphere 2.10.18 功能测试用例与自动化测试的关联关系。"
            + "数据来自 test_case_test 表，返回每条关联的 caseId、testType、testTypeLabel、testId、name、num、projectId、projectName、versionName、createTime。"
            + "支持一次查询多个功能用例，用于核对功能用例和接口用例/接口场景的关联情况。")
    public String getTestCaseRelations(
            @ToolParam(description = "功能用例ID，支持单个ID、英文逗号分隔的多个ID，或JSON数组字符串；最多200个") String caseIds,
            @ToolParam(description = "关联类型过滤，可选：testcase=接口用例，automation=接口场景，performance=性能测试，uiAutomation=UI场景", required = false) String testType) {
        if (isBlank(caseIds)) {
            return "功能用例ID不能为空";
        }
        try {
            List<String> parsedCaseIds = parseIdList(caseIds);
            String typeFilter = isBlank(testType) ? null : normalizeTestType(testType);

            List<Map<String, Object>> relations = new ArrayList<>();
            List<Map<String, Object>> errors = new ArrayList<>();
            for (String caseId : parsedCaseIds) {
                try {
                    for (JsonNode item : fetchRelations(caseId)) {
                        Map<String, Object> relation = toRelationMap(caseId, item);
                        if (typeFilter != null && !typeFilter.equals(relation.get("testType"))) {
                            continue;
                        }
                        relations.add(relation);
                    }
                } catch (IllegalArgumentException e) {
                    Map<String, Object> error = new LinkedHashMap<>();
                    error.put("caseId", caseId);
                    error.put("message", e.getMessage());
                    errors.add(error);
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("caseCount", parsedCaseIds.size());
            result.put("total", relations.size());
            result.put("relations", relations);
            if (!errors.isEmpty()) {
                result.put("errors", errors);
            }
            return JSON.toFormatJSONString(result);
        } catch (IllegalArgumentException e) {
            return "查询用例关联关系失败: " + e.getMessage();
        }
    }

    @Tool(description = "为 MeterSphere 2.10.18 功能测试用例添加自动化测试关联（写入操作，写入 test_case_test 表）。"
            + "testType 支持 testcase=接口用例、automation=接口场景、performance=性能测试、uiAutomation=UI场景；"
            + "已存在的关联会自动跳过，不重复插入。建议先用 getApiList/listApiScenarios 确认测试ID存在。")
    public String relateTestCase(
            @ToolParam(description = "功能用例ID") String caseId,
            @ToolParam(description = "关联类型：testcase=接口用例，automation=接口场景，performance=性能测试，uiAutomation=UI场景") String testType,
            @ToolParam(description = "要关联的自动化测试ID，支持英文逗号分隔的多个ID或JSON数组字符串；最多200个") String testIds) {
        if (isBlank(caseId)) {
            return "功能用例ID不能为空";
        }
        if (isBlank(testType)) {
            return "关联类型 testType 不能为空";
        }
        if (isBlank(testIds)) {
            return "关联测试ID不能为空";
        }
        try {
            String canonicalType = normalizeTestType(testType);
            List<String> requested = parseIdList(testIds);

            Set<String> existingIds = new HashSet<>();
            for (JsonNode item : fetchRelations(caseId)) {
                String existingId = text(item, "testId");
                if (!isBlank(existingId)) {
                    existingIds.add(existingId);
                }
            }

            List<String> toAdd = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            for (String testId : requested) {
                if (existingIds.contains(testId)) {
                    skipped.add(testId);
                } else {
                    toAdd.add(testId);
                }
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("caseId", caseId);
            result.put("testType", canonicalType);
            result.put("testTypeLabel", labelOf(TEST_TYPE_LABELS, canonicalType));
            result.put("requested", requested);
            if (toAdd.isEmpty()) {
                result.put("related", List.of());
                result.put("skipped", skipped);
                result.put("message", "请求的自动化测试已全部关联，无需重复关联");
                return JSON.toFormatJSONString(result);
            }

            String response = MsHttpClient.post(
                    URLConstants.TEST_CASE_RELATE_TEST + "/" + canonicalType + "/" + MsHttpClient.pathSegment(caseId),
                    JSON.toJSONString(toAdd));
            String platformError = platformError(response);
            if (platformError != null) {
                return "关联用例失败: " + platformError;
            }

            result.put("related", toAdd);
            result.put("skipped", skipped);
            result.put("message", "关联成功");
            return JSON.toFormatJSONString(result);
        } catch (IllegalArgumentException e) {
            return "关联用例失败: " + e.getMessage();
        }
    }

    @Tool(description = "解除 MeterSphere 2.10.18 功能测试用例与自动化测试（接口用例/接口场景等）的关联（写入操作，删除关联记录）。"
            + "只删除实际存在的关联，建议先用 getTestCaseRelations 确认后再调用。返回 removed、notFound、failed 明细。")
    public String unrelateTestCase(
            @ToolParam(description = "功能用例ID") String caseId,
            @ToolParam(description = "要解除关联的自动化测试ID，支持英文逗号分隔的多个ID或JSON数组字符串；最多200个") String testIds) {
        if (isBlank(caseId)) {
            return "功能用例ID不能为空";
        }
        if (isBlank(testIds)) {
            return "解除关联的测试ID不能为空";
        }
        try {
            List<String> requested = parseIdList(testIds);
            Set<String> existingIds = new HashSet<>();
            for (JsonNode item : fetchRelations(caseId)) {
                String existingId = text(item, "testId");
                if (!isBlank(existingId)) {
                    existingIds.add(existingId);
                }
            }

            List<String> removed = new ArrayList<>();
            List<String> notFound = new ArrayList<>();
            List<Map<String, Object>> failed = new ArrayList<>();
            for (String testId : requested) {
                if (!existingIds.contains(testId)) {
                    notFound.add(testId);
                    continue;
                }
                String response = MsHttpClient.get(URLConstants.TEST_CASE_RELATE_DELETE + "/"
                        + MsHttpClient.pathSegment(caseId) + "/" + MsHttpClient.pathSegment(testId));
                String platformError = platformError(response);
                if (platformError != null) {
                    Map<String, Object> failure = new LinkedHashMap<>();
                    failure.put("testId", testId);
                    failure.put("message", platformError);
                    failed.add(failure);
                    continue;
                }
                existingIds.remove(testId);
                removed.add(testId);
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("caseId", caseId);
            result.put("requested", requested);
            result.put("removed", removed);
            result.put("notFound", notFound);
            if (!failed.isEmpty()) {
                result.put("failed", failed);
            }
            return JSON.toFormatJSONString(result);
        } catch (IllegalArgumentException e) {
            return "解除关联失败: " + e.getMessage();
        }
    }

    // ------------------------------------------------------------------
    // 导出测试计划功能用例
    // ------------------------------------------------------------------

    @Tool(description = "将 MeterSphere 2.10.18 测试计划中的功能测试用例导出为 Excel(.xlsx) 文件，保存到 MCP Server 所在机器的本地磁盘。"
            + "导出列：用例ID、用例编号、用例名称、所属模块、优先级、用例状态、计划执行结果、维护人、执行人、标签；"
            + "includeSteps=true（默认）时额外导出前置条件、步骤描述、预期结果。返回文件绝对路径、用例数量与列名。")
    public String exportTestPlanCases(
            @ToolParam(description = "测试计划ID") String planId,
            @ToolParam(description = "导出文件路径（.xlsx），可选；默认保存到 <MCP Server工作目录>/exports/ 下并按计划名与时间戳命名", required = false) String outputPath,
            @ToolParam(description = "是否包含前置条件、步骤描述、预期结果，默认true", required = false) Boolean includeSteps) {
        if (isBlank(planId)) {
            return "测试计划ID不能为空";
        }
        boolean withSteps = includeSteps == null || includeSteps;
        try {
            JsonNode cases = fetchPlanCases(planId);
            String planName = fetchPlanName(planId);

            List<String> headers = new ArrayList<>(EXPORT_BASE_HEADERS);
            if (withSteps) {
                headers.addAll(EXPORT_STEP_HEADERS);
            }

            List<List<String>> rows = new ArrayList<>();
            int stepFetchFailures = 0;
            boolean stepFetchDisabled = false;
            for (JsonNode item : cases) {
                List<String> row = new ArrayList<>(headers.size());
                row.add(text(item, "caseId"));
                row.add(firstNonBlank(text(item, "customNum"), text(item, "num")));
                row.add(text(item, "name"));
                row.add(firstNonBlank(text(item, "nodePath"), text(item, "nodeId")));
                row.add(text(item, "priority"));
                row.add(labelOf(CASE_STATUS_LABELS, text(item, "caseStatus")));
                row.add(labelOf(PLAN_CASE_STATUS_LABELS, text(item, "status")));
                row.add(firstNonBlank(text(item, "maintainerName"), text(item, "maintainer")));
                row.add(firstNonBlank(text(item, "executorName"), text(item, "executor")));
                row.add(normalizeTags(text(item, "tags")));

                if (withSteps && !stepFetchDisabled) {
                    String prerequisite = "";
                    String stepDescription = "";
                    String expectedResult = "";
                    String caseId = text(item, "caseId");
                    if (!isBlank(caseId)) {
                        try {
                            JsonNode stepPayload = fetchCaseStep(caseId);
                            if (stepPayload != null) {
                                prerequisite = text(stepPayload, "prerequisite");
                                StepText steps = formatSteps(stepPayload);
                                stepDescription = steps.description();
                                expectedResult = steps.expectedResult();
                            }
                        } catch (IllegalArgumentException e) {
                            stepFetchFailures++;
                            log.warn("导出测试计划功能用例时获取步骤失败，跳过后续步骤获取: caseId={}, error={}", caseId, e.getMessage());
                            stepFetchDisabled = true;
                        }
                    }
                    row.add(prerequisite);
                    row.add(stepDescription);
                    row.add(expectedResult);
                } else if (withSteps) {
                    row.add("");
                    row.add("");
                    row.add("");
                }
                rows.add(row);
            }

            Path target = resolveOutputPath(planId, planName, outputPath);
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            SimpleXlsxWriter.write(target, headers, rows);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("planId", planId);
            result.put("planName", isBlank(planName) ? null : planName);
            result.put("caseCount", rows.size());
            result.put("includeSteps", withSteps);
            result.put("file", target.toAbsolutePath().normalize().toString());
            result.put("columns", headers);
            if (stepFetchFailures > 0) {
                result.put("stepFetchFailures", stepFetchFailures);
            }
            return JSON.toFormatJSONString(result);
        } catch (Exception e) {
            return "导出测试计划功能用例失败: " + e.getMessage();
        }
    }

    // ------------------------------------------------------------------
    // 平台调用与解析
    // ------------------------------------------------------------------

    private static List<JsonNode> fetchRelations(String caseId) {
        String raw = MsHttpClient.get(URLConstants.TEST_CASE_RELATE_TEST_LIST + "/" + MsHttpClient.pathSegment(caseId));
        if (isPlatformFailure(raw)) {
            throw new IllegalArgumentException(raw);
        }
        JsonNode payload = parsePayload(raw, "查询功能用例关联关系");
        if (payload == null || payload.isNull()) {
            return List.of();
        }
        if (!payload.isArray()) {
            throw new IllegalArgumentException("查询功能用例关联关系失败: 响应不是数组");
        }
        List<JsonNode> result = new ArrayList<>();
        payload.forEach(result::add);
        return result;
    }

    private static JsonNode fetchPlanCases(String planId) {
        // MeterSphere 2.10.18 真实接口: GET /test/plan/case/list/all/{planId}，不分页
        // 对应 TestPlanTestCaseController.getAllCases
        String raw = MsHttpClient.get(URLConstants.TEST_PLAN_CASE_LIST_ALL + "/"
                + MsHttpClient.pathSegment(planId));
        if (isPlatformFailure(raw)) {
            throw new IllegalArgumentException("获取测试计划功能用例失败: " + raw);
        }
        JsonNode payload = parsePayload(raw, "查询测试计划功能用例");
        if (payload == null || payload.isNull()) {
            return JSON.parseObject("[]", JsonNode.class);
        }
        if (!payload.isArray()) {
            throw new IllegalArgumentException("查询测试计划功能用例失败: 响应不是数组");
        }
        return payload;
    }

    private static String fetchPlanName(String planId) {
        try {
            String raw = MsHttpClient.get(URLConstants.TEST_PLAN_GET + "/" + MsHttpClient.pathSegment(planId));
            if (isPlatformFailure(raw)) {
                return null;
            }
            JsonNode payload = parsePayload(raw, "查询测试计划");
            String name = payload != null && payload.isObject() ? text(payload, "name") : "";
            return isBlank(name) ? null : name;
        } catch (RuntimeException e) {
            log.warn("查询测试计划名称失败，将使用计划ID命名导出文件: planId={}, error={}", planId, e.getMessage());
            return null;
        }
    }

    private static JsonNode fetchCaseStep(String caseId) {
        String raw = MsHttpClient.get(URLConstants.TEST_CASE_GET_STEP + "/" + MsHttpClient.pathSegment(caseId));
        if (isPlatformFailure(raw)) {
            throw new IllegalArgumentException(raw);
        }
        JsonNode payload = parsePayload(raw, "查询用例步骤");
        if (payload == null || payload.isNull() || !payload.isObject()) {
            return null;
        }
        return payload;
    }

    private static JsonNode parsePayload(String raw, String action) {
        JsonNode root;
        try {
            root = JSON.parseObject(raw, JsonNode.class);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(action + "失败: MeterSphere 返回非JSON响应: " + abbreviate(raw));
        }
        if (root == null || root.isNull()) {
            throw new IllegalArgumentException(action + "失败: MeterSphere 返回空数据");
        }
        if (root.isObject()) {
            JsonNode code = root.get("code");
            if (code != null && code.canConvertToInt() && code.asInt() != 200) {
                String message = root.path("message").asText("");
                throw new IllegalArgumentException(action + "失败: code=" + code.asText()
                        + (isBlank(message) ? "" : "，" + message));
            }
            if (root.has("data")) {
                JsonNode data = root.get("data");
                if (data.isObject() && data.has("listObject")) {
                    return data.get("listObject");
                }
                return data;
            }
            if (root.has("listObject")) {
                return root.get("listObject");
            }
        }
        return root;
    }

    private static boolean isPlatformFailure(String raw) {
        if (raw == null) {
            return true;
        }
        return raw.startsWith("MeterSphere ")
                || raw.startsWith("请求失败")
                || raw.startsWith("未找到 MeterSphere")
                || raw.startsWith("无法连接到");
    }

    /**
     * 判断平台响应是否为业务或 HTTP 错误；success（空响应、"未查到任何数据"、2xx JSON）返回 null。
     */
    private static String platformError(String raw) {
        if (isPlatformFailure(raw)) {
            return raw == null ? "空响应" : raw.trim();
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("{")) {
            try {
                JsonNode root = JSON.parseObject(trimmed, JsonNode.class);
                if (root != null && root.isObject() && root.has("code")
                        && root.get("code").canConvertToInt() && root.get("code").asInt() != 200) {
                    String message = root.path("message").asText("");
                    return "code=" + root.get("code").asText() + (isBlank(message) ? "" : "，" + message);
                }
            } catch (RuntimeException ignored) {
                // 非统一响应结构的 JSON 按成功处理，交给调用方读取业务数据。
            }
        }
        return null;
    }

    private static Map<String, Object> toRelationMap(String caseId, JsonNode item) {
        Map<String, Object> relation = new LinkedHashMap<>();
        String relationCaseId = text(item, "testCaseId");
        relation.put("caseId", isBlank(relationCaseId) ? caseId : relationCaseId);
        String type = text(item, "testType");
        relation.put("testType", type);
        relation.put("testTypeLabel", labelOf(TEST_TYPE_LABELS, type));
        relation.put("testId", text(item, "testId"));
        relation.put("name", text(item, "name"));
        relation.put("num", text(item, "num"));
        relation.put("projectId", text(item, "projectId"));
        relation.put("projectName", text(item, "projectName"));
        relation.put("versionName", text(item, "versionName"));
        String createTime = text(item, "createTime");
        if (!isBlank(createTime)) {
            relation.put("createTime", formatTimestamp(createTime));
        }
        return relation;
    }

    // ------------------------------------------------------------------
    // 参数、步骤与文件处理
    // ------------------------------------------------------------------

    /**
     * 解析 ID 列表：支持单个ID、英文/中文逗号、分号、空白分隔或 JSON 数组字符串。
     */
    static List<String> parseIdList(String raw) {
        if (isBlank(raw)) {
            throw new IllegalArgumentException("ID列表不能为空");
        }
        String value = raw.trim();
        List<String> values = new ArrayList<>();
        if (value.startsWith("[") || value.startsWith("{")) {
            JsonNode node;
            try {
                node = JSON.parseObject(value, JsonNode.class);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("ID列表不是合法的JSON: " + e.getMessage());
            }
            if (node == null || !node.isArray()) {
                throw new IllegalArgumentException("ID列表必须是JSON数组或分隔符分隔的ID");
            }
            for (JsonNode item : node) {
                if (item == null || item.isNull()) {
                    continue;
                }
                if (item.isContainerNode()) {
                    throw new IllegalArgumentException("ID列表元素必须是字符串");
                }
                String element = item.asText("").trim();
                if (!element.isEmpty()) {
                    values.add(element);
                }
            }
        } else {
            for (String part : value.split("[,，;；\\s]+")) {
                String element = part.trim();
                if (!element.isEmpty()) {
                    values.add(element);
                }
            }
        }

        LinkedHashSet<String> unique = new LinkedHashSet<>(values);
        if (unique.isEmpty()) {
            throw new IllegalArgumentException("ID列表为空");
        }
        if (unique.size() > MAX_BATCH_IDS) {
            throw new IllegalArgumentException("一次最多处理 " + MAX_BATCH_IDS + " 个ID，当前 " + unique.size() + " 个");
        }
        return new ArrayList<>(unique);
    }

    /**
     * 校验并规范化关联类型，只接受 MeterSphere TestCaseTestType 枚举值。
     */
    static String normalizeTestType(String raw) {
        if (!isBlank(raw)) {
            String value = raw.trim();
            for (String key : TEST_TYPE_LABELS.keySet()) {
                if (key.equalsIgnoreCase(value)) {
                    return key;
                }
            }
        }
        throw new IllegalArgumentException("不支持的关联类型: " + raw
                + "，可选值: testcase（接口用例）、automation（接口场景）、performance（性能测试）、uiAutomation（UI场景）");
    }

    /**
     * 将 MeterSphere 返回的用例步骤转换为导出列文本。
     * stepModel=TEXT 时使用 step_description/expected_result；否则解析 steps JSON 数组的 desc/result。
     */
    static StepText formatSteps(JsonNode stepPayload) {
        String stepModel = text(stepPayload, "stepModel");
        if ("TEXT".equalsIgnoreCase(stepModel)) {
            return new StepText(text(stepPayload, "stepDescription"), text(stepPayload, "expectedResult"));
        }
        String stepsRaw = text(stepPayload, "steps");
        if (!isBlank(stepsRaw)) {
            try {
                JsonNode array = JSON.parseObject(stepsRaw, JsonNode.class);
                if (array != null && array.isArray() && !array.isEmpty()) {
                    List<String> descriptions = new ArrayList<>();
                    List<String> results = new ArrayList<>();
                    for (int i = 0; i < array.size(); i++) {
                        JsonNode item = array.get(i);
                        String desc = text(item, "desc");
                        String result = text(item, "result");
                        if (!isBlank(desc)) {
                            descriptions.add((i + 1) + ". " + desc);
                        }
                        if (!isBlank(result)) {
                            results.add((i + 1) + ". " + result);
                        }
                    }
                    if (!descriptions.isEmpty() || !results.isEmpty()) {
                        return new StepText(String.join("\n", descriptions), String.join("\n", results));
                    }
                }
            } catch (RuntimeException ignored) {
                // 步骤 JSON 不是数组时回退到文本字段
            }
        }
        return new StepText(text(stepPayload, "stepDescription"), text(stepPayload, "expectedResult"));
    }

    static String normalizeTags(String tags) {
        if (isBlank(tags)) {
            return "";
        }
        String value = tags.trim();
        if (value.startsWith("[")) {
            try {
                JsonNode node = JSON.parseObject(value, JsonNode.class);
                if (node != null && node.isArray()) {
                    List<String> items = new ArrayList<>();
                    for (JsonNode item : node) {
                        if (item != null && !item.isNull()) {
                            String text = item.asText("").trim();
                            if (!text.isEmpty()) {
                                items.add(text);
                            }
                        }
                    }
                    return String.join("、", items);
                }
            } catch (RuntimeException ignored) {
                // 非 JSON 标签按原文本输出
            }
        }
        return value;
    }

    /**
     * 解析导出目标路径；未指定时写入 &lt;工作目录&gt;/exports，并确保不覆盖已有文件。
     */
    static Path resolveOutputPath(String planId, String planName, String outputPath) {
        String timestamp = LocalDateTime.now().format(OUTPUT_TIMESTAMP_FORMATTER);
        String baseName = "测试计划_" + sanitizeFileName(firstNonBlank(planName, planId, "plan"))
                + "_功能用例_" + timestamp + ".xlsx";
        Path target;
        if (isBlank(outputPath)) {
            target = Paths.get(System.getProperty("user.dir"), "exports", baseName);
        } else {
            target = Paths.get(outputPath.trim());
            if (!target.isAbsolute()) {
                target = Paths.get(System.getProperty("user.dir")).resolve(target);
            }
            if (Files.isDirectory(target)) {
                target = target.resolve(baseName);
            } else if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
                target = target.resolveSibling(target.getFileName() + ".xlsx");
            }
        }
        return ensureUniquePath(target);
    }

    static Path ensureUniquePath(Path path) {
        if (!Files.exists(path)) {
            return path;
        }
        Path fileName = path.getFileName();
        String name = fileName == null ? "" : fileName.toString();
        boolean xlsx = name.toLowerCase(Locale.ROOT).endsWith(".xlsx");
        String stem = xlsx ? name.substring(0, name.length() - 5) : name;
        String extension = xlsx ? name.substring(name.length() - 5) : "";
        Path parent = path.getParent();
        for (int i = 1; i <= 999; i++) {
            String candidateName = stem + "_" + i + extension;
            Path candidate = parent == null ? Paths.get(candidateName) : parent.resolve(candidateName);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("目标文件已存在且无法生成唯一文件名: " + path);
    }

    static String sanitizeFileName(String raw) {
        if (isBlank(raw)) {
            return "plan";
        }
        StringBuilder sanitized = new StringBuilder();
        for (char c : raw.trim().toCharArray()) {
            if (c < 0x20 || c == '<' || c == '>' || c == ':' || c == '"'
                    || c == '/' || c == '\\' || c == '|' || c == '?' || c == '*') {
                sanitized.append('_');
            } else {
                sanitized.append(c);
            }
        }
        String value = sanitized.toString().trim();
        while (!value.isEmpty() && (value.endsWith(".") || value.endsWith(" "))) {
            value = value.substring(0, value.length() - 1).trim();
        }
        if (value.length() > MAX_FILE_NAME_LENGTH) {
            value = value.substring(0, MAX_FILE_NAME_LENGTH).trim();
        }
        return value.isEmpty() ? "plan" : value;
    }

    static String formatTimestamp(String raw) {
        if (isBlank(raw)) {
            return "";
        }
        try {
            long millis = Long.parseLong(raw.trim());
            return TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(millis));
        } catch (NumberFormatException e) {
            return raw;
        }
    }

    static String text(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            return "";
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return "";
        }
        if (value.isTextual()) {
            return value.asText("");
        }
        if (value.isNumber() || value.isBoolean()) {
            return value.asText();
        }
        return value.toString();
    }

    private static String labelOf(Map<String, String> labels, String raw) {
        if (isBlank(raw)) {
            return "";
        }
        String value = raw.trim();
        String label = labels.get(value);
        if (label != null) {
            return label;
        }
        for (Map.Entry<String, String> entry : labels.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(value)) {
                return entry.getValue();
            }
        }
        return value;
    }

    private static String firstNonBlank(String... values) {
        if (values != null) {
            for (String value : values) {
                if (!isBlank(value)) {
                    return value;
                }
            }
        }
        return "";
    }

    private static String abbreviate(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        return value.length() > 300 ? value.substring(0, 300) + "..." : value;
    }

    private static Map<String, String> labels(String... keyValues) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    /**
     * 导出的一行用例步骤文本。
     */
    record StepText(String description, String expectedResult) {
    }
}