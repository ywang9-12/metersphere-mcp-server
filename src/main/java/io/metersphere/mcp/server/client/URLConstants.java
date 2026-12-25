package io.metersphere.mcp.server.client;

/**
 * MeterSphere v2.10.18-lts-hotfix API paths used by this MCP Server.
 *
 * <p>路径已按 MeterSphere 网关路由规则带上前缀（见 MicroServiceName）：
 * <ul>
 *   <li>API 服务（接口定义、接口用例、自动化场景）→ /api 前缀</li>
 *   <li>test-track 服务（功能用例、测试计划、评审）→ /track 前缀</li>
 *   <li>system-setting 服务（用户信息）→ 无前缀，直连</li>
 * </ul>
 * MsHttpClient 直接 base + path，不再运行时探测前缀。</p>
 */
public final class URLConstants {

    // ---- system-setting 服务（无前缀，直连）----
    public static final String USER_KEY_VALIDATE = "/user/key/validate";
    public static final String USER_INFO = "/user/info";
    public static final String USER_WORKSPACE_PROJECT = "/user/get/ws-pj";

    // ---- test-track 服务（/track 前缀）----
    public static final String TEST_CASE_NODE_LIST = "/track/case/node/list";
    public static final String TEST_CASE_LIST = "/track/test/case/list";
    public static final String TEST_CASE_GET = "/track/test/case/get";
    public static final String TEST_CASE_GET_STEP = "/track/test/case/get/step";
    public static final String TEST_CASE_GET_SIMPLE = "/track/test/case/get/simple";
    public static final String TEST_CASE_REVIEW_LIST = "/track/test/case/review/list";
    public static final String TEST_CASE_REVIEW_GET = "/track/test/case/review/get";

    // 功能用例与自动化接口/场景关联关系（test_case_test 表）
    public static final String TEST_CASE_RELATE_TEST_LIST = "/track/test/case/relate/test/list";
    public static final String TEST_CASE_RELATE_TEST = "/track/test/case/relate/test";
    public static final String TEST_CASE_RELATE_DELETE = "/track/test/case/relate/delete";

    // 测试计划功能用例（GET /track/test/plan/case/list/all/{planId}，不分页）
    public static final String TEST_PLAN_GET = "/track/test/plan/get";
    public static final String TEST_PLAN_CASE_LIST_ALL = "/track/test/plan/case/list/all";

    // ---- API 服务（/api 前缀）----
    public static final String API_LIST = "/api/definition/list";
    public static final String API_DETAIL = "/api/definition/get";
    public static final String API_DEFINITION_ENV = "/api/definition/env";

    // v2.10.18 接口自动化场景
    public static final String API_SCENARIO_LIST = "/api/automation/list";
    public static final String API_SCENARIO_LIST_ALL = "/api/automation/list";
    public static final String API_SCENARIO_DETAIL = "/api/automation/get";
    public static final String API_SCENARIO_DEFINITION = "/api/automation/scenario-details";
    public static final String API_SCENARIO_MODULE_LIST = "/api/automation/module/list";
    public static final String API_SCENARIO_CREATE = "/api/automation/create";
    public static final String API_SCENARIO_UPDATE = "/api/automation/update";
    public static final String API_SCENARIO_DEBUG = "/api/automation/run/debug";
    public static final String API_SCENARIO_RUN = "/api/automation/run";

    private URLConstants() {}
}
