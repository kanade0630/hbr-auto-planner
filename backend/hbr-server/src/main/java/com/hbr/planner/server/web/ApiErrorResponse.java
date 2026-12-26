package com.hbr.planner.server.web;

import java.time.Instant;

/** API 错误响应。 */
public record ApiErrorResponse(int status, String error, String message, Instant timestamp) {
}
