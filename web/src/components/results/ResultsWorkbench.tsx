import {
  Activity,
  AlertTriangle,
  ArrowDownToLine,
  BarChart3,
  Flame,
  FlaskConical,
  LayoutDashboard,
  ListTree,
  Loader2,
  Pause,
  Shield,
  ShieldCheck,
  ShieldOff,
  Sparkles,
  Swords,
  Target,
  Timer,
  Trophy,
  Zap,
} from "lucide-react";
import { useMemo, useState } from "react";

import { useCatalogIndexQuery } from "@/api/client";
import { ExportCanvasView } from "@/components/ExportCanvasView";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { cn } from "@/lib/utils";
import { usePlannerStore } from "@/stores/plannerStore";

import { FloatProbChart } from "./FloatProbChart";
import {
  extractHighlightStateSummary,
  extractOdRhythm,
  formatDamage,
  formatDecimal,
  formatInteger,
  formatObjectiveLabel,
  formatProbabilityPercent,
  formatTurnTagList,
  normalizeCandidateResult,
  normalizeSimulationResult,
  type NormalizedResultView,
} from "./resultFormatters";
import { TurnDetailTable } from "./TurnDetailTable";

const SOLVING_STATUS_LABELS: Record<string, string> = {
  PENDING: "排队中",
  RUNNING: "求解中",
  CANCELLING: "正在取消",
};

export function ResultsWorkbench(props: { className?: string }) {
  const solveResult = usePlannerStore((state) => state.solveResult);
  const selectedCandidateIndex = usePlannerStore(
    (state) => state.selectedCandidateIndex,
  );
  const simulationResult = usePlannerStore((state) => state.simulationResult);
  const selectCandidate = usePlannerStore((state) => state.selectCandidate);
  const party = usePlannerStore((state) => state.party);
  const calcStats = usePlannerStore((state) => state.calcStats);
  const solveStatus = usePlannerStore((state) => state.solveStatus);
  const solveProgress = usePlannerStore((state) => state.solveProgress);

  const catalog = useCatalogIndexQuery();

  const candidates = solveResult?.candidates ?? [];
  const resolvedCandidateIndex =
    selectedCandidateIndex !== null &&
    selectedCandidateIndex >= 0 &&
    selectedCandidateIndex < candidates.length
      ? selectedCandidateIndex
      : candidates.length > 0
        ? 0
        : null;

  const candidateView = useMemo<NormalizedResultView | null>(() => {
    if (resolvedCandidateIndex === null) {
      return null;
    }
    const candidate = candidates[resolvedCandidateIndex];
    if (!candidate) {
      return null;
    }
    return normalizeCandidateResult(candidate, solveResult?.objective);
  }, [candidates, resolvedCandidateIndex, solveResult?.objective]);

  const simulationView = useMemo<NormalizedResultView | null>(
    () => (simulationResult ? normalizeSimulationResult(simulationResult) : null),
    [simulationResult],
  );

  const [preferredSource, setPreferredSource] = useState<
    "candidate" | "simulation" | null
  >(null);
  const activeSource =
    preferredSource === "candidate" && candidateView
      ? "candidate"
      : preferredSource === "simulation" && simulationView
        ? "simulation"
        : candidateView
          ? "candidate"
          : simulationView
            ? "simulation"
            : null;
  const activeView =
    activeSource === "candidate" ? candidateView : simulationView;

  const catalogData = catalog.data;
  const isSolving =
    solveStatus === "PENDING" ||
    solveStatus === "RUNNING" ||
    solveStatus === "CANCELLING";
  const solvingLabel = solveStatus
    ? SOLVING_STATUS_LABELS[solveStatus] ?? solveStatus
    : "";
  const progressCurrentTurn = solveProgress?.currentTurn;
  const progressTargetTurns = solveProgress?.targetTurns;
  const progressSummary = [
    progressCurrentTurn !== undefined
      ? `当前回合 ${
          progressTargetTurns !== undefined
            ? `${progressCurrentTurn}/${progressTargetTurns}`
            : progressCurrentTurn
        }`
      : null,
    solveProgress?.nodesExpanded !== undefined
      ? `已展开节点 ${formatInteger(solveProgress.nodesExpanded)}`
      : null,
    solveProgress?.bestDamage !== undefined
      ? `当前最优伤害 ${formatDamage(solveProgress.bestDamage)}`
      : null,
    solveProgress?.elapsedMillis !== undefined
      ? `已耗时 ${formatDecimal(solveProgress.elapsedMillis / 1000, 1)}s`
      : null,
  ].filter((item): item is string => Boolean(item));

  if (!activeView) {
    if (isSolving) {
      return (
        <Card className={props.className}>
          <CardHeader>
            <CardTitle className="flex items-center gap-2">
              <LayoutDashboard className="h-4 w-4" aria-hidden="true" />
              结果分析工作台
            </CardTitle>
            <CardDescription>
              求解任务正在进行，完成后会自动展示摘要、逐回合详表与导出画布。
            </CardDescription>
          </CardHeader>
          <CardContent>
            <div className="flex flex-col items-center gap-4 rounded-xl border border-border bg-muted/20 px-4 py-10 text-center shadow-card dark:border-[var(--border-glass)]">
              <div className="flex h-12 w-12 items-center justify-center rounded-full border border-sky-500/30 bg-sky-50 text-sky-600 dark:bg-sky-950/40 dark:text-sky-300">
                <Loader2
                  className="h-6 w-6 animate-spin"
                  aria-hidden="true"
                />
              </div>
              <div className="space-y-1">
                <div className="text-sm font-semibold text-foreground">
                  求解任务{solvingLabel}
                </div>
                <div className="text-xs text-muted-foreground">
                  请稍候，当前尚无已完成的候选方案或手动复演结果。
                </div>
              </div>
              {progressSummary.length > 0 && (
                <div className="flex flex-wrap items-center justify-center gap-1.5">
                  {progressSummary.map((item) => (
                    <Badge
                      key={item}
                      variant="outline"
                      className="whitespace-nowrap tabular-nums"
                    >
                      {item}
                    </Badge>
                  ))}
                </div>
              )}
              {solveProgress?.bestObjectiveValue !== undefined && (
                <div className="text-[11px] text-muted-foreground tabular-nums">
                  当前最优目标值{" "}
                  <span className="font-mono font-semibold text-foreground">
                    {formatInteger(solveProgress.bestObjectiveValue)}
                  </span>
                </div>
              )}
            </div>
          </CardContent>
        </Card>
      );
    }

    return (
      <Card className={props.className}>
        <CardHeader>
          <CardTitle className="flex items-center gap-2">
            <LayoutDashboard className="h-4 w-4" aria-hidden="true" />
            结果分析工作台
          </CardTitle>
          <CardDescription>
            当前尚无求解候选或手动复演结果，可先在“队伍配装 / 关卡与求解”中运行求解或手动复演。
          </CardDescription>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col items-center gap-3 rounded-xl border border-dashed border-border bg-muted/20 px-4 py-10 text-center">
            <div className="flex h-12 w-12 items-center justify-center rounded-xl border border-border bg-card/70 text-muted-foreground shadow-card">
              <BarChart3 className="h-6 w-6" aria-hidden="true" />
            </div>
            <div className="space-y-1">
              <div className="text-sm font-semibold text-foreground">
                等待生成分析结果
              </div>
              <div className="max-w-md text-xs leading-5 text-muted-foreground">
                运行一次求解或手动复演后，这里会自动展示核心 KPI、关键战斗状态摘要、逐回合详表、浮动概率曲线与长图导出画布。
              </div>
            </div>
          </div>
        </CardContent>
      </Card>
    );
  }

  const odRhythm = extractOdRhythm(activeView.turns);
  const scoreEstimate = activeView.scoreEstimate;
  const highlightSummary = extractHighlightStateSummary(activeView.turns);
  const kpiItems = [
    {
      label: "预估总分",
      value: formatInteger(
        activeView.estimatedScore ?? scoreEstimate?.totalScore,
      ),
      icon: Trophy,
      accent: "bg-amber-500",
      iconColor: "text-amber-600 dark:text-amber-400",
    },
    {
      label: "总伤害",
      value: formatDamage(activeView.totalDamage),
      icon: Swords,
      accent: "bg-rose-500",
      iconColor: "text-rose-600 dark:text-rose-400",
    },
    {
      label: "单次最高伤",
      value: formatDamage(activeView.maxSingleDamage),
      icon: Flame,
      accent: "bg-orange-500",
      iconColor: "text-orange-600 dark:text-orange-400",
    },
    {
      label: "总回合数",
      value: `T${activeView.totalTurns ?? activeView.turns.length}`,
      icon: Timer,
      accent: "bg-sky-500",
      iconColor: "text-sky-600 dark:text-sky-400",
    },
    {
      label: "期望伤",
      value: formatDamage(activeView.risk?.expectedDamage),
      icon: Activity,
      accent: "bg-teal-500",
      iconColor: "text-teal-600 dark:text-teal-400",
    },
    {
      label: "90% 保底伤",
      value: formatDamage(activeView.risk?.floorDamage90),
      icon: Shield,
      accent: "bg-emerald-500",
      iconColor: "text-emerald-600 dark:text-emerald-400",
    },
    {
      label: "95% 保底伤",
      value: formatDamage(activeView.risk?.floorDamage95),
      icon: ShieldCheck,
      accent: "bg-cyan-500",
      iconColor: "text-cyan-600 dark:text-cyan-400",
    },
    {
      label: "目标伤达成率",
      value: formatProbabilityPercent(activeView.risk?.reachTargetProbability, 1),
      icon: Target,
      accent: "bg-violet-500",
      iconColor: "text-violet-600 dark:text-violet-400",
    },
  ];

  return (
    <div className={cn("space-y-4", props.className)}>
      {isSolving && (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border border-sky-500/30 bg-sky-50/70 px-3 py-2 text-xs text-sky-800 dark:border-sky-500/30 dark:bg-sky-950/30 dark:text-sky-200">
          <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
          <span className="font-semibold">求解任务{solvingLabel}</span>
          <span className="opacity-80">当前仍展示已有结果，可继续查看。</span>
          {progressSummary.length > 0 && (
            <span className="font-mono opacity-90 tabular-nums">
              {progressSummary.join(" · ")}
            </span>
          )}
        </div>
      )}

      <Card>
        <CardHeader className="pb-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <CardTitle className="flex items-center gap-2">
              <LayoutDashboard className="h-4 w-4" aria-hidden="true" />
              结果分析工作台
            </CardTitle>
            <div className="flex flex-wrap items-center gap-2">
              {candidateView && simulationView && (
                <div className="flex items-center gap-1 rounded-lg border border-border bg-muted/40 p-1 dark:border-[var(--border-glass)]">
                  <Button
                    type="button"
                    size="sm"
                    variant={
                      activeSource === "candidate" ? "default" : "ghost"
                    }
                    className="h-7 px-2.5"
                    onClick={() => setPreferredSource("candidate")}
                  >
                    <BarChart3 className="h-3.5 w-3.5" aria-hidden="true" />
                    求解候选
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant={
                      activeSource === "simulation" ? "default" : "ghost"
                    }
                    className="h-7 px-2.5"
                    onClick={() => setPreferredSource("simulation")}
                  >
                    <FlaskConical className="h-3.5 w-3.5" aria-hidden="true" />
                    手动复演
                  </Button>
                </div>
              )}
              <Button
                type="button"
                size="sm"
                variant="outline"
                className="h-7 px-2.5"
                onClick={() =>
                  document
                    .getElementById("results-export")
                    ?.scrollIntoView({ behavior: "smooth", block: "start" })
                }
              >
                <ArrowDownToLine className="h-3.5 w-3.5" aria-hidden="true" />
                跳转导出
              </Button>
            </div>
          </div>
          <CardDescription>
            全部字段均来自后端求解 / 复演快照，前端仅做展示格式化与图表坐标投影。
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {activeSource === "candidate" && candidates.length > 1 && (
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="text-xs text-muted-foreground">Top-K 候选：</span>
              {candidates.map((candidate, index) => (
                <Button
                  key={index}
                  type="button"
                  size="sm"
                  variant={
                    index === resolvedCandidateIndex ? "default" : "outline"
                  }
                  className="h-7 rounded-full px-3 text-xs"
                  onClick={() => {
                    selectCandidate(index);
                    setPreferredSource("candidate");
                  }}
                >
                  #{candidate.rank ?? index + 1}
                  <span className="ml-1 font-mono text-[11px] tabular-nums opacity-80">
                    {formatInteger(
                      candidate.estimatedScore ?? candidate.totalDamage,
                    )}
                  </span>
                </Button>
              ))}
            </div>
          )}

          <div className="flex flex-wrap items-center gap-2">
            <Badge
              variant={activeView.source === "candidate" ? "default" : "secondary"}
            >
              <Activity className="h-3 w-3" aria-hidden="true" />
              {activeView.label}
            </Badge>
            <Badge variant="outline">
              优化目标：{formatObjectiveLabel(activeView.objective)}
            </Badge>
            {activeView.rank !== undefined && (
              <Badge variant="outline">名次 #{activeView.rank}</Badge>
            )}
            {activeView.objectiveValue !== undefined && (
              <Badge variant="outline" className="font-mono tabular-nums">
                目标值 {formatInteger(activeView.objectiveValue)}
              </Badge>
            )}
            <Badge variant="outline">
              总回合 T{activeView.totalTurns ?? activeView.turns.length}
            </Badge>
            <Badge variant="outline">OD 节奏 {odRhythm}</Badge>
          </div>

          {highlightSummary.hasAny && (
            <div className="flex flex-wrap items-center gap-1.5 rounded-lg border border-amber-500/30 bg-amber-50/60 px-3 py-2 dark:border-amber-500/25 dark:bg-amber-950/20">
              <span className="mr-1 inline-flex items-center gap-1 text-[11px] font-semibold text-amber-800 dark:text-amber-300">
                <Sparkles className="h-3 w-3" aria-hidden="true" />
                关键战斗状态
              </span>
              {highlightSummary.allOutAttackTurns.length > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-rose-300 bg-rose-50 text-rose-700 tabular-nums dark:border-rose-500/40 dark:bg-rose-950/40 dark:text-rose-200"
                >
                  <Sparkles className="h-3 w-3" aria-hidden="true" />
                  总攻击就绪 {formatTurnTagList(highlightSummary.allOutAttackTurns)}
                </Badge>
              )}
              {highlightSummary.suspendedTurns.length > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-orange-300 bg-orange-50 text-orange-800 tabular-nums dark:border-orange-500/40 dark:bg-orange-950/40 dark:text-orange-200"
                >
                  <Pause className="h-3 w-3" aria-hidden="true" />
                  挂起主回合 {formatTurnTagList(highlightSummary.suspendedTurns)}
                </Badge>
              )}
              {highlightSummary.ogreModeTurnCount > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-red-300 bg-red-50 text-red-700 tabular-nums dark:border-red-500/40 dark:bg-red-950/40 dark:text-red-200"
                >
                  <Flame className="h-3 w-3" aria-hidden="true" />
                  鬼神 {highlightSummary.ogreModeTurnCount} 回合
                </Badge>
              )}
              {highlightSummary.ogreRecoilTurnCount > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-violet-300 bg-violet-50 text-violet-700 tabular-nums dark:border-violet-500/40 dark:bg-violet-950/40 dark:text-violet-200"
                >
                  <AlertTriangle className="h-3 w-3" aria-hidden="true" />
                  鬼神反动 {highlightSummary.ogreRecoilTurnCount} 回合
                </Badge>
              )}
              {highlightSummary.maxBreakDownTurns > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-amber-300 bg-amber-50 text-amber-800 tabular-nums dark:border-amber-500/40 dark:bg-amber-950/40 dark:text-amber-200"
                >
                  <ShieldOff className="h-3 w-3" aria-hidden="true" />
                  最长破盾倒地 {highlightSummary.maxBreakDownTurns} 回合
                </Badge>
              )}
              {highlightSummary.maxChargeSteps > 0 && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-sky-300 bg-sky-50 text-sky-800 tabular-nums dark:border-sky-500/40 dark:bg-sky-950/40 dark:text-sky-200"
                >
                  <Zap className="h-3 w-3" aria-hidden="true" />
                  最高蓄力 {highlightSummary.maxChargeSteps} 阶
                </Badge>
              )}
              {highlightSummary.minCountdownTurns !== undefined && (
                <Badge
                  variant="outline"
                  className="shrink-0 whitespace-nowrap border-rose-300 bg-rose-50 text-rose-800 tabular-nums dark:border-rose-500/40 dark:bg-rose-950/40 dark:text-rose-200"
                >
                  <Timer className="h-3 w-3" aria-hidden="true" />
                  最紧迫倒计时 {highlightSummary.minCountdownTurns} 回合
                </Badge>
              )}
            </div>
          )}

          <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
            {kpiItems.map((item) => {
              const Icon = item.icon;
              return (
                <div
                  key={item.label}
                  className="relative overflow-hidden rounded-lg border border-border bg-card/80 px-3 pb-3 pt-3.5 shadow-card dark:border-[var(--border-glass)]"
                >
                  <div
                    className={cn("absolute inset-x-0 top-0 h-1", item.accent)}
                    aria-hidden="true"
                  />
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[11px] font-medium text-muted-foreground">
                      {item.label}
                    </span>
                    <Icon
                      className={cn("h-3.5 w-3.5 shrink-0", item.iconColor)}
                      aria-hidden="true"
                    />
                  </div>
                  <div className="mt-1.5 truncate font-mono text-xl font-bold tabular-nums text-foreground 2xl:text-2xl">
                    {item.value}
                  </div>
                </div>
              );
            })}
          </div>

          {scoreEstimate && (
            <div className="grid grid-cols-2 gap-2 rounded-lg border border-border bg-muted/20 px-3 py-2 text-xs tabular-nums dark:border-[var(--border-glass)] sm:grid-cols-3 lg:grid-cols-6">
              {[
                { label: "总伤项", value: scoreEstimate.totalDmg },
                { label: "基础分", value: scoreEstimate.baseScore },
                { label: "伤害分", value: scoreEstimate.damageScore },
                { label: "护盾分", value: scoreEstimate.shieldScore },
                { label: "回合系数", value: scoreEstimate.turnCoeff },
                { label: "修正", value: scoreEstimate.modifier },
              ].map((item) => (
                <div key={item.label} className="flex justify-between gap-2">
                  <span className="text-muted-foreground">{item.label}</span>
                  <span className="font-mono tabular-nums">
                    {item.value !== undefined
                      ? formatDamage(item.value)
                      : "—"}
                  </span>
                </div>
              ))}
            </div>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="pb-3">
          <CardTitle className="flex items-center gap-2 text-sm">
            <ListTree className="h-4 w-4" aria-hidden="true" />
            逐回合详表
          </CardTitle>
        </CardHeader>
        <CardContent>
          <TurnDetailTable
            turns={activeView.turns}
            party={party}
            calcStats={calcStats}
            catalog={catalogData}
            title="逐回合明细"
          />
        </CardContent>
      </Card>

      <Card>
        <CardContent className="pt-6">
          <FloatProbChart
            risk={activeView.risk}
            distribution={activeView.distribution}
            interactive
            themeMode="auto"
            title="浮动概率曲线"
          />
        </CardContent>
      </Card>

      <div id="results-export" className="scroll-mt-4">
        <ExportCanvasView result={activeView} catalog={catalogData} />
      </div>
    </div>
  );
}
