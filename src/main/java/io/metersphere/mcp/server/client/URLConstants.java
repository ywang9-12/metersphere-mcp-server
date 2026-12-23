package io.metersphere.mcp.server.client;

/** MeterSphere v2.10.18-lts-hotfix API paths used by this MCP Server. */
public final class URLConstants {
    public static final String API_SERVICE_PREFIX = "/api";
    public static final String TEST_TRACK_SERVICE_PREFIX = "/test-track";

    public static final String USER_KEY_VALIDATE = "/user/key/validate";
    public static final String USER_INFO = "/user/info";
    public static final String USER_WORKSPACE_PROJECT = "/user/get/ws-pj";

    public static final String TEST_CASE_NODE_LIST = "/case/node/list";
    public static final String TEST_CASE_LIST = "/test/case/list";
    public static final String TEST_CASE_GET = "/test/case/get";
    public static final String TEST_CASE_GET_STEP = "/test/case/get/step";
    public static final String TEST_CASE_GET_SIMPLE = "/test/case/get/simple";
    public static final String TEST_CASE_REVIEW_LIST = "/test/case/review/list";
    public static final String TEST_CASE_REVIEW_GET = "/test/case/review/get";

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
