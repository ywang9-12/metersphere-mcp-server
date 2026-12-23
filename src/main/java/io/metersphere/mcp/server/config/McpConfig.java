package io.metersphere.mcp.server.config;

import io.metersphere.mcp.server.mcp.RequestContextToolCallback;
import io.metersphere.mcp.server.tools.ApiMcpServer;
import io.metersphere.mcp.server.tools.ApiScenarioMcpServer;
import io.metersphere.mcp.server.tools.FunctionalCaseMcpServer;
import io.metersphere.mcp.server.tools.ReviewMcpServer;
import io.metersphere.mcp.server.tools.UserMcpServer;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;

@Configuration
public class McpConfig {
    /**
     * 这里的工具类是用来提供给AI使用的
     * 例如：@Tool(description = "获取指定API的文档")
     *
     * @param apiMcpServer apiDocServer
     * @return ToolCallbackProvider
     */
    @Bean
    public ToolCallbackProvider apiDocServer(ApiMcpServer apiMcpServer) {
        return requestScoped(MethodToolCallbackProvider.builder().toolObjects(apiMcpServer).build());
    }


    @Bean
    public ToolCallbackProvider apiScenarioTools(ApiScenarioMcpServer apiScenarioMcpServer) {
        return requestScoped(MethodToolCallbackProvider.builder().toolObjects(apiScenarioMcpServer).build());
    }

    @Bean
    public ToolCallbackProvider userTools(UserMcpServer userMcpServer) {
        return requestScoped(MethodToolCallbackProvider.builder().toolObjects(userMcpServer).build());
    }

    @Bean
    public ToolCallbackProvider functionalCaseTools(FunctionalCaseMcpServer functionalCaseMcpServer) {
        return requestScoped(MethodToolCallbackProvider.builder().toolObjects(functionalCaseMcpServer).build());
    }

    @Bean
    public ToolCallbackProvider reviewTools(ReviewMcpServer reviewMcpServer) {
        return requestScoped(MethodToolCallbackProvider.builder().toolObjects(reviewMcpServer).build());
    }

    private ToolCallbackProvider requestScoped(ToolCallbackProvider delegate) {
        return () -> Arrays.stream(delegate.getToolCallbacks())
                .map(RequestContextToolCallback::new)
                .toArray(ToolCallback[]::new);
    }
}
