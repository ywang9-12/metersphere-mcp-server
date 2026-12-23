package io.metersphere.mcp.server.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MsHttpClientTest {

    private static final String ACCESS_KEY = "0123456789abcdef";
    private static final String SECRET_KEY = "abcdef0123456789";

    private HttpServer server;

    @AfterEach
    void tearDown() {
        ServerConfigContext.clearFallback();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void retriesRoutePrefixesAndSendsCredentialsFromCurrentContext() throws IOException {
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<String> receivedAccessKey = new AtomicReference<>();
        AtomicReference<String> receivedSignature = new AtomicReference<>();
        AtomicReference<String> receivedPath = new AtomicReference<>();
        configure(exchange -> {
            attempts.incrementAndGet();
            String path = exchange.getRequestURI().getPath();
            if ("/probe".equals(path)) {
                receivedPath.set(path);
                receivedAccessKey.set(exchange.getRequestHeaders().getFirst("accessKey"));
                receivedSignature.set(exchange.getRequestHeaders().getFirst("signature"));
                respond(exchange, 200, "{\"code\":200,\"data\":\"ok\"}");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = MsHttpClient.get("/probe");

        assertThat(result).isEqualTo("{\"code\":200,\"data\":\"ok\"}");
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(receivedPath.get()).isEqualTo("/probe");
        assertThat(receivedAccessKey.get()).isEqualTo(ACCESS_KEY);
        assertThat(receivedSignature.get()).isNotBlank().isNotEqualTo(SECRET_KEY);
    }

    @Test
    void preservesMeterSphereBusinessErrorBodyOnHttp404() throws IOException {
        AtomicInteger attempts = new AtomicInteger();
        configure(exchange -> {
            attempts.incrementAndGet();
            respond(exchange, 404, "{\"code\":404,\"message\":\"资源不存在\",\"data\":null}");
        });

        String result = MsHttpClient.get("/business-not-found");

        assertThat(result)
                .contains("MeterSphere 请求失败")
                .contains("HTTP状态码：404")
                .contains("资源不存在");
        assertThat(attempts.get()).isEqualTo(1);
    }

    @Test
    void preservesServerErrorStatusAndBodyOnHttp500() throws IOException {
        AtomicInteger attempts = new AtomicInteger();
        configure(exchange -> {
            attempts.incrementAndGet();
            respond(exchange, 500,
                    "{\"status\":500,\"error\":\"Internal Server Error\",\"message\":\"Column 'principal' cannot be null\"}");
        });

        String result = MsHttpClient.get("/server-error");

        assertThat(result)
                .contains("MeterSphere 服务端错误")
                .contains("HTTP状态码：500")
                .contains("Column 'principal' cannot be null");
        assertThat(attempts.get()).isEqualTo(1);
    }

    @Test
    void reportsEmptyErrorBodyExplicitly() throws IOException {
        configure(exchange -> respond(exchange, 502, ""));

        assertThat(MsHttpClient.get("/empty-error"))
                .contains("HTTP状态码：502")
                .contains("<空响应体>");
    }

    @Test
    void normalizesBaseAddressAndRejectsUnsafeForms() {
        assertThat(MsHttpClient.normalizeBase("192.168.1.10:8081/?foo=bar#home/"))
                .isEqualTo("http://192.168.1.10:8081");
        assertThat(MsHttpClient.normalizeBase(" HTTPS://metersphere.example.test/base///?foo=bar#home "))
                .isEqualTo("https://metersphere.example.test/base");
        assertThat(MsHttpClient.normalizeBase("http://[::1]:8081/"))
                .isEqualTo("http://[::1]:8081");

        assertThatThrownBy(() -> MsHttpClient.normalizeBase(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("服务地址");
        assertThatThrownBy(() -> MsHttpClient.normalizeBase("ftp://metersphere.local"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("http");
        assertThatThrownBy(() -> MsHttpClient.normalizeBase("http://user:password@metersphere.local"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户名或密码");
    }

    @Test
    void encodesIdsAsSinglePathSegments() throws Exception {
        String id = "a/b?x=1#fragment 中文";
        String encoded = MsHttpClient.pathSegment(id);

        assertThat(encoded).doesNotContain("/", "?", "#", "+");
        assertThat(URLDecoder.decode(encoded, StandardCharsets.UTF_8)).isEqualTo(id);
    }

    @Test
    void rejectsInvalidMultipartPartName() {
        ServerConfigContext.setFallback(ServerConfig.of("http://127.0.0.1:1", ACCESS_KEY, SECRET_KEY));

        assertThat(MsHttpClient.postMultipartJson("/unused", "request\"\r\nX-Injected: 1", "{}"))
                .contains("请求失败")
                .contains("partName");
    }

    private void configure(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        ServerConfigContext.setFallback(ServerConfig.of(base, ACCESS_KEY, SECRET_KEY));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }
}
