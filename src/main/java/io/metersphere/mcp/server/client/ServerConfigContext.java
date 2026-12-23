package io.metersphere.mcp.server.client;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 将 MeterSphere 连接信息绑定到当前工具调用线程。
 *
 * <p>HTTP 模式下配置从每次 MCP 请求的请求头提取，再由
 * {@code RequestContextToolCallback} 在工具执行线程上建立作用域，执行结束后清理。
 * {@link #fallback} 仅用于 stdio 模式等没有 HTTP 请求上下文的场景。</p>
 */
public final class ServerConfigContext {

    private static final ThreadLocal<ServerConfig> CURRENT = new ThreadLocal<>();
    private static final AtomicReference<ServerConfig> FALLBACK = new AtomicReference<>();

    private ServerConfigContext() {
    }

    /**
     * 设置无请求上下文时使用的默认配置（例如 stdio 模式）。
     */
    public static void setFallback(ServerConfig config) {
        FALLBACK.set(config);
    }

    public static void clearFallback() {
        FALLBACK.set(null);
    }

    /**
     * 返回当前工具调用的连接信息；没有请求级上下文时使用 fallback。
     */
    public static ServerConfig current() {
        ServerConfig config = CURRENT.get();
        return config != null ? config : FALLBACK.get();
    }

    /**
     * 在指定连接信息下执行操作，并在结束时恢复线程原有上下文。
     */
    public static <T> T callWith(ServerConfig config, Supplier<T> action) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(action, "action");
        ServerConfig previous = CURRENT.get();
        CURRENT.set(config);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
