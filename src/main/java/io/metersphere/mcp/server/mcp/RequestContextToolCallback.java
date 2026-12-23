package io.metersphere.mcp.server.mcp;

import io.metersphere.mcp.server.client.ServerConfig;
import io.metersphere.mcp.server.client.ServerConfigContext;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.lang.Nullable;

import java.util.Objects;

/**
 * 在工具执行的线程上建立请求级 MeterSphere 连接上下文。
 *
 * <p>Spring AI 的异步 MCP 回调在 boundedElastic 线程执行，不能依赖 Servlet 线程上的
 * ThreadLocal。这里从随调用传递的 ToolContext 取出 transport context，执行期间绑定，
 * 并在 finally 中恢复，确保并发调用不会串用 AccessKey/SecretKey。</p>
 */
public final class RequestContextToolCallback implements ToolCallback {

    private final ToolCallback delegate;

    public RequestContextToolCallback(ToolCallback delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return delegate.call(toolInput);
    }

    @Override
    public String call(String toolInput, @Nullable ToolContext toolContext) {
        ServerConfig config = MeterSphereRequestContext.fromToolContext(toolContext);
        if (config == null) {
            return delegate.call(toolInput, toolContext);
        }
        return ServerConfigContext.callWith(config, () -> delegate.call(toolInput, toolContext));
    }
}
