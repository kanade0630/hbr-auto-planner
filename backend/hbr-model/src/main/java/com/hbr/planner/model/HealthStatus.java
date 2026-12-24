package com.hbr.planner.model;

/**
 * Service health snapshot exposed by the server health endpoint.
 */
public record HealthStatus(String status, String service, String javaVersion) {
}
