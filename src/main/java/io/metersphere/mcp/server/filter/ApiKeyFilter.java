package io.metersphere.mcp.server.filter;

import io.metersphere.mcp.server.mcp.MeterSphereRequestContext;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;

/**
 * MCP Streamable HTTP 端点入口校验。
 *
 * <p>只检查当前请求是否携带 MeterSphere 地址、AccessKey、SecretKey，不在过滤器里
 * 保存任何全局连接配置。具体凭据由后续 transport context 随请求传递到工具调用。</p>
 */
@Component
public class ApiKeyFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(ApiKeyFilter.class);

    public static final String METER_SPHERE_URL = MeterSphereRequestContext.HEADER_METERSPHERE_URL;
    public static final String API_ACCESS_KEY = MeterSphereRequestContext.HEADER_ACCESS_KEY;
    public static final String API_SIGNATURE = MeterSphereRequestContext.HEADER_SIGNATURE;

    private static final String MCP_ENDPOINT = "/mcp";
    private static final String MISSING_CREDENTIALS_MESSAGE =
            "缺少必需的 MeterSphere 连接请求头：accessKey、signature、meterSphereUrl";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest httpRequest)) {
            throw new ServletException("非HTTP请求类型");
        }
        log.debug("收到请求: {} {}", httpRequest.getMethod(), httpRequest.getRequestURI());

        if (isMcpEndpoint(httpRequest) && !hasConnectionHeaders(httpRequest)) {
            log.warn("拒绝缺少 MeterSphere 连接请求头的 MCP 请求: {}", httpRequest.getRequestURI());
            if (response instanceof HttpServletResponse httpResponse) {
                httpResponse.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                httpResponse.setCharacterEncoding(java.nio.charset.StandardCharsets.UTF_8.name());
                httpResponse.setContentType("application/json;charset=UTF-8");
                httpResponse.getWriter().write("{\"error\":\"" + MISSING_CREDENTIALS_MESSAGE + "\"}");
                return;
            }
            throw new ServletException(MISSING_CREDENTIALS_MESSAGE);
        }

        chain.doFilter(request, response);
    }

    private boolean isMcpEndpoint(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return MCP_ENDPOINT.equals(uri) || uri.startsWith(MCP_ENDPOINT + "/");
    }

    private boolean hasConnectionHeaders(HttpServletRequest request) {
        return StringUtils.hasText(request.getHeader(API_ACCESS_KEY))
                && StringUtils.hasText(request.getHeader(API_SIGNATURE))
                && StringUtils.hasText(request.getHeader(METER_SPHERE_URL));
    }

    @Override
    public void init(FilterConfig filterConfig) {
        log.info("MCP 请求连接信息校验过滤器已初始化");
    }

    @Override
    public void destroy() {
        log.info("MCP 请求连接信息校验过滤器已销毁");
    }
}
