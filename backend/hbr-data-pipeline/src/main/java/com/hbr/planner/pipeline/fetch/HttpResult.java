package com.hbr.planner.pipeline.fetch;

/** HTTP 拉取结果。 */
public record HttpResult(int statusCode, byte[] body) {

    public HttpResult {
        body = body == null ? new byte[0] : body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public boolean isOk() {
        return statusCode >= 200 && statusCode < 300;
    }

    public boolean isNotFound() {
        return statusCode == 404;
    }
}
