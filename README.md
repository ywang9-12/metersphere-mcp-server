# MeterSphere MCP Server（v2.10.18 API Test）

面向 **MeterSphere `v2.10.18-lts-hotfix`** 的 MCP Server。通过 MCP Streamable HTTP 暴露接口定义、功能用例、测试评审和接口自动化场景相关工具，让 Agent 可以读取测试资产、复用已有场景结构，并以小型 patch 修改大型 API 自动化场景。

本仓库从 `metersphere-mcp-server-v2.10.18-api-test-write-patch-v11` 整理而来，保持原有工具名称、接口路径和参数契约，作为后续迭代的独立目录。相较 v11 的主要变化见 [CHANGELOG.md](CHANGELOG.md)。

## 主要特性

- **MCP Streamable HTTP**：默认端点为 `http://localhost:8000/mcp`。
- **20 个工具**：覆盖接口定义、功能用例、测试用例评审、接口自动化场景读写和调试执行。
- **大型场景 Patch**：`patchApiScenario` 在服务端读取完整定义并合并修改，Agent 只需提交小型 operations JSON。
- **类型安全校验**：保留 MeterSphere `MsTestElement` 多态类型标识 `clazzName`，不猜测未知步骤类型。
- **负责人保护**：创建场景自动补齐当前用户 `principal`；更新场景默认沿用原负责人。
- **错误响应透传**：非 2xx 响应保留 HTTP 状态码和 MeterSphere 错误响应体。
- **请求级凭据隔离**：HTTP 模式下，每个 MCP 请求的 AK/SK/地址经 transport context 传递到工具执行线程，不会跨并发会话串用。
- **可维护性**：扁平目录、精简 Maven 依赖、统一日志配置，并内置 34 个自动化测试。

## 架构

```text
MCP Client
  │  HTTP headers: accessKey / signature / meterSphereUrl
  ▼
ApiKeyFilter ── 校验连接请求头是否完整，缺失返回 HTTP 401
  ▼
MCP Streamable HTTP
  │  transport context（当前请求的连接信息）
  ▼
RequestContextToolCallback
  │  在工具执行线程上建立请求级作用域，finally 恢复/清理
  ▼
MsHttpClient
  │  REST + 动态 MeterSphere signature
  ▼
MeterSphere v2.10.18-lts-hotfix
```

### 关于凭据隔离

Spring AI 的异步 MCP 工具会在 `boundedElastic` 线程执行，不能依赖 Servlet 线程的 `ThreadLocal`。本项目通过自定义 Streamable HTTP transport 的 `contextExtractor` 从请求头提取连接信息，随 `ToolContext` 进入工具调用，再由 `RequestContextToolCallback` 绑定到执行线程。不同 MCP 会话或并发请求之间不会共享 AccessKey/SecretKey。

`ServerConfigContext` 另有一个 fallback 入口，仅用于没有 HTTP 请求上下文时的 stdio 兼容模式。HTTP 模式不会设置全局默认凭据。

## 环境要求

- JDK 17 或更高版本（`pom.xml` 以 Java 17 为编译目标）
- Maven 3.9+
- MeterSphere `v2.10.18-lts-hotfix`

## 快速开始

```bash
# 编译并运行全部测试
mvn clean verify

# 启动服务（默认 8000 端口，MCP 端点为 /mcp）
mvn spring-boot:run
```

也可以打包后运行：

```bash
mvn clean package
java -jar target/metersphere-mcp-server-dev.jar
```

启动后日志输出到控制台，并写入 `logs/metersphere-mcp-server.log`。可通过 `--logging.file.path=/your/log/path` 或 `--server.port=8080` 覆盖默认值。

### MCP Client 连接配置

客户端连接 `/mcp` 时，在请求头中提供：

| 请求头 | 必填 | 说明 |
| --- | --- | --- |
| `accessKey` | 是 | MeterSphere AccessKey |
| `signature` | 是 | MeterSphere SecretKey（兼容历史 MCP 客户端的命名；服务端调用 MeterSphere 时会重新生成动态 signature） |
| `meterSphereUrl` | 是 | MeterSphere 平台入口，如 `http://192.168.1.10:8081`；也支持不带协议、带路径前缀的地址 |

VS Code 类客户端的 `mcp.json` 示例（字段名以客户端实际版本为准）：

```json
{
  "servers": {
    "metersphere-api-test": {
      "type": "http",
      "url": "http://localhost:8000/mcp",
      "headers": {
        "accessKey": "你的 MeterSphere AccessKey",
        "signature": "你的 MeterSphere SecretKey",
        "meterSphereUrl": "http://192.168.1.10:8081"
      }
    }
  }
}
```

注意：

- 不要把真实 AK/SK 写入仓库、日志或客户端配置提交记录。
- 凭据通过请求头传输；跨不可信网络部署 MCP Server 时应在入口启用 HTTPS。
- MCP 端点本身没有单独的用户体系，其访问权限等同于所携带的 MeterSphere 凭据权限。请按内部服务的方式做好网络隔离和入口访问控制。
- `meterSphereUrl` 由调用方提供，服务端会向该地址发起请求；如部署环境有更严格的出站限制，建议在网络层限制可访问的 MeterSphere 主机。

## MCP Tools（20 个）

### 身份与接口定义

| Tool | 说明 |
| --- | --- |
| `getUser` | 校验 AK/SK，返回当前用户、工作空间和项目列表 |
| `getApiList` | 分页查询指定项目的 API 定义，返回精简字段；默认 10 条/页，最大 100 条/页 |
| `getApiDetail` | 按 API ID 获取接口定义详情 |

### 功能测试用例与评审

| Tool | 说明 |
| --- | --- |
| `listCaseModules` | 查询功能测试用例模块树 |
| `listTestCases` | 分页查询功能测试用例，支持名称、模块、状态过滤 |
| `getTestCase` | 查询测试用例详情 |
| `getTestCaseStep` | 查询测试用例步骤及完整内容 |
| `listReviews` | 分页查询测试用例评审 |
| `getReview` | 查询评审详情 |

功能用例本身（创建/编辑/删除）保持只读；但支持查询、关联与解除其与自动化测试的关联关系。

#### 用例与自动化关联关系（test_case_test）

| Tool | 说明 |
| --- | --- |
| `getTestCaseRelations` | 查询功能用例与自动化测试的关联关系，支持一次传多个用例ID、按 testType 过滤 |
| `relateTestCase` | 为功能用例添加自动化测试关联（写入），已存在的关联自动跳过 |
| `unrelateTestCase` | 解除功能用例与自动化测试的关联（写入），只删除实际存在的关联 |

关联类型 `testType`：`testcase`=接口用例、`automation`=接口场景、`performance`=性能测试、`uiAutomation`=UI场景。ID 参数支持单个ID、逗号/分号/空白分隔或 JSON 数组字符串，单次最多 200 个。

#### 测试计划功能用例导出

| Tool | 说明 |
| --- | --- |
| `exportTestPlanCases` | 将测试计划中的功能用例导出为 Excel(.xlsx)，保存到 MCP Server 所在机器的本地磁盘 |

导出列：用例ID、用例编号、用例名称、所属模块、优先级、用例状态、计划执行结果、维护人、执行人、标签；`includeSteps=true`（默认）时额外导出前置条件、步骤描述、预期结果。未指定 `outputPath` 时写入 `<MCP Server工作目录>/exports/`，文件名带计划名与时间戳，不会覆盖已有文件。

### 接口自动化场景（读取）

| Tool | 说明 |
| --- | --- |
| `listApiScenarios` | 分页查询项目的接口自动化场景，并开启环境信息查询 |
| `getApiScenario` | 查询场景元数据、环境、版本信息；更新场景时需要其中的 `versionId` |
| `getApiScenarioDefinition` | 查询完整 `scenarioDefinition`，步骤类型信息的权威来源 |
| `listApiScenarioModules` | 查询接口自动化场景模块树 |
| `listApiScenarioSteps` | 分层、类型过滤、分页查询步骤摘要；`summary=false` 返回当前层级步骤本体（不含子树） |
| `getApiScenarioStep` | 按 `stepId` 返回单个步骤的完整 JSON |

`listApiScenarioSteps` 参数：`scenarioId`（必填）、`parentStepId`、`type`、`summary`（默认 `true`）、`current`（默认 `1`）、`pageSize`（默认 `50`，最大 `100`）。不传 `parentStepId` 查询顶层步骤；传入后只返回该步骤的直接子节点。`type` 会匹配 `type`、`testElementType`、`elementType`、`@class`。

推荐按以下顺序读取大型场景：

```text
listApiScenarios
  -> listApiScenarioSteps（先看顶层骨架）
  -> listApiScenarioSteps(parentStepId=...)
  -> getApiScenarioStep
  -> patchApiScenario
```

### 接口自动化场景（写入与执行）

| Tool | 说明 |
| --- | --- |
| `createApiScenario` | 创建场景；`principal` 未提供时自动填充当前 MeterSphere 用户 ID，创建前移除误传的 `id` |
| `updateApiScenario` | 使用真实场景 ID 和完整 `scenarioDefinition` 更新；未提供 `principal` 时读取并沿用原负责人 |
| `patchApiScenario` | 服务端读取当前场景并应用小型 operations，再提交更新；已有场景修改优先使用 |
| `debugApiScenario` | 使用 `RunDefinitionRequest` JSON 调试场景 |
| `runApiScenario` | 使用 `RunScenarioRequest` JSON 执行已保存的场景 |

#### patchApiScenario

`operationsJson` 必须包含非空 `operations` 数组。支持的 operation：

| `op` | 必填/可选字段 | 行为 |
| --- | --- | --- |
| `set_name` | `value` | 修改场景名称 |
| `set_environment` | `environmentId`、`environmentType`、`environmentGroupId`、`environmentJson` 中需要修改的字段 | 更新场景环境相关顶层字段 |
| `update_step` | `stepId`、`changes`（对象） | 将 `changes` 的顶层字段覆盖到指定步骤对象 |
| `add_step` | `parentStepId`、`step`（对象）；可选 `arrayField`（默认 `hashTree`）、`index`（默认追加） | 向指定父步骤的子节点数组插入步骤 |
| `delete_step` | `stepId` | 从场景定义树中移除指定步骤 |
| `set_definition_field` | `path`（JSON Pointer，如 `/hashTree/0/name`）、`value` | 修改 `scenarioDefinition` 中已存在的字段 |

示例：

```json
{
  "operations": [
    {"op": "set_name", "value": "订单主流程回归"},
    {"op": "update_step", "stepId": "步骤ID", "changes": {"name": "创建订单", "enable": true}},
    {"op": "set_environment", "environmentId": "环境ID", "environmentType": "ENV"}
  ]
}
```

调用方式：

```json
{
  "scenarioId": "真实场景ID",
  "operationsJson": "{\"operations\":[{\"op\":\"set_name\",\"value\":\"新名称\"}]}"
}
```

约束与保护：

- 根节点缺少 `clazzName` 时自动补为 `io.metersphere.api.dto.definition.request.MsScenario`；根节点类型错误会被拒绝。
- `hashTree` 中每个步骤和 `authManager` 多态对象的 `clazzName` 必须来自原始定义，MCP 不猜测步骤类型。缺失时返回包含 JSON 路径、步骤类型和名称的错误。
- 更新要求场景详情中存在 `versionId`；更新入口拒绝全零 UUID。
- 更新未显式提供 `principal` 且无法从原场景读取负责人时，会停止提交并要求显式提供，避免覆盖负责人。
- `patchApiScenario` 的修改只发生在 MCP Server 内存中，最终通过 MeterSphere `/api/automation/update` 提交，不直接修改后端或数据库。

## MeterSphere 路径与网关前缀

本项目按 MeterSphere 2.10.18 单体模块路径实现：

```text
/test/case/...
/case/node/...
/test/case/review/...
/api/definition/...
/api/automation/...
```

经 MeterSphere 网关或 nginx 访问时，`MsHttpClient` 会按以下顺序尝试服务前缀：

```text
/test-track
/api
（空前缀，直连模块时使用）
```

最近一次成功的“基础地址 → 前缀”映射会被缓存，后续请求优先使用；缓存不包含任何凭据。例如 `meterSphereUrl=http://192.168.1.10:8081` 时，场景详情请求通常会访问：

```text
http://192.168.1.10:8081/api/api/automation/get/{id}
```

响应处理：

- 2xx：有响应体则原样返回；空响应返回“未查到任何数据”。
- 4xx：返回 `MeterSphere 请求失败，HTTP状态码：...，错误响应体：...`。
- 5xx：返回 `MeterSphere 服务端错误，HTTP状态码：...，错误响应体：...`。
- 空错误响应体明确显示为 `<空响应体>`。
- 3xx、方法不匹配、非 JSON 的前端回退页会触发下一个前缀探测；带 MeterSphere 统一响应结构（`code` + `message`/`data`）的业务 404 会直接透传，不再误判为前缀错误。

## 配置

- `src/main/resources/application.yml`：端口、MCP Streamable HTTP、服务名称与协议版本。
- `src/main/resources/application.properties`：日志路径、stdio 开关和 stdio 模式默认连接信息（默认留空，不提交真实凭据）。
- `src/main/resources/logback-spring.xml`：控制台 + 滚动文件日志。

HTTP 模式无需在服务端预配置 MeterSphere AK/SK。stdio 兼容模式可在启动时提供 `accessKey`、`signature`、`meterSphereUrl` 配置并用 `spring.ai.mcp.server.stdio=true` 启用；当前默认部署和验证范围是 Streamable HTTP。

## 测试与验证

```bash
mvn clean verify
```

自动化测试覆盖：

- 请求级连接信息的线程隔离、嵌套恢复、异常清理与 8 线程并发；
- MCP transport context 提取、`ToolContext` 读取及工具回调作用域；
- 凭据日志脱敏、请求头缺失判断；
- HTTP 前缀探测、AK/动态签名转发、业务 404 透传、500/空错误体透传；
- 基础地址规范化与危险形式拒绝、ID 路径段编码、multipart part 名称校验；
- `patchApiScenario` 各 operation、非法 operation、`clazzName` 和多态校验；
- 用例关联关系查询/关联/解除（去重跳过、只删已存在、平台错误透传）；
- 测试计划功能用例导出（Excel 结构、步骤转换、JSON 标签、文件不覆盖、失败明细）。

仓库不包含真实 MeterSphere 环境地址或密钥，自动化测试使用本机临时 HTTP 服务模拟上游。真实平台上的最终写入/执行效果仍需在目标 MeterSphere 2.10.18 环境中用可控测试场景确认。

## 目录结构

```text
.
├── src/main/java/io/metersphere/mcp/server/
│   ├── client/       # MsHttpClient、签名、连接信息及请求上下文
│   ├── config/       # MCP 工具注册、transport 配置
│   ├── filter/       # MCP 入口请求头校验
│   ├── listener/     # stdio fallback 初始化
│   ├── mcp/          # MCP transport context 与请求级 ToolCallback
│   ├── tools/        # 24 个 MCP 工具及场景 patch 逻辑
│   └── utils/        # JSON 工具、极简 Excel 写出器
├── src/main/resources/
├── src/test/java/
├── Dockerfile
├── pom.xml
├── CHANGELOG.md
└── README.md
```

## Docker

```bash
docker build -t metersphere-mcp-server:2.10.18-api-test .
docker run --rm -p 8000:8000 metersphere-mcp-server:2.10.18-api-test
```

镜像使用 Java 17、多阶段构建和非 root 运行用户。日志写入容器内 `/app/logs`。

> AI生成
