import {
  AlertTriangle,
  CheckCircle2,
  CircleStop,
  Eye,
  Loader2,
  Play,
  Sparkles,
  Trophy,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";

import {
  getSolveStatus,
  subscribeSolveEvents,
  useCancelSolveMutation,
  useSubmitSolveMutation,
} from "@/api/client";
import type {
  SolveJobStatusDto,
  SolveProgressDto,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Progress } from "@/components/ui/progress";
import { cn } from "@/lib/utils";
import {
  usePlannerStore,
  validatePartyForExecution,
} from "@/stores/plannerStore";
import { useUiStore } from "@/stores/uiStore";
import {
  SOLVE_STATUS_META,
  formatNumber,
  formatOdRhythm,
  getErrorMessage,
} from "./solverFormat";

function isTerminalStatus(status: string | undefined): boolean {
  return (
    status === "COMPLETED" || status === "CANCELLED" || status === "FAILED"
  );
}

function isActiveStatus(status: string | undefined): boolean {
  return (
    status === "PENDING" || status === "RUNNING" || status === "CANCELLING"
  );
}

function getProgressFillClass(status: string | null | undefined): string {
  switch (status) {
    case "PENDING":
    case "CANCELLING":
      return "[&>div]:bg-warning";
    case "RUNNING":
      return "[&>div]:bg-primary motion-safe:[&>div]:animate-pulse";
    case "COMPLETED":
      return "[&>div]:bg-success";
    case "FAILED":
      return "[&>div]:bg-destructive";
    case "CANCELLED":
      return "[&>div]:bg-muted-foreground";
    default:
      return "[&>div]:bg-primary";
  }
}

function getRankBadgeClass(rank: number): string | undefined {
  if (rank === 1) {
    return "gap-1.5 border-amber-500/50 bg-amber-500/15 text-amber-800 dark:border-amber-400/50 dark:bg-amber-400/15 dark:text-amber-200";
  }
  if (rank === 2) {
    return "border-slate-400/60 bg-slate-200/70 text-slate-800 dark:border-slate-400/45 dark:bg-slate-400/15 dark:text-slate-200";
  }
  if (rank === 3) {
    return "border-orange-500/45 bg-orange-500/15 text-orange-800 dark:border-orange-400/45 dark:bg-orange-400/15 dark:text-orange-200";
  }
  return undefined;
}

export function SolveProgressAndTopK() {
  const party = usePlannerStore((state) => state.party);
  const targetTurns = usePlannerStore(
    (state) => state.solveOptions.targetTurns,
  );
  const activeJobId = usePlannerStore((state) => state.activeJobId);
  const solveProgress = usePlannerStore((state) => state.solveProgress);
  const solveStatus = usePlannerStore((state) => state.solveStatus);
  const solveResult = usePlannerStore((state) => state.solveResult);
  const selectedCandidateIndex = usePlannerStore(
    (state) => state.selectedCandidateIndex,
  );
  const buildSolveJobRequest = usePlannerStore(
    (state) => state.buildSolveJobRequest,
  );
  const setActiveJob = usePlannerStore((state) => state.setActiveJob);
  const setSolveProgress = usePlannerStore((state) => state.setSolveProgress);
  const setSolveStatus = usePlannerStore((state) => state.setSolveStatus);
  const selectCandidate = usePlannerStore((state) => state.selectCandidate);
  const setActiveTab = useUiStore((state) => state.setActiveTab);

  const submitSolveMutation = useSubmitSolveMutation();
  const cancelSolveMutation = useCancelSolveMutation();

  const [validationError, setValidationError] = useState<string | null>(null);
  const [connectionError, setConnectionError] = useState<string | null>(null);
  const [cancelError, setCancelError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isCancelling, setIsCancelling] = useState(false);

  const unsubscribeRef = useRef<(() => void) | null>(null);
  const subscriptionJobIdRef = useRef<string | null>(null);
  const subscriptionVersionRef = useRef(0);
  const recoveryRequestRef = useRef<{
    jobId: string;
    version: number;
  } | null>(null);
  const mountedRef = useRef(true);

  const closeSubscription = () => {
    subscriptionVersionRef.current += 1;
    unsubscribeRef.current?.();
    unsubscribeRef.current = null;
    subscriptionJobIdRef.current = null;
    recoveryRequestRef.current = null;
  };

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      closeSubscription();
    };
  }, []);

  useEffect(() => {
    if (!activeJobId) {
      closeSubscription();
    }
  }, [activeJobId]);

  const syncTerminalStatus = (status: SolveJobStatusDto) => {
    if (!mountedRef.current) {
      return;
    }
    if (isTerminalStatus(status.status)) {
      setSolveStatus(status);
      if (status.status === "FAILED") {
        setConnectionError(status.error?.trim() || "求解任务执行失败。");
      }
    }
  };

  const subscribeToJob = (jobId: string) => {
    closeSubscription();
    subscriptionJobIdRef.current = jobId;
    const subscriptionVersion = subscriptionVersionRef.current;

    const handlers = {
      onProgress: (payload: SolveProgressDto) => {
        if (
          !mountedRef.current ||
          subscriptionJobIdRef.current !== jobId ||
          subscriptionVersionRef.current !== subscriptionVersion
        ) {
          return;
        }
        if (payload.jobId && payload.jobId !== jobId) {
          return;
        }
        setSolveProgress(payload);
      },
      onCompleted: (payload: SolveJobStatusDto) => {
        if (payload.jobId && payload.jobId !== jobId) {
          return;
        }
        if (
          subscriptionJobIdRef.current === jobId &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          closeSubscription();
          if (mountedRef.current) {
            setSolveStatus(payload);
          }
          return;
        }
        if (
          mountedRef.current &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          setSolveStatus(payload);
        }
      },
      onCancelled: (payload: SolveJobStatusDto) => {
        if (payload.jobId && payload.jobId !== jobId) {
          return;
        }
        if (
          subscriptionJobIdRef.current === jobId &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          closeSubscription();
          if (mountedRef.current) {
            setSolveStatus(payload);
          }
          return;
        }
        if (
          mountedRef.current &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          setSolveStatus(payload);
        }
      },
      onFailed: (payload: SolveJobStatusDto) => {
        if (payload.jobId && payload.jobId !== jobId) {
          return;
        }
        if (
          subscriptionJobIdRef.current === jobId &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          closeSubscription();
          if (mountedRef.current) {
            setSolveStatus(payload);
            setConnectionError(payload.error?.trim() || "求解任务执行失败。");
          }
          return;
        }
        if (
          mountedRef.current &&
          subscriptionVersionRef.current === subscriptionVersion
        ) {
          setSolveStatus(payload);
          setConnectionError(payload.error?.trim() || "求解任务执行失败。");
        }
      },
      onError: () => {
        if (
          subscriptionJobIdRef.current !== jobId ||
          subscriptionVersionRef.current !== subscriptionVersion
        ) {
          return;
        }
        closeSubscription();
        const recoveryVersion = subscriptionVersionRef.current;
        recoveryRequestRef.current = { jobId, version: recoveryVersion };
        void getSolveStatus(jobId)
          .then((status) => {
            if (
              !mountedRef.current ||
              subscriptionVersionRef.current !== recoveryVersion ||
              recoveryRequestRef.current?.jobId !== jobId ||
              recoveryRequestRef.current.version !== recoveryVersion
            ) {
              return;
            }
            recoveryRequestRef.current = null;
            if (isTerminalStatus(status.status)) {
              syncTerminalStatus(status);
              return;
            }
            setConnectionError(
              "求解事件连接中断，任务可能仍在后台运行；请稍后重新提交或检查任务状态。",
            );
          })
          .catch(() => {
            if (
              mountedRef.current &&
              subscriptionVersionRef.current === recoveryVersion &&
              recoveryRequestRef.current?.jobId === jobId &&
              recoveryRequestRef.current.version === recoveryVersion
            ) {
              recoveryRequestRef.current = null;
              setConnectionError(
                "求解事件连接中断，且无法确认任务状态；请检查后端连接后重试。",
              );
            }
          });
      },
    };

    unsubscribeRef.current = subscribeSolveEvents(jobId, handlers);
  };

  const handleSubmitSolve = async () => {
    setValidationError(null);
    setConnectionError(null);
    setCancelError(null);

    const partyError = validatePartyForExecution(party);
    if (partyError) {
      setValidationError(partyError);
      return;
    }
    if (!Number.isInteger(targetTurns) || targetTurns < 1) {
      setValidationError("目标回合 T 必须为大于等于 1 的正整数。");
      return;
    }

    closeSubscription();
    setActiveJob(null);
    setSolveProgress(null);
    setSolveStatus(null);
    setIsSubmitting(true);
    try {
      const response = await submitSolveMutation.mutateAsync(
        buildSolveJobRequest(),
      );
      if (!mountedRef.current) {
        return;
      }
      const jobId = response.jobId?.trim();
      if (!jobId) {
        throw new Error("后端未返回求解任务 ID。");
      }
      setActiveJob(jobId);
      setSolveStatus({
        jobId,
        status: response.status ?? "PENDING",
      });
      subscribeToJob(jobId);
    } catch (error) {
      if (mountedRef.current) {
        setConnectionError(getErrorMessage(error, "提交求解任务失败，请稍后重试。"));
      }
    } finally {
      if (mountedRef.current) {
        setIsSubmitting(false);
      }
    }
  };

  const handleCancelSolve = async () => {
    setCancelError(null);
    if (!activeJobId) {
      return;
    }
    setIsCancelling(true);
    try {
      const response = await cancelSolveMutation.mutateAsync(activeJobId);
      if (!mountedRef.current) {
        return;
      }
      setSolveStatus(response);
      if (isTerminalStatus(response.status)) {
        closeSubscription();
      }
    } catch (error) {
      if (mountedRef.current) {
        setCancelError(getErrorMessage(error, "取消求解失败，请稍后重试。"));
      }
    } finally {
      if (mountedRef.current) {
        setIsCancelling(false);
      }
    }
  };

  const currentStatus = solveStatus ?? solveProgress?.status ?? null;
  const currentStatusMeta = currentStatus
    ? SOLVE_STATUS_META[currentStatus]
    : { label: "待命", variant: "outline" as const };
  const safeTargetTurns =
    Number.isFinite(targetTurns) && targetTurns > 0
      ? Math.floor(targetTurns)
      : 0;
  const progressMax =
    solveProgress?.targetTurns && solveProgress.targetTurns > 0
      ? solveProgress.targetTurns
      : safeTargetTurns > 0
        ? safeTargetTurns
        : 1;
  const progressValue =
    currentStatus === "COMPLETED"
      ? progressMax
        : solveProgress?.currentTurn ?? 0;
  const progressPercent = Math.min(
    100,
    Math.max(0, Math.round((progressValue / progressMax) * 100)),
  );
  const candidates = solveResult?.candidates ?? [];
  const canCancel =
    Boolean(activeJobId) &&
    !isSubmitting &&
    isActiveStatus(currentStatus ?? undefined);

  return (
    <Card className="border-border/70 shadow-card tabular-nums">
      <CardHeader>
        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
          <div className="space-y-1.5">
            <CardTitle className="flex items-center gap-2">
              <Sparkles className="h-4 w-4" aria-hidden="true" />
              求解进度与 Top-K
            </CardTitle>
            <CardDescription>
              提交自动排轴后实时显示进度；候选方案由后端返回，点击即可写入手动轴。
            </CardDescription>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Badge variant={currentStatusMeta.variant}>
              {currentStatusMeta.label}
            </Badge>
            <Button
              type="button"
              onClick={() => void handleSubmitSolve()}
              disabled={isSubmitting}
            >
              {isSubmitting ? (
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
              ) : (
                <Play className="h-4 w-4" aria-hidden="true" />
              )}
              {isSubmitting ? "提交中…" : "一键自动排轴"}
            </Button>
            <Button
              type="button"
              variant="outline"
              onClick={() => void handleCancelSolve()}
              disabled={!canCancel || isCancelling}
            >
              {isCancelling ? (
                <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
              ) : (
                <CircleStop className="h-4 w-4" aria-hidden="true" />
              )}
              {isCancelling ? "取消中…" : "取消求解"}
            </Button>
          </div>
        </div>
      </CardHeader>
      <CardContent className="space-y-5">
        {validationError && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{validationError}</span>
          </div>
        )}

        {connectionError && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{connectionError}</span>
          </div>
        )}

        {cancelError && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{cancelError}</span>
          </div>
        )}

        <div className="space-y-3 rounded-xl border border-border/70 bg-muted/20 p-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold">实时求解进度</h4>
              <p className="mt-1 text-xs text-muted-foreground tabular-nums">
                {activeJobId ? `任务 ID：${activeJobId}` : "尚未提交求解任务"}
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono text-sm tabular-nums">
                {progressValue} / {safeTargetTurns > 0 ? safeTargetTurns : "—"}{" "}
                回合
              </span>
              <span
                className="rounded-md border border-border/60 bg-background/70 px-2 py-0.5 font-mono text-xs font-semibold text-foreground tabular-nums"
                aria-label={`求解进度 ${progressPercent}%`}
              >
                {progressPercent}%
              </span>
            </div>
          </div>

          <Progress
            value={progressValue}
            max={progressMax}
            aria-label="求解回合进度"
            className={cn(
              "[&>div]:transition-colors [&>div]:duration-200",
              getProgressFillClass(currentStatus),
            )}
          />

          <dl className="grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
            <div className="rounded-lg border border-border/60 bg-background/70 px-3 py-2 tabular-nums">
              <dt className="text-xs text-muted-foreground">当前回合</dt>
              <dd className="mt-1 font-mono text-sm tabular-nums">
                {solveProgress?.currentTurn ?? 0} / {safeTargetTurns || "—"}
              </dd>
            </div>
            <div className="rounded-lg border border-border/60 bg-background/70 px-3 py-2 tabular-nums">
              <dt className="text-xs text-muted-foreground">已扩展节点</dt>
              <dd className="mt-1 font-mono text-sm tabular-nums">
                {formatNumber(solveProgress?.nodesExpanded)}
              </dd>
            </div>
            <div className="rounded-lg border border-border/60 bg-background/70 px-3 py-2 tabular-nums">
              <dt className="text-xs text-muted-foreground">耗时</dt>
              <dd className="mt-1 font-mono text-sm tabular-nums">
                {formatNumber(solveProgress?.elapsedMillis)} ms
              </dd>
            </div>
            <div className="rounded-lg border border-border/60 bg-background/70 px-3 py-2 tabular-nums">
              <dt className="text-xs text-muted-foreground">当前最优伤害</dt>
              <dd className="mt-1 font-mono text-sm tabular-nums">
                {formatNumber(solveProgress?.bestDamage)}
              </dd>
            </div>
            <div className="rounded-lg border border-border/60 bg-background/70 px-3 py-2 tabular-nums">
              <dt className="text-xs text-muted-foreground">最优目标值</dt>
              <dd className="mt-1 font-mono text-sm tabular-nums">
                {formatNumber(solveProgress?.bestObjectiveValue, 2)}
              </dd>
            </div>
          </dl>
        </div>

        <div className="space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold">Top-K 候选对比</h4>
              <p className="mt-1 text-xs text-muted-foreground tabular-nums">
                共 {candidates.length} 个候选方案，点击卡片可同步写入手动轴。
              </p>
            </div>
            {solveStatus === "COMPLETED" && (
              <Badge variant="success">
                <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                求解完成
              </Badge>
            )}
          </div>

          {candidates.length > 0 ? (
            <div className="grid gap-3 xl:grid-cols-2">
              {candidates.map((candidate, index) => {
                const isSelected = selectedCandidateIndex === index;
                const rank = candidate.rank ?? index + 1;
                const rankBadgeClass = getRankBadgeClass(rank);
                return (
                  <div
                    key={`${candidate.rank ?? index}-${index}`}
                    role="button"
                    tabIndex={0}
                    aria-pressed={isSelected}
                    className={cn(
                      "cursor-pointer rounded-xl border p-4 outline-none transition-[border-color,background-color,box-shadow] focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background",
                      isSelected
                        ? "border-primary bg-primary/5 ring-2 ring-primary/25 shadow-sm"
                        : rank === 1
                          ? "border-amber-500/35 bg-background shadow-sm hover:border-amber-500/60 hover:bg-accent/50"
                          : "border-border/70 bg-background/60 hover:bg-accent/50",
                    )}
                    onClick={() => selectCandidate(index, true)}
                    onKeyDown={(event) => {
                      if (event.key === "Enter" || event.key === " ") {
                        event.preventDefault();
                        selectCandidate(index, true);
                      }
                    }}
                  >
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div className="flex items-center gap-2">
                        <Badge
                          variant="outline"
                          className={cn("tabular-nums", rankBadgeClass)}
                        >
                          {rank === 1 && (
                            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
                          )}
                          #{rank}
                        </Badge>
                        <span className="text-sm font-semibold tabular-nums">
                          {isSelected ? "当前已选" : `候选方案 ${index + 1}`}
                        </span>
                      </div>
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        onClick={(event) => {
                          event.stopPropagation();
                          selectCandidate(index, true);
                          setActiveTab("results");
                        }}
                      >
                        <Eye className="h-4 w-4" aria-hidden="true" />
                        在详表查看
                      </Button>
                    </div>

                    <dl className="mt-4 grid gap-2 sm:grid-cols-2">
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">总伤害</dt>
                        <dd className="mt-1 font-mono text-sm font-semibold tabular-nums">
                          {formatNumber(candidate.totalDamage)}
                        </dd>
                      </div>
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">
                          单次最高核爆
                        </dt>
                        <dd className="mt-1 font-mono text-sm font-semibold tabular-nums">
                          {formatNumber(candidate.maxSingleDamage)}
                        </dd>
                      </div>
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">
                          预估总分
                        </dt>
                        <dd className="mt-1 font-mono text-sm font-semibold tabular-nums">
                          {formatNumber(candidate.estimatedScore)}
                        </dd>
                      </div>
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">
                          总回合数
                        </dt>
                        <dd className="mt-1 font-mono text-sm font-semibold tabular-nums">
                          {formatNumber(candidate.totalTurns)}
                        </dd>
                      </div>
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">
                          90% 保底伤害
                        </dt>
                        <dd className="mt-1 font-mono text-sm font-semibold tabular-nums">
                          {formatNumber(candidate.burstRisk?.floorDamage90)}
                        </dd>
                      </div>
                      <div className="rounded-lg border border-border/60 bg-muted/30 px-3 py-2 tabular-nums">
                        <dt className="text-xs text-muted-foreground">
                          OD 节奏
                        </dt>
                        <dd className="mt-1 break-words text-xs font-medium tabular-nums">
                          {formatOdRhythm(candidate.decisions)}
                        </dd>
                      </div>
                    </dl>
                  </div>
                );
              })}
            </div>
          ) : (
            <div className="rounded-xl border border-dashed border-border px-4 py-10 text-center text-sm text-muted-foreground">
              {solveStatus === "RUNNING" || solveStatus === "PENDING"
                ? "正在搜索候选方案，完成后将在这里展示 Top-K。"
                : "暂无候选方案。完成一次自动排轴后即可在此对比。"}
            </div>
          )}
        </div>
      </CardContent>
    </Card>
  );
}
