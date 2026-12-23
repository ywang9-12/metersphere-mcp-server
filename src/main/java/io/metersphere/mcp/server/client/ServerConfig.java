package io.metersphere.mcp.server.client;

/**
 * 一次 MeterSphere 调用所使用的连接信息。
 *
 * <p>使用不可变对象承载请求级凭据，避免并发请求之间互相覆盖。记录类型默认的
 * {@code toString()} 会输出密钥，因此这里显式脱敏。</p>
 */
public record ServerConfig(String meterSphereAddress, String accessKey, String secretKey) {

    public static ServerConfig of(String meterSphereAddress, String accessKey, String secretKey) {
        return new ServerConfig(meterSphereAddress, accessKey, secretKey);
    }

    @Override
    public String toString() {
        return "ServerConfig[meterSphereAddress=" + meterSphereAddress
                + ", accessKey=<redacted>, secretKey=<redacted>]";
    }
}
