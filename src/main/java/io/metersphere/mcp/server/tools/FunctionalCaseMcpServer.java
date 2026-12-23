package io.metersphere.mcp.server.tools;

import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

import static io.metersphere.mcp.server.utils.JSON.toJSONString;

/**
 * MeterSphere 2.10.18-lts-hotfix 功能测试用例查询工具。
 *
 * <p>本 MCP Server 有意保持只读：不创建、不修改、不删除功能用例。
 * Agent 通过这些查询结果理解业务流程，再由 Skill 生成 API 自动化场景设计。</p>
 */
@Service
public class FunctionalCaseMcpServer {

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

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
