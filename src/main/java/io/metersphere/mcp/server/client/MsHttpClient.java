package io.metersphere.mcp.server.client;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * MeterSphere HTTP 客户端。
 *
 * <p>调用方只传 MeterSphere 的模块内路径（见 {@link URLConstants}），由本类负责拼接
 * meterSphereUrl 前缀并调用平台接口。连接信息来自 {@link ServerConfigContext}，
 * 每次调用解析当前工具调用的配置，不使用进程级共享凭据。</p>
 *
 * <p>MeterSphere 网关会按 {@code Path=/{serviceId}/**} 转发，模块内路径经网关访问时
 * 需要额外带服务前缀，直连模块时则不需要。这里按网关优先顺序尝试并缓存最近一次
 * 成功的服务前缀。缓存仅保存“地址 → 路径前缀”，不保存任何凭据。</p>
 */
public class MsHttpClient {

    private static final Logger log = LoggerFactory.getLogger(MsHttpClient.class);

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final String CONTENT_TYPE_JSON = "application/json";

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private MsHttpClient() {
    }

    /**
     * 发送 GET 请求到 MeterSphere 接口。
     *
     * @param path MeterSphere 模块内的接口路径，如 /api/definition/get/{id}
     * @return 响应内容或错误信息
     */
    public static String get(String path) {
        return execute("GET", path, null);
    }

    /**
     * 发送 POST 请求到 MeterSphere 接口。
     *
     * @param path        MeterSphere 模块内的接口路径
     * @param requestBody JSON 格式的请求体字符串
     * @return 响应内容或错误信息
     */
    public static String post(String path, String requestBody) {
        return execute("POST", path, requestBody);
    }

    /**
     * 发送 multipart/form-data 请求，其中 request 是 JSON Part。
     * MeterSphere 2.10.18 的测试用例新增、接口定义新增等 Controller 使用这种形式。
     */
    public static String postMultipartJson(String path, String partName, String json) {
        try {
            ServerConfig config = validateConfig();
            String base = normalizeBase(config.meterSphereAddress());
            String boundary = "----MeterSphereMcp" + UUID.randomUUID().toString().replace("-", "");
            byte[] body = buildMultipartJson(boundary, partName, json);
            String url = base + path;

            HttpResponse<String> response;
            try {
                response = sendMultipart(url, boundary, body, config);
            } catch (IOException e) {
                log.error("请求 MeterSphere multipart 接口连接失败: url={}", url, e);
                return "无法连接到 MeterSphere 服务（" + base + "），请确认服务地址、端口及网络可达性。请求地址：" + url;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "请求失败: 请求被中断";
            }
            return format(response);
        } catch (IllegalArgumentException e) {
            log.warn("MeterSphere multipart 请求参数不合法: {}", e.getMessage());
            return "请求失败: " + e.getMessage();
        } catch (Exception e) {
            log.error("请求 MeterSphere multipart 接口失败", e);
            return "请求失败: " + e.getMessage();
        }
    }

    /**
     * 将任意值编码为单个 URL 路径段，防止 ID 中的 /、?、# 等字符改变请求路径。
     */
    public static String pathSegment(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8)
                .replace("+", "%20");
    }

    private static String execute(String method, String path, String requestBody) {
        try {
            ServerConfig config = validateConfig();
            String base = normalizeBase(config.meterSphereAddress());
            String url = base + path;

            HttpResponse<String> response;
            try {
                response = send(method, url, requestBody, config);
            } catch (IOException e) {
                log.error("请求 MeterSphere 接口连接失败: url={}", url, e);
                return "无法连接到 MeterSphere 服务（" + base + "），请确认：\n"
                        + "1. 服务地址是否正确（当前: " + base + "）\n"
                        + "2. 服务是否已启动、端口是否正确\n"
                        + "3. MCP Server 到 MeterSphere 的网络是否可达\n"
                        + "请求地址：" + url;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "请求失败: 请求被中断";
            }
            return format(response);
        } catch (IllegalArgumentException e) {
            log.warn("MeterSphere 请求参数不合法: {}", e.getMessage());
            return "请求失败: " + e.getMessage();
        } catch (Exception e) {
            log.error("请求 MeterSphere 接口失败", e);
            return "请求失败: " + e.getMessage();
        }
    }

    private static HttpResponse<String> send(String method, String url, String requestBody, ServerConfig config)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", CONTENT_TYPE_JSON)
                .header("Content-Type", CONTENT_TYPE_JSON)
                .headers(getAuthHeaders(config));

        if ("GET".equals(method)) {
            builder.GET();
        } else if (StringUtils.isNotBlank(requestBody)) {
            builder.POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));
        } else {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        }

        return HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> sendMultipart(
            String url, String boundary, byte[] body, ServerConfig config)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", CONTENT_TYPE_JSON)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .headers(getAuthHeaders(config))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static byte[] buildMultipartJson(String boundary, String partName, String json) {
        if (partName == null || !partName.matches("[A-Za-z0-9_.-]+")) {
            throw new IllegalArgumentException("multipart partName 不合法");
        }
        // request 是 JSON 表单字段，不是文件字段；不要附带 filename，
        // 避免 Servlet 容器/MultipartResolver 将其按文件 part 处理。
        String value = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + partName + "\"\r\n"
                + "Content-Type: application/json; charset=UTF-8\r\n\r\n"
                + json + "\r\n"
                + "--" + boundary + "--\r\n";
        return value.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 规范化配置的平台地址，去掉末尾斜杠以及浏览器地址栏带过来的 #、? 片段。
     * 仅允许 http/https，并拒绝在地址中内嵌用户名密码。
     */
    static String normalizeBase(String address) {
        String base = StringUtils.trimToEmpty(address);

        int fragment = base.indexOf('#');
        if (fragment > -1) {
            base = base.substring(0, fragment);
        }
        int query = base.indexOf('?');
        if (query > -1) {
            base = base.substring(0, query);
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (StringUtils.isBlank(base)) {
            throw new IllegalArgumentException("服务地址不能为空");
        }
        int schemeSeparator = base.indexOf("://");
        if (schemeSeparator > 0) {
            String scheme = base.substring(0, schemeSeparator);
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                throw new IllegalArgumentException("服务地址仅支持 http 或 https");
            }
            base = scheme.toLowerCase(Locale.ROOT) + base.substring(schemeSeparator);
        } else {
            if (base.regionMatches(true, 0, "http:", 0, 5)
                    || base.regionMatches(true, 0, "https:", 0, 6)) {
                throw new IllegalArgumentException("服务地址格式不正确: " + base);
            }
            base = "http://" + base;
        }

        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("服务地址格式不正确: " + base, e);
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("服务地址仅支持 http 或 https");
        }
        if (StringUtils.isBlank(uri.getHost())) {
            throw new IllegalArgumentException("服务地址缺少主机名: " + base);
        }
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("服务地址不能包含用户名或密码");
        }
        // 去掉尾部 /api 路径段：agent 可能传 http://host:8081/api，
        // 会导致所有前缀候选拼出 /api/xxx 或 /api/api/xxx，全部 404。
        // 去掉后由前缀候选（""、/track）负责路由，nginx 按 /track/** 转发到 test-track 服务。
        if (base.endsWith("/api")) {
            base = base.substring(0, base.length() - 4);
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
        }
        return base;
    }

    private static String format(HttpResponse<String> response) {
        int statusCode = response.statusCode();
        String body = response.body();

        if (statusCode >= HttpURLConnection.HTTP_OK && statusCode < HttpURLConnection.HTTP_MULT_CHOICE) {
            return StringUtils.isNotBlank(body) ? body : "未查到任何数据";
        }

        // 非 2xx 响应统一保留服务端响应体，尤其不能丢弃 5xx 的业务异常详情。
        // 例如 Spring 默认错误 JSON、数据库约束异常等，均原样附加到 MCP 返回内容。
        String errorBody = StringUtils.isNotBlank(body) ? body : "<空响应体>";
        if (statusCode >= HttpURLConnection.HTTP_INTERNAL_ERROR) {
            return "MeterSphere 服务端错误，HTTP状态码：" + statusCode + "，错误响应体：" + errorBody;
        }
        if (statusCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
            return "MeterSphere 请求失败，HTTP状态码：" + statusCode + "，错误响应体：" + errorBody;
        }
        return "MeterSphere 返回非成功状态，HTTP状态码：" + statusCode + "，响应体：" + errorBody;
    }

    private static ServerConfig validateConfig() {
        ServerConfig config = Optional.ofNullable(ServerConfigContext.current())
                .orElseThrow(() -> new IllegalArgumentException("当前请求缺少 MeterSphere 连接信息"));

        if (StringUtils.isAnyBlank(
                config.meterSphereAddress(),
                config.accessKey(),
                config.secretKey())) {
            throw new IllegalArgumentException("服务地址、AccessKey或SecretKey不能为空");
        }
        return config;
    }

    private static String[] getAuthHeaders(ServerConfig config) {
        try {
            return new String[]{
                    CodingUtils.ACCESS_KEY, config.accessKey(),
                    CodingUtils.SIGNATURE, CodingUtils.getSignature(config)
            };
        } catch (Exception e) {
            throw new MsAuthException("生成签名失败", e);
        }
    }

    /**
     * MeterSphere 认证异常。
     */
    public static class MsAuthException extends RuntimeException {
        public MsAuthException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
