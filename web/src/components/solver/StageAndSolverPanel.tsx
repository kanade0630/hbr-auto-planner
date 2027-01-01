import {
  ClipboardList,
  Scale,
  ShieldCheck,
  SlidersHorizontal,
  Swords,
  Target,
} from "lucide-react";

import { useCatalogIndexQuery, useCatalogScoreAttacksQuery } from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { usePlannerStore } from "@/stores/plannerStore";
import { PinnedTimelineEditor } from "./PinnedTimelineEditor";
import { SolveProgressAndTopK } from "./SolveProgressAndTopK";
import { SolverOptionsCard } from "./SolverOptionsCard";
import { StageConfigCard } from "./StageConfigCard";
import {
  INCOMING_DAMAGE_MODE_META,
  PROBABILISTIC_MODE_META,
} from "./solverFormat";

export function StageAndSolverPanel() {
  const catalogQuery = useCatalogIndexQuery();
  const scoreAttacksQuery = useCatalogScoreAttacksQuery();
  const stageMode = usePlannerStore((state) => state.stageMode);
  const solveOptions = usePlannerStore((state) => state.solveOptions);
  const targetTurns = solveOptions.targetTurns;
  const catalog = catalogQuery.data;
  const catalogLoading = catalogQuery.isLoading;
  const catalogError = catalogQuery.isError;
  const scoreAttacks = scoreAttacksQuery.data?.scoreAttacks;
  const scoreAttacksLoading = scoreAttacksQuery.isLoading;
  const scoreAttacksError = scoreAttacksQuery.isError;
  const incomingDamageMeta =
    INCOMING_DAMAGE_MODE_META[solveOptions.incomingDamageMode];
  const probabilisticMeta =
    PROBABILISTIC_MODE_META[solveOptions.probabilisticMode];
  const incomingBadgeVariant =
    solveOptions.incomingDamageMode === "MAX_ROLL"
      ? "warning"
      : solveOptions.incomingDamageMode === "DISABLED"
        ? "secondary"
        : "outline";
  const isNoBreakEffective =
    solveOptions.survivalCheckEnabled &&
    solveOptions.noBreakCheckEnabled &&
    solveOptions.incomingDamageMode !== "DISABLED";

  return (
    <section className="space-y-5" aria-labelledby="stage-solver-panel-title">
      <div className="flex flex-col gap-3 rounded-xl border border-border/70 bg-card/95 p-5 shadow-card sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1">
          <h2
            id="stage-solver-panel-title"
            className="flex items-center gap-2 text-lg font-semibold"
          >
            <Target className="h-5 w-5 text-primary" aria-hidden="true" />
            关卡与求解工作台
          </h2>
          <p className="text-sm text-muted-foreground">
            依次配置关卡、求解参数与时间轴；所有战斗计算、评分与候选搜索均由后端完成。
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Badge variant="secondary" className="tabular-nums">
            {stageMode === "score-attack" ? "高分挑战" : "自定义木桩"} · T
            {targetTurns}
          </Badge>
          <Badge
            variant={incomingBadgeVariant}
            className="gap-1.5 tabular-nums"
          >
            <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
            受击：{incomingDamageMeta.shortLabel}
          </Badge>
          <Badge variant="outline" className="gap-1.5 tabular-nums">
            <Scale className="h-3.5 w-3.5" aria-hidden="true" />
            概率：{probabilisticMeta.shortLabel}
          </Badge>
          {isNoBreakEffective && (
            <Badge variant="success" className="gap-1.5">
              <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
              不破 DP
            </Badge>
          )}
          <Badge variant="outline">
            <Swords className="h-3.5 w-3.5" aria-hidden="true" />
            前端零数值公式
          </Badge>
          {catalogError && <Badge variant="warning">目录离线降级</Badge>}
          {catalogLoading && <Badge variant="secondary">加载目录中…</Badge>}
        </div>
      </div>

      <div className="grid gap-4 lg:grid-cols-2 lg:items-start">
        <StageConfigCard
          enemies={catalog?.enemies}
          scoreAttacks={scoreAttacks}
          catalogLoading={catalogLoading}
          catalogError={catalogError}
          scoreAttacksLoading={scoreAttacksLoading}
          scoreAttacksError={scoreAttacksError}
        />
        <SolverOptionsCard />
      </div>

      <div className="space-y-2">
        <div className="flex items-center justify-between gap-3 px-1">
          <div className="flex items-center gap-2">
            <span className="inline-flex h-7 w-7 items-center justify-center rounded-md border border-border/60 bg-muted/30 text-muted-foreground">
              <ClipboardList className="h-4 w-4" aria-hidden="true" />
            </span>
            <h3 className="text-sm font-semibold">时间轴约束与手动复演</h3>
          </div>
          <span className="text-xs font-medium text-muted-foreground tabular-nums">
            目标 T{targetTurns}
          </span>
        </div>
        <PinnedTimelineEditor skills={catalog?.skills} />
      </div>

      <div className="space-y-2">
        <div className="flex items-center justify-between gap-3 px-1">
          <div className="flex items-center gap-2">
            <span className="inline-flex h-7 w-7 items-center justify-center rounded-md border border-border/60 bg-muted/30 text-muted-foreground">
              <SlidersHorizontal className="h-4 w-4" aria-hidden="true" />
            </span>
            <h3 className="text-sm font-semibold">自动求解与候选方案</h3>
          </div>
          <span className="text-xs text-muted-foreground">后端搜索与排序</span>
        </div>
        <SolveProgressAndTopK />
      </div>
    </section>
  );
}
