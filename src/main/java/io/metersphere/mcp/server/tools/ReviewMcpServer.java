package io.metersphere.mcp.server.tools;

import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import io.metersphere.mcp.server.utils.JSON;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MeterSphere 2.10.18-lts-hotfix 测试用例评审查询工具。
 */
@Service
public class ReviewMcpServer {

    @Tool(description = "查询 MeterSphere 2.10.18 项目下的测试用例评审列表。支持分页、项目ID、关键词等条件。")
    public String listReviews(
            @ToolParam(description = "项目ID") String projectId,
            @ToolParam(description = "当前页码，默认1", required = false) Integer current,
            @ToolParam(description = "每页数量，默认20", required = false) Integer pageSize,
            @ToolParam(description = "评审名称关键词，可选", required = false) String keyword) {
        if (isBlank(projectId)) {
            return "Project ID不能为空";
        }
        int page = current != null && current > 0 ? current : 1;
        int size = pageSize != null && pageSize > 0 ? Math.min(pageSize, 100) : 20;

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("projectIds", java.util.List.of(projectId));
        if (!isBlank(keyword)) {
            request.put("name", keyword);
        }
        request.put("current", page);
        request.put("pageSize", size);

        return MsHttpClient.post(
                URLConstants.TEST_CASE_REVIEW_LIST + "/" + page + "/" + size,
                JSON.toJSONString(request));
    }

    @Tool(description = "根据评审ID获取 MeterSphere 2.10.18 测试用例评审详情。")
    public String getReview(
            @ToolParam(description = "评审ID") String reviewId) {
        if (isBlank(reviewId)) {
            return "评审ID不能为空";
        }
        return MsHttpClient.get(URLConstants.TEST_CASE_REVIEW_GET + "/" + MsHttpClient.pathSegment(reviewId));
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
