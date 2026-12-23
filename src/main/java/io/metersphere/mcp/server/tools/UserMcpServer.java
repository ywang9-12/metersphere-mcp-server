package io.metersphere.mcp.server.tools;

import io.metersphere.mcp.server.client.MsHttpClient;
import io.metersphere.mcp.server.client.URLConstants;
import io.metersphere.mcp.server.tools.params.ResultHolder;
import io.metersphere.mcp.server.utils.JSON;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class UserMcpServer {

    /**
     * 获取用户基本信息
     */
    @Tool(description = "用户信息获取工具，校验AK/SK并返回当前用户信息、所属工作空间和项目列表，返回结果中的项目ID可用于 getApiList 工具")
    public String getUser() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", validate());
        result.put("user", getData(URLConstants.USER_INFO));
        result.put("workspaceAndProject", getData(URLConstants.USER_WORKSPACE_PROJECT));
        return JSON.toFormatJSONString(result);
    }

    /**
     * 验证用户身份并获取用户ID
     */
    public String validate() {
        Object userId = getData(URLConstants.USER_KEY_VALIDATE);
        return userId == null ? null : String.valueOf(userId);
    }

    /**
     * 请求MeterSphere接口并取出统一返回结构中的data部分
     *
     * @param path MeterSphere 模块内的接口路径
     * @return 接口返回的data，解析失败时返回接口的原始返回内容
     */
    private Object getData(String path) {
        String response = MsHttpClient.get(path);
        try {
            ResultHolder resultHolder = JSON.parseObject(response, ResultHolder.class);
            return resultHolder.getData();
        } catch (Exception e) {
            return response;
        }
    }
}
