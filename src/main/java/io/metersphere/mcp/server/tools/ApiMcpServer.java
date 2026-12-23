package io.metersphere.mcp.server.tools;

import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import io.metersphere.mcp.server.utils.JSON;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ApiMcpServer {

    private static final Logger log = LoggerFactory.getLogger(ApiMcpServer.class);

    /**
     * 列表返回的关键字段，避免每条接口都带上体积很大的 request/response JSON
     */
    private static final List<String> LIST_FIELDS = List.of(
            "id", "num", "name", "method", "path", "protocol", "modulePath", "status",
            "projectId", "projectName", "createUser", "updateTime", "tags", "description");

    /**
     * 时间字段的展示格式
     */
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    /**
     * 获取API列表
     */
    @Tool(description = "API列表获取工具，获取指定项目下的API列表信息，支持分页、关键词搜索和协议筛选。"
            + "返回精简字段：id、num、name、method、path、protocol、modulePath、status、projectId、projectName、createUser、updateTime、tags、description；"
            + "需要接口的完整请求/响应定义时，用 getApiDetail 按 id 获取")
    public String getApiList(
            @ToolParam(description = "项目ID，可以从 getUser 工具返回的 workspaceAndProject 中获取") String projectId,
            @ToolParam(description = "当前页码，默认为1", required = false) Integer current,
            @ToolParam(description = "每页大小，默认为10", required = false) Integer pageSize,
            @ToolParam(description = "搜索关键词，支持按接口名称、编号、路径模糊匹配", required = false) String keyword,
            @ToolParam(description = "API协议类型，可选值：HTTP、DUBBO、SQL、TCP，不传表示查询全部协议", required = false) String protocol) {

        if (projectId == null || projectId.isEmpty()) {
            return "Project ID不能为空，可以从 getUser 工具中获取当前用户的项目Id";
        }

        int goPage = current != null && current > 0 ? current : 1;
        int size = pageSize != null && pageSize > 0 ? Math.min(pageSize, 100) : 10;

        // MeterSphere 2.10.18 的分页参数通过路径传递
        String path = URLConstants.API_LIST + "/" + goPage + "/" + size;

        Map<String, Object> request = new LinkedHashMap<>();
        request.put("projectId", projectId);

        if (keyword != null && !keyword.isEmpty()) {
            request.put("name", keyword);
        }

        if (protocol != null && !protocol.isEmpty()) {
            request.put("protocol", protocol);
        }

        // 默认过滤掉回收站中的API
        request.put("notEqStatus", "Trash");

        // 默认按更新时间倒序
        request.put("orders", List.of(Map.of("name", "update_time", "type", "desc")));

        return compactApiList(MsHttpClient.post(path, JSON.toJSONString(request)));
    }

    /**
     * 获取API详情
     */
    @Tool(description = "API详情获取工具，通过API ID获取单个API的详细信息，包含请求参数、响应内容等信息")
    public String getApiDetail(@ToolParam(description = "API ID，可以从 getApiList 工具返回结果中获取") String apiId) {
        if (apiId == null || apiId.isEmpty()) {
            return "API ID不能为空，可以从 getApiList 工具中获取";
        }
        return MsHttpClient.get(URLConstants.API_DETAIL + "/" + MsHttpClient.pathSegment(apiId));
    }

    /**
     * 只保留接口列表的关键字段，解析失败时原样返回，避免丢失平台的错误信息
     */
    private String compactApiList(String response) {
        try {
            Map<String, Object> result = JSON.parseMap(response);
            Map<String, Object> data = asMap(result.get("data"));
            if (data == null) {
                return response;
            }

            List<Map<String, Object>> items = new ArrayList<>();
            if (data.get("listObject") instanceof List<?> list) {
                for (Object item : list) {
                    Map<String, Object> source = asMap(item);
                    if (source != null) {
                        items.add(compactApi(source));
                    }
                }
            }

            Map<String, Object> compact = new LinkedHashMap<>();
            compact.put("itemCount", data.get("itemCount"));
            compact.put("pageCount", data.get("pageCount"));
            compact.put("listObject", items);
            return JSON.toFormatJSONString(compact);
        } catch (Exception e) {
            log.warn("解析 API 列表返回失败，返回原始内容", e);
            return response;
        }
    }

    private Map<String, Object> compactApi(Map<String, Object> source) {
        Map<String, Object> compact = new LinkedHashMap<>();
        for (String field : LIST_FIELDS) {
            Object value = source.get(field);
            if (value == null) {
                continue;
            }
            if ("updateTime".equals(field)) {
                value = formatTime(value);
            }
            compact.put(field, value);
        }
        return compact;
    }

    private Object formatTime(Object value) {
        if (value instanceof Number number && number.longValue() > 0) {
            return TIME_FORMATTER.format(Instant.ofEpochMilli(number.longValue()));
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }
}
