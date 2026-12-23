package io.metersphere.mcp.server.mcp;

import io.metersphere.mcp.server.client.ServerConfig;
import io.metersphere.mcp.server.client.ServerConfigContext;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpAsyncServerExchange;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.mcp.McpToolUtils;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.http.HttpHeaders;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class MeterSphereRequestContextTest {

    private static final ServerConfig CONFIG =
            ServerConfig.of("http://metersphere.local:8081", "0123456789abcdef", "abcdef0123456789");

    @AfterEach
    void clearContext() {
        ServerConfigContext.clearFallback();
    }

    @Test
    void readsAndTrimsCredentialsFromHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(MeterSphereRequestContext.HEADER_ACCESS_KEY, "  " + CONFIG.accessKey() + " ");
        headers.set(MeterSphereRequestContext.HEADER_SIGNATURE, CONFIG.secretKey());
        headers.set(MeterSphereRequestContext.HEADER_METERSPHERE_URL, " " + CONFIG.meterSphereAddress() + " ");

        assertThat(MeterSphereRequestContext.fromHttpHeaders(headers)).isEqualTo(CONFIG);
    }

    @Test
    void returnsNullWhenAnyHeaderIsMissing() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(MeterSphereRequestContext.HEADER_ACCESS_KEY, CONFIG.accessKey());
        headers.set(MeterSphereRequestContext.HEADER_SIGNATURE, CONFIG.secretKey());

        assertThat(MeterSphereRequestContext.fromHttpHeaders(headers)).isNull();
    }

    @Test
    void readsCredentialsFromMcpTransportContext() {
        ToolContext toolContext = toolContextWith(CONFIG);

        assertThat(MeterSphereRequestContext.fromToolContext(toolContext)).isSameAs(CONFIG);
    }

    @Test
    void callbackBindsCredentialsOnlyForTheDurationOfTheToolCall() {
        RecordingToolCallback delegate = new RecordingToolCallback();
        RequestContextToolCallback callback = new RequestContextToolCallback(delegate);

        String result = callback.call("{}", toolContextWith(CONFIG));

        assertThat(result).isEqualTo("ok");
        assertThat(delegate.seenConfig.get()).isSameAs(CONFIG);
        assertThat(ServerConfigContext.current()).isNull();
    }

    @Test
    void callbackKeepsStdioFallbackWhenThereIsNoRequestContext() {
        ServerConfig fallback = ServerConfig.of("http://fallback", "fallback-ak", "fallback-sk");
        ServerConfigContext.setFallback(fallback);
        RecordingToolCallback delegate = new RecordingToolCallback();
        RequestContextToolCallback callback = new RequestContextToolCallback(delegate);

        assertThat(callback.call("{}", new ToolContext(Map.of()))).isEqualTo("ok");
        assertThat(delegate.seenConfig.get()).isSameAs(fallback);
        assertThat(ServerConfigContext.current()).isSameAs(fallback);
    }

    private static ToolContext toolContextWith(ServerConfig config) {
        McpTransportContext transportContext =
                McpTransportContext.create(Map.of(MeterSphereRequestContext.METADATA_KEY, config));
        McpAsyncServerExchange asyncExchange =
                new McpAsyncServerExchange("test-session", null, null, null, transportContext);
        McpSyncServerExchange syncExchange = new McpSyncServerExchange(asyncExchange);
        return new ToolContext(Map.of(McpToolUtils.TOOL_CONTEXT_MCP_EXCHANGE_KEY, syncExchange));
    }

    private static final class RecordingToolCallback implements ToolCallback {

        private final AtomicReference<ServerConfig> seenConfig = new AtomicReference<>();

        @Override
        public ToolDefinition getToolDefinition() {
            return null;
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return ToolMetadata.builder().build();
        }

        @Override
        public String call(String toolInput) {
            return call(toolInput, null);
        }

        @Override
        public String call(String toolInput, ToolContext toolContext) {
            seenConfig.set(ServerConfigContext.current());
            return "ok";
        }
    }
}
