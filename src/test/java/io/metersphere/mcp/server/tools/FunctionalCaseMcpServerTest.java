package io.metersphere.mcp.server.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.metersphere.mcp.server.client.ServerConfig;
import io.metersphere.mcp.server.client.ServerConfigContext;
import io.metersphere.mcp.server.utils.JSON;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FunctionalCaseMcpServerTest {

    private static final String ACCESS_KEY = "0123456789abcdef";
    private static final String SECRET_KEY = "abcdef0123456789";

    private final FunctionalCaseMcpServer tools = new FunctionalCaseMcpServer();
    private HttpServer server;

    @AfterEach
    void tearDown() {
        ServerConfigContext.clearFallback();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void queriesRelationsForMultipleCasesAndFiltersByType() throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(Map.of(
                        "code", 200,
                        "data", List.of(
                                Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase",
                                        "name", "登录接口用例", "num", "1001", "projectId", "p1",
                                        "projectName", "项目A", "versionName", "v1",
                                        "createTime", 1700000000000L),
                                Map.of("testCaseId", "case-1", "testId", "sc-1", "testType", "automation",
                                        "name", "登录主流程", "num", "2001", "projectId", "p1",
                                        "projectName", "项目A", "versionName", "v1")
                        ))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-2")) {
                respond(exchange, 200, "{\"code\":200,\"data\":[]}");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.getTestCaseRelations("case-1，case-2", null, null, null, "automation");

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("caseCount").asInt()).isEqualTo(2);
        assertThat(json.path("total").asInt()).isEqualTo(1);
        JsonNode relation = json.path("relations").get(0);
        assertThat(relation.path("caseId").asText()).isEqualTo("case-1");
        assertThat(relation.path("testId").asText()).isEqualTo("sc-1");
        assertThat(relation.path("testType").asText()).isEqualTo("automation");
        assertThat(relation.path("testTypeLabel").asText()).isEqualTo("接口场景");
        assertThat(relation.path("name").asText()).isEqualTo("登录主流程");
        assertThat(json.has("errors")).isFalse();
    }

    @Test
    void getTestCaseRelationsRejectsUnknownTypeAndRequiresQuerySource() {
        assertThat(tools.getTestCaseRelations(null, null, null, null, "api"))
                .contains("请至少提供一种查询入口");
        assertThat(tools.getTestCaseRelations(" ", null, null, null, null))
                .contains("请至少提供一种查询入口");
        assertThat(tools.getTestCaseRelations("case-1", "p1", null, null, null))
                .contains("只能选一种查询入口");
        assertThatThrownBy(() -> FunctionalCaseMcpServer.parseIdList("{\"id\":\"x\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FunctionalCaseMcpServer.parseIdList(" , "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void queriesRelationsByProjectIdWithPagination() throws IOException {
        AtomicInteger listCalls = new AtomicInteger();
        startServer((exchange, path) -> {
            if (path.contains("/track/test/case/list/") && "POST".equals(exchange.getRequestMethod())) {
                listCalls.incrementAndGet();
                if (listCalls.get() == 1) {
                    // 第一页：2 条
                    respond(exchange, 200, JSON.toJSONString(Map.of(
                            "code", 200,
                            "data", Map.of("listObject", List.of(
                                    Map.of("id", "case-1", "name", "用例1"),
                                    Map.of("id", "case-2", "name", "用例2")),
                            "itemCount", 3, "pageCount", 2))));
                } else {
                    // 第二页：1 条
                    respond(exchange, 200, JSON.toJSONString(Map.of(
                            "code", 200,
                            "data", Map.of("listObject", List.of(
                                    Map.of("id", "case-3", "name", "用例3")),
                            "itemCount", 3, "pageCount", 2))));
                }
            } else if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase", "name", "接口1"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-2")) {
                respond(exchange, 200, "[]");
            } else if (path.endsWith("/track/test/case/relate/test/list/case-3")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-3", "testId", "sc-1", "testType", "automation", "name", "场景1"))));
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.getTestCaseRelations(null, "p1", null, null, null);

        assertThat(listCalls.get()).isEqualTo(2); // 分页翻了两页
        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("querySource").asText()).isEqualTo("projectId=p1");
        assertThat(json.path("caseCount").asInt()).isEqualTo(3);
        assertThat(json.path("total").asInt()).isEqualTo(2);
    }

    @Test
    void queriesRelationsByPlanIdWithoutPagination() throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1") && "GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("caseId", "case-1", "name", "计划用例1"),
                        Map.of("caseId", "case-2", "name", "计划用例2"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase", "name", "接口1"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-2")) {
                respond(exchange, 200, "[]");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.getTestCaseRelations(null, null, "plan-1", null, null);

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("querySource").asText()).isEqualTo("planId=plan-1");
        assertThat(json.path("caseCount").asInt()).isEqualTo(2);
        assertThat(json.path("total").asInt()).isEqualTo(1);
    }

    @Test
    void filtersRelationsByTestIds() throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1") && "GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("caseId", "case-1", "name", "用例1"),
                        Map.of("caseId", "case-2", "name", "用例2"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase", "name", "接口1"),
                        Map.of("testCaseId", "case-1", "testId", "sc-1", "testType", "automation", "name", "场景1"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-2")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-2", "testId", "sc-1", "testType", "automation", "name", "场景1"))));
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        // 只查关联了 sc-1 的用例，应返回 case-1 和 case-2 各一条
        String result = tools.getTestCaseRelations(null, null, "plan-1", "sc-1", null);

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("total").asInt()).isEqualTo(2);
        // case-1 的 sc-1 关联和 case-2 的 sc-1 关联
        assertThat(json.path("relations").get(0).path("testId").asText()).isEqualTo("sc-1");
        assertThat(json.path("relations").get(1).path("testId").asText()).isEqualTo("sc-1");
        // 不应返回 api-1
        assertThat(json.path("relations").toString()).doesNotContain("api-1");
    }

    @Test
    void relateSkipsExistingRelationsAndOnlyPostsNewIds() throws IOException {
        AtomicReference<String> postedBody = new AtomicReference<>();
        AtomicReference<String> postedPath = new AtomicReference<>();
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase", "name", "已有"))));
            } else if (path.endsWith("/track/test/case/relate/test/automation/case-1")
                    && "POST".equals(exchange.getRequestMethod())) {
                postedPath.set(path);
                postedBody.set(readBody(exchange));
                respond(exchange, 200, "");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.relateTestCase("case-1", "automation", "api-1, api-2");

        assertThat(postedPath.get()).endsWith("/track/test/case/relate/test/automation/case-1");
        assertThat(postedBody.get()).isEqualTo("[\"api-2\"]");
        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("testType").asText()).isEqualTo("automation");
        assertThat(json.path("related").toString()).isEqualTo("[\"api-2\"]");
        assertThat(json.path("skipped").toString()).isEqualTo("[\"api-1\"]");
        assertThat(json.path("message").asText()).isEqualTo("关联成功");
    }

    @Test
    void relateReturnsWithoutPostingWhenAllAlreadyRelated() throws IOException {
        AtomicBoolean posted = new AtomicBoolean(false);
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "sc-1", "testType", "automation"))));
            } else if (path.contains("/relate/test/automation/")) {
                posted.set(true);
                respond(exchange, 200, "");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.relateTestCase("case-1", "automation", "[\"sc-1\"]");

        assertThat(posted.get()).isFalse();
        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("related").isEmpty()).isTrue();
        assertThat(json.path("message").asText()).contains("无需重复关联");
    }

    @Test
    void relateReportsPlatformErrorWithoutThrowing() throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, "[]");
            } else if (path.contains("/relate/test/automation/")) {
                respond(exchange, 500, "{\"code\":500,\"message\":\"唯一键冲突\"}");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.relateTestCase("case-1", "automation", "sc-9");

        assertThat(result).contains("关联用例失败").contains("唯一键冲突");
    }

    @Test
    void unrelateDeletesExistingRelationsOnly() throws IOException {
        AtomicReference<String> deletedPath = new AtomicReference<>();
        AtomicBoolean usedGet = new AtomicBoolean(false);
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase"),
                        Map.of("testCaseId", "case-1", "testId", "sc-1", "testType", "automation"))));
            } else if (path.endsWith("/track/test/case/relate/delete/case-1/api-1")) {
                deletedPath.set(path);
                usedGet.set("GET".equals(exchange.getRequestMethod()));
                respond(exchange, 200, "");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.unrelateTestCase("case-1", "api-1\nmissing-9");

        assertThat(deletedPath.get()).endsWith("/track/test/case/relate/delete/case-1/api-1");
        assertThat(usedGet.get()).isTrue();
        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("removed").toString()).isEqualTo("[\"api-1\"]");
        assertThat(json.path("notFound").toString()).isEqualTo("[\"missing-9\"]");
        assertThat(json.has("failed")).isFalse();
    }

    @Test
    void exportsTestPlanCasesToXlsxWithSteps(@TempDir Path tempDir) throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1") && "GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.ofEntries(
                                Map.entry("id", "plan-row-1"),
                                Map.entry("caseId", "case-1"),
                                Map.entry("name", "登录<成功&>"),
                                Map.entry("customNum", "C-001"),
                                Map.entry("num", "1001"),
                                Map.entry("nodeId", "node-login"),
                                Map.entry("projectId", "p1"),
                                Map.entry("priority", "P0"),
                                Map.entry("caseStatus", "Underway"),
                                Map.entry("status", "Pass"),
                                Map.entry("maintainerName", "张三"),
                                Map.entry("executorName", "李四"),
                                Map.entry("tags", "[\"冒烟\",\"登录\"]")),
                        Map.ofEntries(
                                Map.entry("id", "plan-row-2"),
                                Map.entry("caseId", "case-2"),
                                Map.entry("name", "退出"),
                                Map.entry("num", "1002"),
                                Map.entry("nodeId", "node-logout"),
                                Map.entry("projectId", "p1"),
                                Map.entry("priority", "P1"),
                                Map.entry("caseStatus", "Completed"),
                                Map.entry("status", "Prepare"),
                                Map.entry("maintainer", "u-1"),
                                Map.entry("tags", "tag1")))));
            } else if (path.endsWith("/track/case/node/list/p1")) {
                // 模块树：node-login → 根/登录，node-logout → 根/退出
                List<Map<String, Object>> children = List.of(
                        Map.of("id", "node-login", "name", "登录"),
                        Map.of("id", "node-logout", "name", "退出"));
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("id", "root", "name", "根", "children", children))));
            } else if (path.endsWith("/track/test/plan/get/plan-1")) {
                respond(exchange, 200, "{\"code\":200,\"data\":{\"id\":\"plan-1\",\"name\":\"回归计划/一期\"}}");
            } else if (path.endsWith("/track/test/case/get/step/case-1")) {
                respond(exchange, 200, JSON.toJSONString(Map.of(
                        "code", 200,
                        "data", Map.of(
                                "stepModel", "STEP",
                                "prerequisite", "已登录",
                                "steps", "[{\"desc\":\"输入账号\",\"result\":\"显示输入框\"},{\"desc\":\"点击登录\",\"result\":\"登录成功\"}]"))));
            } else if (path.endsWith("/track/test/case/get/step/case-2")) {
                respond(exchange, 200, JSON.toJSONString(Map.of(
                        "code", 200,
                        "data", Map.of(
                                "stepModel", "TEXT",
                                "stepDescription", "执行退出",
                                "expectedResult", "回到首页"))));
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        Path target = tempDir.resolve("plan-cases");
        String result = tools.exportTestPlanCases("plan-1", target.toString(), true);

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("planName").asText()).isEqualTo("回归计划/一期");
        assertThat(json.path("caseCount").asInt()).isEqualTo(2);
        assertThat(json.path("caseIds").toString()).isEqualTo("[\"case-1\",\"case-2\"]");
        assertThat(json.path("includeSteps").asBoolean()).isTrue();
        assertThat(json.has("stepFetchFailures")).isFalse();

        Path exported = Path.of(json.path("file").asText());
        assertThat(exported).exists();
        assertThat(exported.getFileName().toString()).isEqualTo("plan-cases.xlsx");

        String sheet = readZipEntry(Files.readAllBytes(exported), "xl/worksheets/sheet1.xml");
        assertThat(sheet)
                .contains("用例ID")
                .contains("前置条件")
                .contains("步骤描述")
                .contains("预期结果")
                .contains("登录&lt;成功&amp;&gt;")
                .contains("根/登录")
                .contains("根/退出")
                .doesNotContain("node-login")
                .doesNotContain("node-logout")
                .contains("P0")
                .contains("进行中")
                .contains("通过")
                .contains("未开始")
                .contains("张三")
                .contains("李四")
                .contains("冒烟、登录")
                .contains("1. 输入账号")
                .contains("2. 点击登录")
                .contains("1. 显示输入框")
                .contains("2. 登录成功")
                .contains("执行退出")
                .contains("回到首页")
                .contains("已登录")
                .doesNotContain("plan-row-1");
        assertThat(readZipEntry(Files.readAllBytes(exported), "[Content_Types].xml")).contains("sheet1.xml");
        assertThat(readZipEntry(Files.readAllBytes(exported), "xl/styles.xml")).contains("patternFill");
    }

    @Test
    void exportWithoutStepsOmitsStepColumnsAndAvoidsOverwrite(@TempDir Path tempDir) throws IOException {
        AtomicBoolean stepRequested = new AtomicBoolean(false);
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(Map.of("caseId", "case-1", "name", "简单用例", "num", "1001"))));
            } else if (path.endsWith("/track/test/plan/get/plan-1")) {
                respond(exchange, 404, "Not Found");
            } else if (path.contains("/track/test/case/get/step/")) {
                stepRequested.set(true);
                respond(exchange, 200, "{}");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        Path existing = tempDir.resolve("existing.xlsx");
        Files.writeString(existing, "placeholder");
        String result = tools.exportTestPlanCases("plan-1", existing.toString(), false);

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("includeSteps").asBoolean()).isFalse();
        assertThat(stepRequested.get()).isFalse();
        assertThat(json.path("columns").toString()).doesNotContain("步骤描述");
        Path exported = Path.of(json.path("file").asText());
        assertThat(exported.getFileName().toString()).isEqualTo("existing_1.xlsx");
        assertThat(existing).hasContent("placeholder");
        String sheet = readZipEntry(Files.readAllBytes(exported), "xl/worksheets/sheet1.xml");
        assertThat(sheet).contains("简单用例").doesNotContain("步骤描述");
    }

    @Test
    void exportReportsPlatformFailure() throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1")) {
                respond(exchange, 500, "{\"code\":500,\"message\":\"无权访问测试计划\"}");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        String result = tools.exportTestPlanCases("plan-1", null, true);

        assertThat(result).contains("导出测试计划功能用例失败").contains("无权访问测试计划");
    }

    @Test
    void exportReportsConnectionRefusedClearly() {
        // 不启动 HTTP 服务，直接用 fallback 指向一个无服务监听的端口
        ServerConfigContext.setFallback(ServerConfig.of("http://127.0.0.1:1", ACCESS_KEY, SECRET_KEY));

        String result = tools.exportTestPlanCases("plan-1", null, true);

        assertThat(result).contains("导出测试计划功能用例失败");
        assertThat(result).contains("无法连接到 MeterSphere 服务");
        assertThat(result).contains("127.0.0.1:1");
        assertThat(result).contains("网络是否可达");
    }

    @Test
    void exportsPlanCaseRelationsToXlsx(@TempDir Path tempDir) throws IOException {
        startServer((exchange, path) -> {
            if (path.endsWith("/track/test/plan/case/list/all/plan-1") && "GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.ofEntries(
                                Map.entry("caseId", "case-1"),
                                Map.entry("name", "登录用例"),
                                Map.entry("num", "1001"),
                                Map.entry("nodeId", "node-login"),
                                Map.entry("projectId", "p1"),
                                Map.entry("priority", "P0"),
                                Map.entry("caseStatus", "Underway"),
                                Map.entry("status", "Pass")),
                        Map.ofEntries(
                                Map.entry("caseId", "case-2"),
                                Map.entry("name", "退出用例"),
                                Map.entry("num", "1002"),
                                Map.entry("nodeId", "node-logout"),
                                Map.entry("projectId", "p1"),
                                Map.entry("priority", "P1"),
                                Map.entry("caseStatus", "Completed"),
                                Map.entry("status", "Prepare")))));
            } else if (path.endsWith("/track/case/node/list/p1")) {
                List<Map<String, Object>> children = List.of(
                        Map.of("id", "node-login", "name", "登录"),
                        Map.of("id", "node-logout", "name", "退出"));
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("id", "root", "name", "根", "children", children))));
            } else if (path.endsWith("/track/test/plan/get/plan-1")) {
                respond(exchange, 200, "{\"code\":200,\"data\":{\"id\":\"plan-1\",\"name\":\"回归计划\"}}");
            } else if (path.endsWith("/track/test/case/relate/test/list/case-1")) {
                respond(exchange, 200, JSON.toJSONString(List.of(
                        Map.of("testCaseId", "case-1", "testId", "api-1", "testType", "testcase",
                                "name", "登录接口", "num", "2001"),
                        Map.of("testCaseId", "case-1", "testId", "sc-1", "testType", "automation",
                                "name", "登录场景", "num", "3001"))));
            } else if (path.endsWith("/track/test/case/relate/test/list/case-2")) {
                respond(exchange, 200, "[]");
            } else {
                respond(exchange, 404, "Not Found");
            }
        });

        Path target = tempDir.resolve("relations.xlsx");
        String result = tools.exportPlanCaseRelations("plan-1", target.toString());

        JsonNode json = JSON.parseObject(result, JsonNode.class);
        assertThat(json.path("planName").asText()).isEqualTo("回归计划");
        assertThat(json.path("caseCount").asInt()).isEqualTo(2);
        assertThat(json.path("relationCount").asInt()).isEqualTo(3); // case-1 有 2 条关联，case-2 有 0 条 = 3 行
        assertThat(json.path("columns").toString()).contains("关联类型标签");

        Path exported = Path.of(json.path("file").asText());
        assertThat(exported).exists();
        String sheet = readZipEntry(Files.readAllBytes(exported), "xl/worksheets/sheet1.xml");
        assertThat(sheet)
                .contains("用例ID")
                .contains("用例编号")
                .contains("用例名称")
                .contains("所属模块")
                .contains("优先级")
                .contains("用例状态")
                .contains("执行结果")
                .contains("关联类型")
                .contains("关联类型标签")
                .contains("自动化用例ID")
                .contains("自动化用例名称")
                .contains("自动化用例编号")
                .contains("登录用例")
                .contains("退出用例")
                .contains("根/登录")
                .contains("根/退出")
                .contains("P0")
                .contains("P1")
                .contains("进行中")
                .contains("已完成")
                .contains("通过")
                .contains("未开始")
                .contains("接口用例")
                .contains("接口场景")
                .contains("登录接口")
                .contains("登录场景")
                .contains("2001")
                .contains("3001");
    }

    @Test
    void parsesIdsTypesStepsTagsAndFileNames() {
        assertThat(FunctionalCaseMcpServer.parseIdList(" a, b，c; a \nd "))
                .containsExactly("a", "b", "c", "d");
        assertThat(FunctionalCaseMcpServer.parseIdList("[\"x\",\"y\"]")).containsExactly("x", "y");
        assertThatThrownBy(() -> FunctionalCaseMcpServer.parseIdList(" "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(FunctionalCaseMcpServer.normalizeTestType("UIAUTOMATION")).isEqualTo("uiAutomation");
        assertThat(FunctionalCaseMcpServer.normalizeTestType("testcase")).isEqualTo("testcase");
        assertThatThrownBy(() -> FunctionalCaseMcpServer.normalizeTestType("api"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("automation");

        assertThat(FunctionalCaseMcpServer.sanitizeFileName(" 回归/计划:一期?* . "))
                .isEqualTo("回归_计划_一期__");
        assertThat(FunctionalCaseMcpServer.normalizeTags("[\"a\",\"b\"]")).isEqualTo("a、b");
        assertThat(FunctionalCaseMcpServer.normalizeTags("普通标签")).isEqualTo("普通标签");
        assertThat(FunctionalCaseMcpServer.formatTimestamp("1700000000000")).matches("\\d{4}-\\d{2}-\\d{2} .*");
        assertThat(FunctionalCaseMcpServer.formatTimestamp("not-a-time")).isEqualTo("not-a-time");
    }

    @Test
    void formatsStepsFromJsonAndFallsBackToTextFields() {
        JsonNode jsonSteps = JSON.parseObject(
                "{\"stepModel\":\"STEP\",\"steps\":\"[{\\\"desc\\\":\\\"d1\\\",\\\"result\\\":\\\"r1\\\"},{\\\"desc\\\":\\\"d2\\\"}]\"}",
                JsonNode.class);
        FunctionalCaseMcpServer.StepText fromJson = FunctionalCaseMcpServer.formatSteps(jsonSteps);
        assertThat(fromJson.description()).isEqualTo("1. d1\n2. d2");
        assertThat(fromJson.expectedResult()).isEqualTo("1. r1");

        JsonNode textModel = JSON.parseObject(
                "{\"stepModel\":\"TEXT\",\"stepDescription\":\"文本步骤\",\"expectedResult\":\"文本预期\"}",
                JsonNode.class);
        FunctionalCaseMcpServer.StepText fromText = FunctionalCaseMcpServer.formatSteps(textModel);
        assertThat(fromText.description()).isEqualTo("文本步骤");
        assertThat(fromText.expectedResult()).isEqualTo("文本预期");

        JsonNode broken = JSON.parseObject(
                "{\"stepModel\":\"STEP\",\"steps\":\"not-json\",\"stepDescription\":\"兜底\",\"expectedResult\":\"兜底结果\"}",
                JsonNode.class);
        FunctionalCaseMcpServer.StepText fallback = FunctionalCaseMcpServer.formatSteps(broken);
        assertThat(fallback.description()).isEqualTo("兜底");
        assertThat(fallback.expectedResult()).isEqualTo("兜底结果");
    }

    // ------------------------------------------------------------------

    private interface Route {
        void handle(HttpExchange exchange, String path) throws IOException;
    }

    private void startServer(Route route) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> route.handle(exchange, exchange.getRequestURI().getPath()));
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        ServerConfigContext.setFallback(ServerConfig.of(base, ACCESS_KEY, SECRET_KEY));
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String readZipEntry(byte[] zipBytes, String name) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (name.equals(entry.getName())) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        return null;
    }
}