package com.hbr.planner.server.solve;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 异步排轴求解 REST 与 SSE 接口。 */
@RestController
@RequestMapping("/api/v1/solve")
public class SolveController {

    private final SolveJobManager jobManager;

    public SolveController(SolveJobManager jobManager) {
        this.jobManager = jobManager;
    }

    /** 提交异步求解任务。 */
    @PostMapping
    public ResponseEntity<SolveSubmitResponse> submit(@RequestBody SolveJobRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(jobManager.submit(request));
    }

    /** 查询任务状态与结果。 */
    @GetMapping("/{jobId}")
    public SolveJobStatusDto status(@PathVariable String jobId) {
        return jobManager.getStatus(jobId);
    }

    /** 订阅任务进度事件流。 */
    @GetMapping(value = "/{jobId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable String jobId) {
        return jobManager.subscribe(jobId);
    }

    /** 请求取消任务。 */
    @DeleteMapping("/{jobId}")
    public SolveJobStatusDto cancel(@PathVariable String jobId) {
        return jobManager.cancel(jobId);
    }
}
