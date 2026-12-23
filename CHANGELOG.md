# 变更记录

## v2.10.18-api-test.1 — 2026-12-23

首个独立仓库版本，基于 `metersphere-mcp-server-v2.10.18-api-test-write-patch-v11` 整理。

### 修复

- **修复并发请求串用 MeterSphere 凭据的问题**：移除进程级静态 `ServerConfig` 写入；自定义 MCP Streamable HTTP transport 提取每个请求的连接信息，随 `ToolContext` 传递，并在工具执行线程建立请求级作用域、执行完恢复/清理。HTTP 模式不再设置全局连接配置，stdio 兼容 fallback 仅在显式启用时使用。
- 缺少 `accessKey`、`signature` 或 `meterSphereUrl` 的 `/mcp` 请求直接返回 HTTP 401 和明确错误信息，不再先进入 MCP 处理流程后在工具内部失败。
- 读取完整 `scenarioDefinition` 的各入口统一对场景 ID 做路径段编码，避免特殊字符改变请求路径。
- 带 MeterSphere 统一响应结构（`code` + `message`/`data`）的 HTTP 404 作为业务错误透传，不会被前缀探测误吞。
- 基础地址校验拒绝非 HTTP(S) 协议、缺少主机名或内嵌用户名密码的 URL；multipart `partName` 拒绝非法字符。
- `ServerConfig.toString()` 显式脱敏 AccessKey/SecretKey；清理会暴露敏感字段默认输出的 Lombok 数据类。

### 优化

- 将原压缩包中的 `v6work` 嵌套目录提升为仓库根目录，源码、测试、构建和资源文件布局与标准 Maven 项目一致；不继承旧 `target/`、可执行 JAR、历史 diff 和相互冲突的旧说明。
- 保留 `MsHttpClient` 的网关前缀探测顺序（`/test-track` → `/api` → 空前缀）、动态签名算法和工具契约；最近成功路由改为不可变记录，仍只缓存地址与路径前缀。
- `getApiList` 的 `pageSize` 与其他分页工具一致，最大 100。
- 用 SLF4J 直接记录日志并删除自定义 `LogUtils`；Logback 改为 Spring Boot 标准的控制台 + 单文件滚动日志，默认写入相对路径 `logs/`。
- 清理无目标的 Maven Antrun 执行、无效资源目录配置及未使用依赖（Lombok、Apache HttpClient5/HttpCore5、commons-codec）；显式声明 Java 17 编译目标与项目坐标。
- `ServerConfig` 改为不可变 record；`ResultHolder` 改为无 Lombok 的普通 JavaBean。
- Dockerfile 改为 Java 17 多阶段构建、非 root 用户运行，并显式暴露 8000 端口。
- 新增 23 个自动化测试，覆盖并发上下文隔离、transport context/回调作用域、HTTP 错误透传、URL 与 multipart 校验、场景 patch 操作及 `clazzName` 校验。

### 兼容性

- 工具名称、参数约定、MeterSphere 2.10.18 接口路径、网关前缀顺序、AK/SK 签名算法保持不变。
- 保留 v9 的 `clazzName` 校验与全零 UUID 保护、v10 的 `principal` 自动填充/沿用、v11 的非 2xx 状态码与响应体透传。
- 20 个工具注册数量不变。

### 验证

- `mvn clean package` 通过：23 个测试，0 失败、0 错误。
- 本机启动打包后的 JAR，以临时 HTTP 服务模拟 MeterSphere 完成 Streamable HTTP 联调：无凭据返回 401；`initialize` / `tools/list` 正常；`tools/list` 返回 20 个工具；两个会话并发发起 24 次工具调用，每次均使用自身请求的 AccessKey。
- 未连接真实 MeterSphere 环境，因此真实平台上的创建、更新、调试和执行请求仍需在目标环境验收。
