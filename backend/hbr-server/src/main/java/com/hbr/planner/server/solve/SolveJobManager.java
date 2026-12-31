package com.hbr.planner.server.solve;

import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.solver.RotationSolver;
import com.hbr.planner.solver.SolveProgress;
import com.hbr.planner.solver.SolveRequest;
import com.hbr.planner.solver.SolveResult;
import com.hbr.planner.solver.SolveOptions;
import com.hbr.planner.simulator.BattleContext;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 管理异步求解任务的生命周期、取消与 SSE 订阅。 */
@Component
public class SolveJobManager {

    private static final Logger log = LoggerFactory.getLogger(SolveJobManager.class);
    private static final long CLEANUP_INTERVAL_SECONDS = 60L;
    private static final long HEARTBEAT_INTERVAL_SECONDS = 15L;
    private static final String EVENT_PROGRESS = "progress";
    private static final String EVENT_COMPLETED = "completed";
    private static final String EVENT_CANCELLED = "cancelled";
    private static final String EVENT_FAILED = "failed";

    private final ConcurrentHashMap<String, SolveJob> jobs = new ConcurrentHashMap<>();
    private final BattleContextAssembler contextAssembler;
    private final RotationSolver rotationSolver;
    private final Duration jobTtl;
    private final Duration sseTimeout;
    private final ExecutorService dispatcher;
    private final ScheduledExecutorService scheduler;

    public SolveJobManager(
            BattleContextAssembler contextAssembler,
            RotationSolver rotationSolver,
            @Value("${hbr.solver.job-ttl:PT30M}") Duration jobTtl,
            @Value("${hbr.solver.sse-timeout:PT5M}") Duration sseTimeout) {
        if (jobTtl == null || jobTtl.isZero() || jobTtl.isNegative()) {
            throw new IllegalArgumentException("求解任务保留时长必须为正数");
        }
        if (sseTimeout == null || sseTimeout.isZero() || sseTimeout.isNegative()) {
            throw new IllegalArgumentException("SSE 超时时间必须为正数");
        }
        this.contextAssembler = contextAssembler;
        this.rotationSolver = rotationSolver;
        this.jobTtl = jobTtl;
        this.sseTimeout = sseTimeout;
        this.dispatcher = Executors.newCachedThreadPool(daemonThreadFactory("hbr-solve-dispatcher-"));
        this.scheduler = Executors.newSingleThreadScheduledExecutor(daemonThreadFactory("hbr-solve-scheduler-"));
        this.scheduler.scheduleAtFixedRate(
                this::runCleanupSafely,
                CLEANUP_INTERVAL_SECONDS,
                CLEANUP_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
        this.scheduler.scheduleAtFixedRate(
                this::sendHeartbeatsSafely,
                HEARTBEAT_INTERVAL_SECONDS,
                HEARTBEAT_INTERVAL_SECONDS,
                TimeUnit.SECONDS);
    }

    /** 提交异步求解任务，同步完成参数校验与上下文装配。 */
    public SolveSubmitResponse submit(SolveJobRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("求解请求不能为空");
        }
        pruneExpiredJobs();
        int defaultTurns = SolveJobRequest.defaultTurns(request.setup());
        var options = request.toSolveOptions(defaultTurns);
        BattleSetupRequest setup = request.setup();
        // 未显式指定 setup.maxTurns 时，以目标回合数作为回退，避免超过默认 10 回合的求解被截断；同时保留协战配置、受击伤害与概率求值口径。
        if (setup.maxTurns() == null && options.targetTurns() > 10) {
            setup = new BattleSetupRequest(
                    setup.mode(),
                    Math.max(10, options.targetTurns()),
                    setup.party(),
                    setup.enemy(),
                    setup.scoreAttackId(),
                    setup.ruleIds(),
                    setup.ruleLabels(),
                    setup.synchro(),
                    options.incomingDamageMode(),
                    options.probabilisticMode());
        } else if ((request.incomingDamageMode() != null
                && request.incomingDamageMode() != setup.incomingDamageMode())
                || (request.probabilisticMode() != null
                && request.probabilisticMode() != setup.probabilisticMode())) {
            setup = new BattleSetupRequest(
                    setup.mode(),
                    setup.maxTurns(),
                    setup.party(),
                    setup.enemy(),
                    setup.scoreAttackId(),
                    setup.ruleIds(),
                    setup.ruleLabels(),
                    setup.synchro(),
                    options.incomingDamageMode(),
                    options.probabilisticMode());
        }
        BattleContext context = contextAssembler.assemble(setup);
        String jobId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        SolveJob job = new SolveJob(jobId, context, options, now);
        jobs.put(jobId, job);
        dispatcher.execute(() -> runJob(job));
        return new SolveSubmitResponse(jobId, SolveJobStatus.PENDING);
    }

    /** 查询任务当前状态。 */
    public SolveJobStatusDto getStatus(String jobId) {
        return findJob(jobId).snapshot();
    }

    /** 请求取消任务，已完成任务保持原状态。 */
    public SolveJobStatusDto cancel(String jobId) {
        SolveJob job = findJob(jobId);
        TerminalNotification notification = null;
        SolveJobStatusDto snapshot;
        synchronized (job) {
            if (job.status.isTerminal()) {
                return job.snapshotLocked();
            }
            job.cancelFlag.set(true);
            Instant now = Instant.now();
            if (job.status == SolveJobStatus.PENDING) {
                job.status = SolveJobStatus.CANCELLED;
                job.updatedAt = now;
                job.completedAt = now;
                notification = job.drainTerminalNotificationLocked();
            } else {
                job.status = SolveJobStatus.CANCELLING;
                job.updatedAt = now;
            }
            snapshot = job.snapshotLocked();
        }
        if (notification != null) {
            publishTerminalNotification(notification);
        }
        return snapshot;
    }

    /** 订阅任务进度与终态事件。 */
    public SseEmitter subscribe(String jobId) {
        SolveJob job = findJob(jobId);
        SseSubscription subscription = new SseSubscription(new SseEmitter(sseTimeout.toMillis()));
        TerminalNotification immediateTerminal = null;
        SolveProgressDto replayProgress = null;
        synchronized (job) {
            if (job.status.isTerminal()) {
                immediateTerminal = job.terminalNotificationLocked();
            } else {
                SseEmitter emitter = subscription.emitter;
                emitter.onCompletion(() -> removeSubscription(job, subscription));
                emitter.onTimeout(() -> removeSubscription(job, subscription));
                emitter.onError(error -> removeSubscription(job, subscription));
                job.subscriptions.add(subscription);
                replayProgress = job.latestProgress;
            }
        }
        if (immediateTerminal != null) {
            subscription.sendEvent(immediateTerminal.eventName(), immediateTerminal.payload());
            subscription.complete();
            return subscription.emitter;
        }
        if (replayProgress != null) {
            if (!subscription.sendEvent(EVENT_PROGRESS, replayProgress)) {
                removeSubscription(job, subscription);
            }
        }
        return subscription.emitter;
    }

    /** 清理超过保留时长的已结束任务。 */
    public void pruneExpiredJobs() {
        Instant threshold = Instant.now().minus(jobTtl);
        jobs.entrySet().removeIf(entry -> {
            SolveJob job = entry.getValue();
            synchronized (job) {
                return job.status.isTerminal()
                        && job.completedAt != null
                        && job.completedAt.isBefore(threshold);
            }
        });
    }

    /** 应用关闭时停止调度线程与任务分发线程。 */
    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        dispatcher.shutdownNow();
        try {
            dispatcher.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void runJob(SolveJob job) {
        synchronized (job) {
            if (job.status == SolveJobStatus.CANCELLED) {
                return;
            }
            job.status = SolveJobStatus.RUNNING;
            job.updatedAt = Instant.now();
        }
        try {
            SolveResult result = rotationSolver.solve(new SolveRequest(
                    job.context,
                    job.options,
                    job.cancelFlag,
                    progress -> handleProgress(job, progress)));
            SolveResultDto resultDto = SolveResultDto.from(result);
            TerminalNotification notification;
            synchronized (job) {
                boolean cancelled = result.cancelled()
                        || job.status == SolveJobStatus.CANCELLING
                        || job.cancelFlag.get();
                job.status = cancelled ? SolveJobStatus.CANCELLED : SolveJobStatus.COMPLETED;
                job.result = resultDto;
                Instant now = Instant.now();
                job.updatedAt = now;
                job.completedAt = now;
                notification = job.drainTerminalNotificationLocked();
            }
            publishTerminalNotification(notification);
        } catch (VirtualMachineError error) {
            markFailed(job, "求解进程发生虚拟机级错误: " + error.getClass().getSimpleName());
            throw error;
        } catch (Throwable throwable) {
            log.error("异步求解任务失败, jobId={}", job.jobId, throwable);
            String message = conciseMessage(throwable);
            markFailed(job, message);
        }
    }

    private void handleProgress(SolveJob job, SolveProgress progress) {
        List<SseSubscription> subscriptions;
        SolveProgressDto progressDto;
        synchronized (job) {
            if (job.status.isTerminal()) {
                return;
            }
            progressDto = SolveProgressDto.from(job.jobId, job.status, progress);
            job.latestProgress = progressDto;
            job.updatedAt = Instant.now();
            subscriptions = List.copyOf(job.subscriptions);
        }
        for (SseSubscription subscription : subscriptions) {
            if (!subscription.sendEvent(EVENT_PROGRESS, progressDto)) {
                removeSubscription(job, subscription);
            }
        }
    }

    private void markFailed(SolveJob job, String message) {
        TerminalNotification notification;
        synchronized (job) {
            job.status = SolveJobStatus.FAILED;
            job.error = message;
            Instant now = Instant.now();
            job.updatedAt = now;
            job.completedAt = now;
            notification = job.drainTerminalNotificationLocked();
        }
        publishTerminalNotification(notification);
    }

    private void publishTerminalNotification(TerminalNotification notification) {
        if (notification == null) {
            return;
        }
        for (SseSubscription subscription : notification.subscriptions()) {
            subscription.sendEvent(notification.eventName(), notification.payload());
            subscription.complete();
        }
    }

    private static void removeSubscription(SolveJob job, SseSubscription subscription) {
        synchronized (job) {
            job.subscriptions.remove(subscription);
        }
    }

    private SolveJob findJob(String jobId) {
        SolveJob job = jobId == null ? null : jobs.get(jobId);
        if (job == null) {
            throw new NoSuchElementException("未找到求解任务: " + jobId);
        }
        return job;
    }

    private void runCleanupSafely() {
        try {
            pruneExpiredJobs();
        } catch (Throwable throwable) {
            log.warn("清理过期求解任务失败", throwable);
        }
    }

    private void sendHeartbeatsSafely() {
        try {
            for (SolveJob job : jobs.values()) {
                List<SseSubscription> subscriptions;
                synchronized (job) {
                    if (job.status.isTerminal()) {
                        continue;
                    }
                    subscriptions = List.copyOf(job.subscriptions);
                }
                for (SseSubscription subscription : subscriptions) {
                    subscription.sendHeartbeat();
                }
            }
        } catch (Throwable throwable) {
            log.warn("发送求解 SSE 心跳失败", throwable);
        }
    }

    private static String conciseMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    private static final class SolveJob {
        private final String jobId;
        private final BattleContext context;
        private final SolveOptions options;
        private final Instant createdAt;
        private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        private final List<SseSubscription> subscriptions = new ArrayList<>();
        private SolveJobStatus status = SolveJobStatus.PENDING;
        private SolveProgressDto latestProgress;
        private SolveResultDto result;
        private String error;
        private Instant updatedAt;
        private Instant completedAt;

        private SolveJob(String jobId, BattleContext context,
                SolveOptions options, Instant createdAt) {
            this.jobId = jobId;
            this.context = context;
            this.options = options;
            this.createdAt = createdAt;
            this.updatedAt = createdAt;
        }

        private SolveJobStatusDto snapshot() {
            synchronized (this) {
                return snapshotLocked();
            }
        }

        private SolveJobStatusDto snapshotLocked() {
            return new SolveJobStatusDto(
                    jobId, status, latestProgress, result, error,
                    createdAt, updatedAt, completedAt);
        }

        private TerminalNotification terminalNotificationLocked() {
            return new TerminalNotification(terminalEventName(), snapshotLocked(), List.of());
        }

        private TerminalNotification drainTerminalNotificationLocked() {
            List<SseSubscription> pending = List.copyOf(subscriptions);
            subscriptions.clear();
            return new TerminalNotification(terminalEventName(), snapshotLocked(), pending);
        }

        private String terminalEventName() {
            return switch (status) {
                case COMPLETED -> EVENT_COMPLETED;
                case CANCELLED -> EVENT_CANCELLED;
                case FAILED -> EVENT_FAILED;
                default -> throw new IllegalStateException("任务尚未结束: " + status);
            };
        }
    }

    private record TerminalNotification(
            String eventName,
            SolveJobStatusDto payload,
            List<SseSubscription> subscriptions) {
    }

    private static final class SseSubscription {
        private final SseEmitter emitter;
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private boolean terminalSent;

        private SseSubscription(SseEmitter emitter) {
            this.emitter = emitter;
        }

        private synchronized boolean sendEvent(String eventName, Object payload) {
            if (closed.get() || terminalSent) {
                return false;
            }
            try {
                emitter.send(SseEmitter.event().name(eventName).data(payload));
                if (EVENT_COMPLETED.equals(eventName)
                        || EVENT_CANCELLED.equals(eventName)
                        || EVENT_FAILED.equals(eventName)) {
                    terminalSent = true;
                }
                return true;
            } catch (Exception exception) {
                closeQuietly();
                return false;
            }
        }

        private synchronized void sendHeartbeat() {
            if (closed.get() || terminalSent) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().comment("keepalive"));
            } catch (Exception exception) {
                closeQuietly();
            }
        }

        private synchronized void complete() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 连接可能已被客户端关闭，这里静默忽略即可。
            }
        }

        private void closeQuietly() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                emitter.completeWithError(new IllegalStateException("SSE 连接已关闭"));
            } catch (Exception ignored) {
                // 连接已不可用时无需继续传播异常。
            }
        }
    }
}
