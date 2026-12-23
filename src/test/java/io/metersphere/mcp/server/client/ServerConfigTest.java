package io.metersphere.mcp.server.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ServerConfigTest {

    @Test
    void redactsAccessKeyAndSecretKeyFromToString() {
        ServerConfig config = ServerConfig.of("http://metersphere.local", "access-value", "secret-value");

        assertThat(config.toString())
                .contains("metersphere.local")
                .doesNotContain("access-value", "secret-value");
        assertThat(config.accessKey()).isEqualTo("access-value");
        assertThat(config.secretKey()).isEqualTo("secret-value");
    }
}
