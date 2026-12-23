package io.metersphere.mcp.server.tools.params;

/**
 * MeterSphere 统一响应结构。
 */
public class ResultHolder {
    private int code = 200;
    private String message;
    private Object messageDetail;
    private Object data = "";

    public ResultHolder() {
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public Object getMessageDetail() {
        return messageDetail;
    }

    public void setMessageDetail(Object messageDetail) {
        this.messageDetail = messageDetail;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }
}
