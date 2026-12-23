package io.metersphere.mcp.server.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServerConfigContextTest {

    private static final ServerConfig FALLBACK = ServerConfig.of("http://fallback", "fallback-ak", "fallback-sk");
    private static final ServerConfig REQUEST_A = ServerConfig.of("http://a", "a-ak", "a-sk");
    private static final ServerConfig REQUEST_B = ServerConfig.of("http://nested", "nested-ak", "nested-sk");

    @AfterEach
    void clearFallback() {
        ServerConfigContext.clearFallback();
    }

    @Test
    void usesFallbackWhenNoRequestContextExists() {
        ServerConfigContext.setFallback(FALLBACK);

        assertThat(ServerConfigContext.current()).isSameAs(FALLBACK);

        ServerConfigContext.clearFallback();
        assertThat(ServerConfigContext.current()).isNull();
    }

    @Test
    void nestedScopesRestorePreviousContext() {
        ServerConfigContext.setFallback(FALLBACK);

        String result = ServerConfigContext.callWith(REQUEST_A, () -> {
            assertThat(ServerConfigContext.current()).isSameAs(REQUEST_A);
            String nested = ServerConfigContext.callWith(REQUEST_B, () -> ServerConfigContext.current().accessKey());
            assertThat(ServerConfigContext.current()).isSameAs(REQUEST_A);
            return nested + "/" + ServerConfigContext.current().accessKey();
        });

        assertThat(result).isEqualTo("nested-ak/a-ak");
        assertThat(ServerConfigContext.current()).isSameAs(FALLBACK);
    }

    @Test
    void clearsContextWhenActionThrows() {
        assertThatThrownBy(() -> ServerConfigContext.callWith(REQUEST_A, () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(ServerConfigContext.current()).isNull();
    }

    @Test
    void isolatesRequestContextsAcrossConcurrentThreads() throws Exception {
        int threadCount = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch allEntered = new CountDownLatch(threadCount);
        CountDownLatch release = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threadCount; i++) {
                String expected = "ak-" + i;
                futures.add(executor.submit(() -> ServerConfigContext.callWith(
                        ServerConfig.of("http://metersphere-" + expected, expected, "sk-" + expected),
                        () -> {
                            allEntered.countDown();
                            try {
                                if (!release.await(5, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("等待并发测试释放超时");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException("并发测试等待被中断", e);
                            }
                            return ServerConfigContext.current().accessKey();
                        })));
            }

            assertThat(allEntered.await(5, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            for (int i = 0; i < threadCount; i++) {
                assertThat(futures.get(i).get(5, TimeUnit.SECONDS)).isEqualTo("ak-" + i);
            }
        } finally {
            release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }

        assertThat(ServerConfigContext.current()).isNull();
    }
}
