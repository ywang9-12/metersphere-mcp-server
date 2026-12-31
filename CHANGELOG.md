# 变更记录

## v2.10.18-api-test.12 — 2026-12-31

`getTestCaseRelations` 新增 `testIds` 参数，支持反查：某个自动化场景关联了哪些功能用例。

### 改动

- **`testIds` 参数**：可选，传自动化测试ID（接口用例/场景/性能/UI），支持逗号分隔多个或JSON数组。传入后在本地过滤关联结果，只返回 testId 在列表中的记录。典型用法：传 `planId` + `testIds=sc-1`，查出计划内哪些功能用例关联了场景 sc-1。

### 验证

- `mvn -B test` 通过：41 个测试，0 失败、0 错误（新增 `filtersRelationsByTestIds` 测试）。

## v2.10.18-api-test.11 — 2026-12-31

`exportTestPlanCases` JSON 响应中新增 `caseIds` 数组，方便 agent 后续用 caseIds 查关联。

### 改动

- **`exportTestPlanCases`**：导出时收集全部用例ID，JSON 响应新增 `caseIds` 数组（导出内部已获取全部用例，直接透传）。agent 可用 caseIds 调 `getTestCaseRelations` 查关联，或直接用 `exportPlanCaseRelations` 一步导出关联 Excel。

### 验证

- `mvn -B test` 通过：40 个测试，0 失败、0 错误。

## v2.10.18-api-test.10 — 2026-12-25

新增 `exportPlanCaseRelations` 工具：一步导出测试计划用例与自动化关联关系 Excel。

### 新增

- **`exportPlanCaseRelations`**：入参 `planId` + 可选 `outputPath`。服务端内部完成：
  1. 取计划下全部用例（GET `/track/test/plan/case/list/all/{planId}`，不分页）
  2. 按 projectId 分组调用模块树接口，将 `nodeId` 转为模块路径
  3. 逐条查 `test_case_test` 关联（GET `/track/test/case/relate/test/list/{caseId}`）
  4. 生成 Excel：用例ID、用例编号、用例名称、所属模块、优先级、用例状态、执行结果、关联类型、关联类型标签、自动化用例ID、自动化用例名称、自动化用例编号

一个用例可能关联多条自动化（多行），无关联记录的用例也导出（自动化列留空）。

### 验证

- `mvn -B test` 通过：40 个测试，0 失败、0 错误（新增 `exportsPlanCaseRelationsToXlsx` 测试，覆盖多关联/无关联/模块路径/状态标签）。

## v2.10.18-api-test.9 — 2026-12-25

优化查询关联工具（支持项目/计划入口）和导出用例"所属模块"列（nodeId → 模块路径）。

### 改动

- **`getTestCaseRelations` 增加 projectId/planId 入口**：三种查询入口互斥——caseIds（直接传用例ID）、projectId（按项目分页查询用例列表再查关联，自动翻页最多 50 页）、planId（按测试计划不分页查询用例列表再查关联）。区分了项目用例查询（分页 POST `/track/test/case/list/{page}/{size}`）和测试计划用例查询（不分页 GET `/track/test/plan/case/list/all/{planId}`）。
- **导出"所属模块"列修复**：测试计划用例列表接口只返回 `node_id`（模块ID），不返回 `node_path`（模块路径）。导出时按 projectId 分组调用模块树接口 `GET /track/case/node/list/{projectId}`，遍历树建立 `nodeId → 模块路径` 映射，导出时用路径而非 ID。

### 验证

- `mvn -B test` 通过：39 个测试，0 失败、0 错误（新增 projectId 分页查询、planId 不分页查询、导出模块路径转换测试）。

## v2.10.18-api-test.8 — 2026-12-25

重构 URL 路由：按 MeterSphere 网关规则直接带前缀，去掉运行时前缀探测。

### 改动

- **URLConstants**：所有路径常量直接带正确前缀，按 `MicroServiceName` 分组：
  - API 服务（接口定义、接口用例、自动化场景）→ `/api` 前缀（如 `/api/definition/list`、`/api/automation/list`）
  - test-track 服务（功能用例、测试计划、评审）→ `/track` 前缀（如 `/track/test/case/list`、`/track/test/plan/get`）
  - system-setting 服务（用户信息）→ 无前缀（如 `/user/info`）
- **MsHttpClient**：去掉 `PREFIX_CANDIDATES`、`RESOLVED_ROUTE`、`candidates()`、`cache()` 等前缀探测逻辑，直接 `base + path` 发请求。每个请求只发 1 次 HTTP，不再盲试多个前缀。
- **导出步骤获取**：首次失败后 `stepFetchDisabled` 跳过后续，不再对数百条用例重复发请求。

### 效果

- 每条请求从最多 4 次 HTTP（盲试前缀）降到 1 次
- 导出 100 条用例从最多 400 次请求降到 101 次（1 次列表 + 100 次步骤，步骤失败后只 2 次）
- 不再有 `/api/api/`、`/api/track/` 等双重前缀问题

### 验证

- `mvn -B test` 通过：37 个测试，0 失败、0 错误。
- 测试路径更新为带 `/track` 或 `/api` 前缀的完整路径。

## v2.10.18-api-test.7 — 2026-12-25

修复 agent 传入带 /api 后缀的地址导致全部 404，以及导出用例步骤获取无限制重试打挂服务的问题。

### 根因

1. **base URL 带 /api**：agent 传入 `http://10.246.116.155:8081/api` 作为 meterSphereUrl，`normalizeBase` 不去除尾部 `/api`，导致所有前缀候选拼出 `/api/xxx` 或 `/api/api/xxx`，全部 404。
2. **前缀候选过多**：4 个前缀候选（`""`、`/track`、`/test-track`、`/api`）对每条用例的步骤请求都发 4 次 HTTP 请求，100 条用例就是 400 次无效请求，打挂服务。
3. **步骤获取无限制重试**：导出用例时逐条获取步骤，路径错误时每条用例都重试全部前缀候选，无失败快速跳过。

### 修复

- **`normalizeBase`**：自动去掉尾部 `/api` 路径段。agent 传 `http://host:8081/api` 时规范化为 `http://host:8081`，由前缀候选负责路由。
- **`PREFIX_CANDIDATES`**：从 4 个减到 2 个（`""`、`/track`），减少无效请求。nginx 按 `/track/**` 转发到 test-track 服务，直连模块内路径作为备选。
- **导出步骤获取**：首次获取步骤失败后设置 `stepFetchDisabled` 标志，跳过后续所有用例的步骤请求，只填空列。避免路径错误时对数百条用例重复发请求。

### 验证

- `mvn -B test` 通过：37 个测试，0 失败、0 错误。
- 新增 `normalizeBase` 去 `/api` 测试；前缀候选测试更新为 2 次尝试。

## v2.10.18-api-test.6 — 2026-12-25

修复测试计划详情和计划下用例接口的路径前缀和 HTTP 方法。

### 修复

- **前缀候选缺少 `/track`**：MeterSphere 网关将 `/track/**` 路由到 test-track 服务，`/api/**` 路由到 api 服务。`PREFIX_CANDIDATES` 新增 `/track` 前缀（`URLConstants.TRACK_SERVICE_PREFIX`），候选顺序改为 `无前缀 → /track → /test-track → /api`。
- **导出用例接口路径和方法错误**：`fetchPlanCases` 原来调用 `POST /test/plan/case/list/{planId}/{page}/{size}`（分页 POST），改为正确的 `GET /test/plan/case/list/all/{planId}`（不分页 GET），对应 `TestPlanTestCaseController.getAllCases`。

### 验证

- `mvn -B test` 通过：37 个测试，0 失败、0 错误。
- 导出测试更新为 GET 方法、`/test/plan/case/list/all/{planId}` 路径、直接数组响应（不分页）。

## v2.10.18-api-test.5 — 2026-12-25

修复 MeterSphere nginx 返回 302 重定向到容器内网地址时，HttpClient 跟随重定向导致 Connection refused 的问题。

### 根因

MeterSphere 部署中 nginx/网关对外暴露 `10.246.116.155:8081`，但某些请求会返回 HTTP 302 重定向到容器内网地址（如 `172.30.10.16:8004`，Eureka 注册的 API 服务地址）。Java HttpClient 默认 `followRedirects=NORMAL`，会自动跟随重定向到内网地址，外部网络不可达，导致 `Connection refused: /172.30.10.16:8004`。

### 修复

- **`MsHttpClient.HTTP_CLIENT`**：设置 `followRedirects(HttpClient.Redirect.NEVER)`，禁用自动重定向跟随。重定向响应（3xx）会被 `isPathMismatch` 当作路径不匹配处理，继续尝试其他前缀候选，不会跳到内网地址。

### 验证

- `mvn -B test` 通过：37 个测试，0 失败、0 错误（新增 `doesNotFollowRedirectToInternalAddress` 测试，模拟 302 重定向到 `172.30.10.16:8004`，验证不跟随重定向、三个前缀候选都被尝试）。

## v2.10.18-api-test.4 — 2026-12-25

修复导出测试计划功能用例的接口路径和 HTTP 方法，调整前缀候选顺序以匹配 MeterSphere 2.10.18 真实接口。

### 修复

- **导出接口路径错误**：`exportTestPlanCases` 原来调用 `POST /test/plan/case/list/all`（不存在），改为正确的 `POST /test/plan/case/list/{planId}/{page}/{size}`（MeterSphere 2.10.18 `TestPlanTestCaseController.getTestPlanCases`），支持分页自动翻页（每页 500 条），解析 `Pager.listObject` 分页响应。
- **前缀候选顺序**：`PREFIX_CANDIDATES` 从 `/test-track → /api → 无前缀` 改为 `无前缀 → /test-track → /api`。MeterSphere 2.10.18 部署中模块内路径通常可直接访问，`/api` 前缀对 test-track 端点是错误的（是 MeterSphere v3 的路径风格），放在前面会浪费请求且可能返回误导性响应。
- **连接信息日志**：`MeterSphereRequestContext.fromHttpHeaders` 新增 INFO 日志，打印每次 MCP 请求收到的 `meterSphereUrl` 请求头值，便于排查地址来源。

### 验证

- `mvn -B test` 通过：36 个测试，0 失败、0 错误。
- 导出测试更新为分页路径 `/test/plan/case/list/plan-1/1/500` 和 `Pager.listObject` 响应格式。
- 前缀候选测试更新为验证"直连 404 → 网关前缀成功"的 2 次尝试流程。

## v2.10.18-api-test.3 — 2026-12-25

修复连接级错误（如 Connection refused）不尝试其他 URL 前缀候选的问题，改善错误提示。

### 修复

- **`MsHttpClient.execute()` / `postMultipartJson()`**：`send()` 抛出 `IOException`（如 `ConnectException: Connection refused`）时，之前被外层 catch 直接捕获返回，不会尝试下一个前缀候选（`/test-track`、`/api`、无前缀）。现在改为在循环内捕获，连接失败时记录并继续尝试下一个候选；全部失败后返回明确的"无法连接到 MeterSphere 服务"提示，列出已尝试的地址和排查建议（服务地址、端口、网络可达性）。
- **`FunctionalCaseMcpServer.isPlatformFailure()`**：新增"无法连接到"前缀识别，确保导出等工具在连接失败时正确走错误分支而非尝试解析错误文本为 JSON。

### 验证

- `mvn -B test` 通过：36 个测试，0 失败、0 错误（新增 2 个连接拒绝场景测试：`triesAllPrefixCandidatesOnConnectionRefused`、`exportReportsConnectionRefusedClearly`）。

## v2.10.18-api-test.2 — 2026-12-25

新增功能用例与自动化测试关联关系工具、测试计划功能用例导出工具（20 → 24 个工具）。

### 新增

- **`getTestCaseRelations`**：查询功能用例与自动化测试的关联关系（`test_case_test` 表），支持一次查询多个用例ID、按 `testType` 过滤；返回 `caseId`、`testType`、`testTypeLabel`、`testId`、`name`、`num`、`projectId`、`projectName`、`versionName`、`createTime`，单个用例查询失败时返回 `errors` 明细而不是整体失败。
- **`relateTestCase`**：为功能用例添加自动化测试关联（POST `/test/case/relate/test/{type}/{caseId}`）。先查询已有关联，已存在的自动跳过不重复插入；全部已关联时不发起写入请求。
- **`unrelateTestCase`**：解除功能用例与自动化测试的关联（GET `/test/case/relate/delete/{caseId}/{testId}`）。只删除实际存在的关联，返回 `removed`、`notFound`、`failed` 明细。
- **`exportTestPlanCases`**：将测试计划中的功能用例导出为 Excel(.xlsx)（POST `/test/plan/case/list/all` + GET `/test/plan/get/{planId}` + GET `/test/case/get/step/{caseId}`）。导出列含用例ID、编号、名称、模块、优先级、用例状态、计划执行结果、维护人、执行人、标签，可选前置条件、步骤描述、预期结果；状态与标签做了可读化转换；文件写入 MCP Server 所在机器本地磁盘，默认 `<工作目录>/exports/`，不覆盖已有文件。
- **`SimpleXlsxWriter`**：仅基于 JDK 的极简 OOXML 写出器（inline string、粗体表头、冻结首行、列宽估算、控制字符过滤与 32767 字符截断），避免为导出引入 POI 等重依赖。

### 兼容性

- 原有 20 个工具名称、参数约定、MeterSphere 2.10.18 接口路径和网关前缀顺序保持不变。
- 功能用例的创建/编辑/删除仍然不提供，保持只读；新增的写入仅限关联关系（`test_case_test`）的建立与解除。
- 关联类型仅接受 MeterSphere `TestCaseTestType` 枚举值：`testcase`、`automation`、`performance`、`uiAutomation`。

### 验证

- `mvn -B test` 通过：34 个测试，0 失败、0 错误。
- 使用临时 HTTP 服务模拟 MeterSphere，覆盖多用例关联查询、类型过滤、关联去重跳过、解除只删已存在、平台错误透传、导出列与步骤转换（STEP/TEXT 两种模型）、JSON 标签、文件不覆盖与失败明细。
- 生成的 .xlsx 经 zipfile + XML 解析校验：6 个 OOXML 部件全部 well-formed、单元格内容正确转义。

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

> AI生成
