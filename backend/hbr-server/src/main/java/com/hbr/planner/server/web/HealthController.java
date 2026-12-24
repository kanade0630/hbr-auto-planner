package com.hbr.planner.server.web;

import com.hbr.planner.model.HealthStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    @GetMapping("/health")
    public HealthStatus health() {
        return new HealthStatus("UP", "hbr-auto-planner", System.getProperty("java.version"));
    }
}
