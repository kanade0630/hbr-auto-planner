import {
  Activity,
  BarChart3,
  FlaskConical,
  LayoutDashboard,
  ListTree,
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
  extractOdRhythm,
  formatDamage,
  formatInteger,
  formatObjectiveLabel,
  formatProbabilityPercent,
  normalizeCandidateResult,
  normalizeSimulationResult,
  type NormalizedResultView,
} from "./resultFormatters";
import { TurnDetailTable } from "./TurnDetailTable";

export function ResultsWorkbench(props: { className?: string }) {
  const solveResult = usePlannerStore((state) => state.solveResult);
  const selectedCandidateIndex = usePlannerStore(
    (state) => state.selectedCandidateIndex,
  );
  const simulationResult = usePlannerStore((state) => state.simulationResult);
  const selectCandidate = usePlannerStore((state) => state.selectCandidate);
  const party = usePlannerStore((state) => state.party);
  const calcStats = usePlannerStore((state) => state.calcStats);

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

  if (!activeView) {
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
          <div className="rounded-lg border border-dashed border-border bg-muted/30 px-4 py-10 text-center text-sm text-muted-foreground">
            运行一次求解或手动复演后，这里会自动展示摘要、逐回合详表、浮动概率曲线与长图导出画布。
          </div>
        </CardContent>
      </Card>
    );
  }

  const odRhythm = extractOdRhythm(activeView.turns);
  const scoreEstimate = activeView.scoreEstimate;

  return (
    <div className={cn("space-y-4", props.className)}>
      <Card>
        <CardHeader className="pb-3">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <CardTitle className="flex items-center gap-2">
              <LayoutDashboard className="h-4 w-4" aria-hidden="true" />
              结果分析工作台
            </CardTitle>
            <div className="flex flex-wrap items-center gap-2">
              {candidateView && simulationView && (
                <div className="flex items-center gap-1 rounded-lg border border-border bg-muted/40 p-1">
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
                    求解候选方案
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
                    手动复演结果
                  </Button>
                </div>
              )}
            </div>
          </div>
          <CardDescription>
            全部字段均来自后端求解 / 复演快照，前端仅做展示格式化与图表坐标投影。
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {activeSource === "candidate" &&
            candidates.length > 1 && (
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
                    <span className="ml-1 font-mono text-[11px] opacity-80">
                      {formatInteger(
                        candidate.estimatedScore ?? candidate.totalDamage,
                      )}
                    </span>
                  </Button>
                ))}
              </div>
            )}

          <div className="flex flex-wrap items-center gap-2">
            <Badge variant={activeView.source === "candidate" ? "default" : "secondary"}>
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
              <Badge variant="outline" className="font-mono">
                目标值 {formatInteger(activeView.objectiveValue)}
              </Badge>
            )}
            <Badge variant="outline">
              总回合 T{activeView.totalTurns ?? activeView.turns.length}
            </Badge>
            <Badge variant="outline">OD 节奏 {odRhythm}</Badge>
          </div>

          <div className="grid grid-cols-2 gap-2 sm:grid-cols-3 lg:grid-cols-6">
            {[
              {
                label: "预估总分",
                value: formatInteger(
                  activeView.estimatedScore ?? scoreEstimate?.totalScore,
                ),
              },
              {
                label: "总伤害",
                value: formatDamage(activeView.totalDamage),
              },
              {
                label: "单次最高伤",
                value: formatDamage(activeView.maxSingleDamage),
              },
              {
                label: "90% 保底伤",
                value: formatDamage(activeView.risk?.floorDamage90),
              },
              {
                label: "95% 保底伤",
                value: formatDamage(activeView.risk?.floorDamage95),
              },
              {
                label: "目标伤达成率",
                value: formatProbabilityPercent(
                  activeView.risk?.reachTargetProbability,
                  1,
                ),
              },
            ].map((item) => (
              <div
                key={item.label}
                className="rounded-md border border-border bg-muted/20 px-3 py-2"
              >
                <div className="text-[11px] text-muted-foreground">
                  {item.label}
                </div>
                <div className="mt-0.5 font-mono text-sm font-semibold">
                  {item.value}
                </div>
              </div>
            ))}
          </div>

          {scoreEstimate && (
            <div className="grid grid-cols-2 gap-2 rounded-md border border-border bg-muted/20 px-3 py-2 text-xs sm:grid-cols-3 lg:grid-cols-6">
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
                  <span className="font-mono">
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
            title="浮动概率曲线"
          />
        </CardContent>
      </Card>

      <ExportCanvasView result={activeView} catalog={catalogData} />
    </div>
  );
}
