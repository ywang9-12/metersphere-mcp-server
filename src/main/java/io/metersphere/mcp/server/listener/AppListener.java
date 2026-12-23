package io.metersphere.mcp.server.listener;

import io.metersphere.mcp.server.client.ServerConfig;
import io.metersphere.mcp.server.client.ServerConfigContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * stdio 模式没有 HTTP 请求头，可从启动参数读取唯一的 MeterSphere 连接配置。
 */
@Component
class AppListener implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AppListener.class);

    @Value("${accessKey}")
    private String accessKey;

    @Value("${signature}")
    private String signature;

    @Value("${meterSphereUrl}")
    private String meterSphereUrl;

    @Value("${spring.ai.mcp.server.stdio}")
    private boolean stdio;

    @Override
    public void run(ApplicationArguments args) {
        log.info("MCP Server 初始化，stdio={}", stdio);
        if (!stdio) {
            log.info("HTTP 模式：MeterSphere 连接信息仅从每次 MCP 请求的请求头读取");
            return;
        }
        if (!StringUtils.hasText(accessKey)
                || !StringUtils.hasText(signature)
                || !StringUtils.hasText(meterSphereUrl)) {
            throw new IllegalStateException("stdio 模式需要配置 accessKey、signature、meterSphereUrl");
        }
        ServerConfigContext.setFallback(ServerConfig.of(meterSphereUrl.trim(), accessKey.trim(), signature.trim()));
        log.info("stdio 模式已加载默认 MeterSphere 连接信息，服务地址：{}", meterSphereUrl.trim());
    }
}
