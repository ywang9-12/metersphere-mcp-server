package io.metersphere.mcp.server.mcp;

import io.metersphere.mcp.server.client.ServerConfig;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.McpTransportContextExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.mcp.McpToolUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.Map;

/**
 * 从 MCP 的 HTTP 传输上下文提取本次调用所需的 MeterSphere 连接信息。
 *
 * <p>Spring AI 会把当前 MCP transport context 放进 ToolContext 的 exchange。
 * 连接信息随单个请求的 Reactor Context / ToolContext 传递，不保存在进程级静态变量中。</p>
 */
public final class MeterSphereRequestContext {

    private static final Logger log = LoggerFactory.getLogger(MeterSphereRequestContext.class);

    public static final String HEADER_ACCESS_KEY = "accessKey";
    public static final String HEADER_SIGNATURE = "signature";
    public static final String HEADER_METERSPHERE_URL = "meterSphereUrl";

    public static final String METADATA_KEY = "metersphere.serverConfig";

    private MeterSphereRequestContext() {
    }

    /**
     * 从 HTTP 请求头构造连接信息；缺少任何必填项时返回 null。
     */
    public static ServerConfig fromHttpHeaders(HttpHeaders headers) {
        String accessKey = headers.getFirst(HEADER_ACCESS_KEY);
        String secretKey = headers.getFirst(HEADER_SIGNATURE);
        String meterSphereUrl = headers.getFirst(HEADER_METERSPHERE_URL);
        if (!StringUtils.hasText(accessKey)
                || !StringUtils.hasText(secretKey)
                || !StringUtils.hasText(meterSphereUrl)) {
            return null;
        }
        ServerConfig config = ServerConfig.of(meterSphereUrl.trim(), accessKey.trim(), secretKey.trim());
        log.info("MCP 请求收到 MeterSphere 连接信息: meterSphereUrl={}", config.meterSphereAddress());
        return config;
    }

    /**
     * 从 Spring AI 的 ToolContext 中读取本次工具调用的连接信息。
     */
    public static ServerConfig fromToolContext(ToolContext toolContext) {
        if (toolContext == null) {
            return null;
        }
        Object exchange = toolContext.getContext().get(McpToolUtils.TOOL_CONTEXT_MCP_EXCHANGE_KEY);
        if (!(exchange instanceof McpSyncServerExchange syncExchange)) {
            return null;
        }
        Object value = syncExchange.transportContext().get(METADATA_KEY);
        return value instanceof ServerConfig config ? config : null;
    }

    /**
     * 提供给 MCP Streamable HTTP transport 的请求上下文提取器。
     */
    public static McpTransportContextExtractor<ServerRequest> extractor() {
        return request -> {
            ServerConfig config = fromHttpHeaders(request.headers().asHttpHeaders());
            if (config == null) {
                return McpTransportContext.EMPTY;
            }
            return McpTransportContext.create(Map.of(METADATA_KEY, config));
        };
    }
}
