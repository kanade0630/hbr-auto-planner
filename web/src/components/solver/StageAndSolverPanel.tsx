import { ClipboardList, SlidersHorizontal, Swords, Target } from "lucide-react";

import { useCatalogIndexQuery, useCatalogScoreAttacksQuery } from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { usePlannerStore } from "@/stores/plannerStore";
import { PinnedTimelineEditor } from "./PinnedTimelineEditor";
import { SolveProgressAndTopK } from "./SolveProgressAndTopK";
import { SolverOptionsCard } from "./SolverOptionsCard";
import { StageConfigCard } from "./StageConfigCard";

export function StageAndSolverPanel() {
  const catalogQuery = useCatalogIndexQuery();
  const scoreAttacksQuery = useCatalogScoreAttacksQuery();
  const stageMode = usePlannerStore((state) => state.stageMode);
  const targetTurns = usePlannerStore(
    (state) => state.solveOptions.targetTurns,
  );
  const catalog = catalogQuery.data;
  const catalogLoading = catalogQuery.isLoading;
  const catalogError = catalogQuery.isError;
  const scoreAttacks = scoreAttacksQuery.data?.scoreAttacks;
  const scoreAttacksLoading = scoreAttacksQuery.isLoading;
  const scoreAttacksError = scoreAttacksQuery.isError;

  return (
    <section className="space-y-5" aria-labelledby="stage-solver-panel-title">
      <div className="flex flex-col gap-3 rounded-xl border border-border bg-card p-5 shadow-sm sm:flex-row sm:items-center sm:justify-between">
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
          <Badge variant="secondary">
            {stageMode === "score-attack" ? "高分挑战" : "自定义木桩"} · T
            {targetTurns}
          </Badge>
          <Badge variant="outline">
            <Swords className="h-3.5 w-3.5" aria-hidden="true" />
            前端零数值公式
          </Badge>
          {catalogError && <Badge variant="warning">目录离线降级</Badge>}
          {catalogLoading && <Badge variant="secondary">加载目录中…</Badge>}
        </div>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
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
        <div className="flex items-center gap-2 px-1">
          <ClipboardList className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
          <h3 className="text-sm font-semibold">时间轴约束与手动复演</h3>
        </div>
        <PinnedTimelineEditor skills={catalog?.skills} />
      </div>

      <div className="space-y-2">
        <div className="flex items-center gap-2 px-1">
          <SlidersHorizontal
            className="h-4 w-4 text-muted-foreground"
            aria-hidden="true"
          />
          <h3 className="text-sm font-semibold">自动求解与候选方案</h3>
        </div>
        <SolveProgressAndTopK />
      </div>
    </section>
  );
}
