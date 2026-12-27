import {
  AlertTriangle,
  CheckCircle2,
  ImageDown,
  Loader2,
} from "lucide-react";
import { toPng } from "html-to-image";
import { useCallback, useMemo, useRef, useState } from "react";

import {
  useCatalogIndexQuery,
  type CatalogIndexResponse,
} from "@/api/client";
import { FloatProbChart } from "@/components/results/FloatProbChart";
import {
  buildTimestampedFileName,
  createCatalogLookup,
  extractOdRhythm,
  formatDamage,
  formatDateTime,
  formatDecimal,
  formatInteger,
  formatObjectiveLabel,
  formatProbabilityPercent,
  normalizeCandidateResult,
  normalizeSimulationResult,
  type NormalizedResultView,
} from "@/components/results/resultFormatters";
import { TurnDetailTable } from "@/components/results/TurnDetailTable";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { PARTY_SLOT_COUNT, usePlannerStore } from "@/stores/plannerStore";

type ExportStatus = "idle" | "rendering" | "done" | "error";

export type ExportCanvasViewProps = {
  result?: NormalizedResultView | null;
  catalog?: CatalogIndexResponse;
  className?: string;
};

const EXPORT_PIXEL_RATIO = 2;
const SLOT_ROW_LABELS = ["前排", "前排", "前排", "后排", "后排", "后排"] as const;

function buildAccessoryLabels(member: {
  ring?: boolean;
  silverNecklace?: boolean;
  hpEarring?: boolean;
}): string[] {
  const labels: string[] = [];
  if (member.ring) {
    labels.push("戒指");
  }
  if (member.silverNecklace) {
    labels.push("银链");
  }
  if (member.hpEarring) {
    labels.push("HP耳环");
  }
  return labels;
}

export function ExportCanvasView(props: ExportCanvasViewProps = {}) {
  const canvasRef = useRef<HTMLDivElement>(null);
  const [status, setStatus] = useState<ExportStatus>("idle");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [exportedFileName, setExportedFileName] = useState<string | null>(null);

  const solveResult = usePlannerStore((state) => state.solveResult);
  const selectedCandidateIndex = usePlannerStore(
    (state) => state.selectedCandidateIndex,
  );
  const simulationResult = usePlannerStore((state) => state.simulationResult);
  const party = usePlannerStore((state) => state.party);
  const calcStats = usePlannerStore((state) => state.calcStats);
  const stageMode = usePlannerStore((state) => state.stageMode);
  const mode = usePlannerStore((state) => state.mode);
  const scoreAttackId = usePlannerStore((state) => state.scoreAttackId);
  const ruleLabels = usePlannerStore((state) => state.ruleLabels);
  const enemy = usePlannerStore((state) => state.enemy);
  const maxTurns = usePlannerStore((state) => state.maxTurns);
  const solveOptions = usePlannerStore((state) => state.solveOptions);

  const catalogQuery = useCatalogIndexQuery();
  const catalog = props.catalog ?? catalogQuery.data;

  const storeResult = useMemo<NormalizedResultView | null>(() => {
    const candidates = solveResult?.candidates ?? [];
    const selectedCandidate =
      selectedCandidateIndex !== null &&
      selectedCandidateIndex >= 0 &&
      selectedCandidateIndex < candidates.length
        ? candidates[selectedCandidateIndex]
        : undefined;
    if (selectedCandidate) {
      return normalizeCandidateResult(
        selectedCandidate,
        solveResult?.objective ?? solveOptions.objective,
      );
    }
    if (simulationResult) {
      return normalizeSimulationResult(simulationResult);
    }
    return null;
  }, [
    selectedCandidateIndex,
    simulationResult,
    solveOptions.objective,
    solveResult,
  ]);

  const result = props.result ?? storeResult;
  const lookup = useMemo(() => createCatalogLookup(catalog), [catalog]);

  const exportTimestamp = useMemo(() => new Date(), []);
  const actualTurns =
    result?.totalTurns ??
    result?.turns.length ??
    result?.finalState?.turn ??
    undefined;
  const odRhythm = result ? extractOdRhythm(result.turns) : "—";
  const enemyName = lookup.resolveEnemyName(
    enemy.enemyId,
    enemy.enemyLabel || undefined,
  );

  const handleExport = useCallback(async () => {
    const node = canvasRef.current;
    if (!node) {
      setStatus("error");
      setErrorMessage("未找到导出画布节点");
      return;
    }

    setStatus("rendering");
    setErrorMessage(null);

    try {
      await document.fonts.ready;
      const dataUrl = await toPng(node, {
        pixelRatio: EXPORT_PIXEL_RATIO,
        cacheBust: true,
        backgroundColor: "#ffffff",
      });

      const fileName = buildTimestampedFileName(
        "hbr-rotation",
        mode,
        actualTurns,
        "png",
        new Date(),
      );
      const link = document.createElement("a");
      link.download = fileName;
      link.href = dataUrl;
      document.body.appendChild(link);
      link.click();
      link.remove();

      setExportedFileName(fileName);
      setStatus("done");
    } catch (error) {
      setStatus("error");
      setErrorMessage(
        error instanceof Error ? error.message : "导出失败，请稍后重试",
      );
    }
  }, [actualTurns, mode]);

  return (
    <section className={cn("space-y-3", props.className)}>
      <div className="flex flex-wrap items-center gap-3">
        <Button
          type="button"
          onClick={() => void handleExport()}
          disabled={status === "rendering"}
        >
          {status === "rendering" ? (
            <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
          ) : (
            <ImageDown className="h-4 w-4" aria-hidden="true" />
          )}
          导出高清 PNG
        </Button>

        <div className="flex items-center gap-2" aria-live="polite">
          {status === "idle" && (
            <Badge variant="outline">待导出 · 1200px × pixelRatio 2</Badge>
          )}
          {status === "rendering" && (
            <Badge variant="secondary">
              <Loader2 className="h-3 w-3 animate-spin" aria-hidden="true" />
              正在渲染 PNG…
            </Badge>
          )}
          {status === "done" && (
            <Badge variant="success">
              <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
              已导出 {exportedFileName ?? "PNG"}
            </Badge>
          )}
          {status === "error" && (
            <Badge variant="destructive">
              <AlertTriangle className="h-3 w-3" aria-hidden="true" />
              {errorMessage ?? "导出失败"}
            </Badge>
          )}
        </div>
      </div>

      <div className="overflow-x-auto rounded-lg border border-dashed border-border bg-muted/30 p-4">
        <div
          ref={canvasRef}
          className="w-[1200px] min-w-[1200px] bg-white p-8 text-slate-900"
        >
          <header className="flex items-start justify-between gap-6 border-b border-slate-200 pb-4">
            <div className="space-y-1">
              <p className="text-[11px] uppercase tracking-[0.24em] text-slate-500">
                HBR AUTO ROTATION PLANNER
              </p>
              <h2 className="text-2xl font-semibold text-slate-900">
                HBR 自动排轴系统 · 结果分析长图
              </h2>
              <p className="text-xs text-slate-500">
                来源：{result?.label ?? "尚未生成求解或复演结果"}
              </p>
            </div>
            <div className="text-right text-[11px] leading-5 text-slate-500">
              <p>
                关卡 / 模式：
                {stageMode === "score-attack" ? "高分挑战" : "自定义木桩"} ·{" "}
                {mode}
              </p>
              <p>
                关卡编号：{scoreAttackId ?? "—"} · 敌人：{enemyName}
              </p>
              <p>
                规则词条：
                {ruleLabels.length > 0 ? ruleLabels.join("、") : "—"}
              </p>
              <p>导出时间：{formatDateTime(exportTimestamp)}</p>
            </div>
          </header>

          <section className="mt-5">
            <h3 className="text-sm font-semibold text-slate-800">核心摘要</h3>
            <div className="mt-2 grid grid-cols-6 gap-2.5">
              {[
                {
                  label: "优化目标",
                  value: formatObjectiveLabel(result?.objective),
                },
                {
                  label: "候选名次",
                  value:
                    result?.rank !== undefined ? `#${result.rank}` : "—",
                },
                {
                  label: "目标回合 / 实际回合",
                  value: `T${maxTurns} / T${actualTurns ?? "—"}`,
                },
                {
                  label: "预估总分",
                  value: formatInteger(
                    result?.estimatedScore ?? result?.scoreEstimate?.totalScore,
                  ),
                },
                {
                  label: "总伤害",
                  value: formatDamage(result?.totalDamage),
                },
                {
                  label: "单次最高伤",
                  value: formatDamage(result?.maxSingleDamage),
                },
                {
                  label: "90% 保底伤",
                  value: formatDamage(result?.risk?.floorDamage90),
                },
                {
                  label: "95% 保底伤",
                  value: formatDamage(result?.risk?.floorDamage95),
                },
                {
                  label: "期望伤",
                  value: formatDamage(result?.risk?.expectedDamage),
                },
                {
                  label: "目标伤达成率",
                  value: formatProbabilityPercent(
                    result?.risk?.reachTargetProbability,
                    1,
                  ),
                },
                {
                  label: "目标伤",
                  value: formatDamage(result?.risk?.targetDamage),
                },
                {
                  label: "OD 节奏",
                  value: odRhythm,
                },
              ].map((item) => (
                <div
                  key={item.label}
                  className="rounded-md border border-slate-200 bg-slate-50 px-2.5 py-2"
                >
                  <div className="text-[10px] text-slate-500">
                    {item.label}
                  </div>
                  <div className="mt-0.5 truncate font-mono text-xs font-semibold text-slate-900">
                    {item.value}
                  </div>
                </div>
              ))}
            </div>
          </section>

          <section className="mt-6">
            <h3 className="text-sm font-semibold text-slate-800">
              6 角色队伍摘要
            </h3>
            <div className="mt-2 grid grid-cols-3 gap-3">
              {Array.from({ length: PARTY_SLOT_COUNT }).map((_, slotIndex) => {
                const member =
                  party.find((item) => item.index === slotIndex) ??
                  party[slotIndex];
                const calcMember =
                  calcStats?.members?.find(
                    (item) => item.index === slotIndex,
                  ) ?? calcStats?.members?.[slotIndex];
                const styleName = lookup.resolveStyleName(
                  member?.styleId ?? calcMember?.styleId,
                  member?.characterLabel || calcMember?.characterLabel,
                );
                const carriedSkillIds = member?.skillIds ?? [];
                const skillNames =
                  carriedSkillIds.length > 0
                    ? carriedSkillIds.map((skillId) =>
                        lookup.resolveSkillName(skillId, slotIndex, calcStats),
                      )
                    : (calcMember?.availableSkills ?? [])
                        .map(
                          (skill) =>
                            skill.nameZh || skill.nameJa || skill.label || "",
                        )
                        .filter((name) => name.length > 0);
                const accessoryLabels = member
                  ? buildAccessoryLabels(member)
                  : [];
                const str = member?.str ?? calcMember?.finalStats?.str;
                const dex = member?.dex ?? calcMember?.finalStats?.dex;
                const vit = member?.vit ?? calcMember?.finalStats?.vit;
                const spr = member?.spr ?? calcMember?.finalStats?.spr;
                const intel = member?.intel ?? calcMember?.finalStats?.intel;
                const luck = member?.luck ?? calcMember?.finalStats?.luck;
                const dp = member?.dp ?? calcMember?.finalDp;
                const hp = member?.hp ?? calcMember?.finalHp;
                const hasAnySixStat = [str, dex, vit, spr, intel, luck].some(
                  (value) => value !== undefined,
                );
                const statText = hasAnySixStat
                  ? `STR ${formatDecimal(str, 0)} · DEX ${formatDecimal(
                      dex,
                      0,
                    )} · VIT ${formatDecimal(vit, 0)} · SPR ${formatDecimal(
                      spr,
                      0,
                    )} · INT ${formatDecimal(intel, 0)} · LUK ${formatDecimal(
                      luck,
                      0,
                    )}`
                  : "—";

                return (
                  <div
                    key={slotIndex}
                    className="rounded-md border border-slate-200 bg-white p-3"
                  >
                    <div className="flex items-center justify-between">
                      <span className="text-xs font-semibold text-slate-800">
                        {SLOT_ROW_LABELS[slotIndex]} {slotIndex + 1}
                      </span>
                      <span className="rounded bg-slate-100 px-1.5 py-0.5 text-[10px] text-slate-600">
                        突破 {member?.limitBreak ?? "—"} / 技能 Lv.
                        {member?.skillLevel ?? "—"}
                      </span>
                    </div>
                    <div className="mt-1.5 text-sm font-semibold text-slate-900">
                      {styleName}
                    </div>
                    <div className="mt-1 text-[11px] leading-4 text-slate-600">
                      技能：
                      {skillNames.length > 0 ? skillNames.join(" / ") : "—"}
                    </div>
                    <div className="mt-1 text-[11px] leading-4 text-slate-600">
                      饰品：
                      {accessoryLabels.length > 0
                        ? accessoryLabels.join(" / ")
                        : "—"}
                    </div>
                    <div className="mt-1 text-[11px] leading-4 text-slate-600">
                      六维：{statText}
                    </div>
                    <div className="mt-1 text-[11px] leading-4 text-slate-600">
                      最终 DP {formatDecimal(dp, 1)} · 最终 HP{" "}
                      {formatDecimal(hp, 1)}
                    </div>
                  </div>
                );
              })}
            </div>
          </section>

          <section className="mt-6">
            <TurnDetailTable
              turns={result?.turns ?? []}
              party={party}
              calcStats={calcStats}
              catalog={catalog}
              staticLayout
              title="完整逐回合详表"
            />
          </section>

          <section className="mt-6">
            <FloatProbChart
              risk={result?.risk}
              distribution={result?.distribution}
              interactive={false}
              title="浮动概率曲线（静态）"
            />
          </section>

          <footer className="mt-6 border-t border-slate-200 pt-3 text-[11px] leading-4 text-slate-500">
            本长图由纯展示薄前端生成，所有伤害、破坏率、SP / OD、评分与浮动概率结果均来自后端求解器 /
            模拟器快照，前端仅做字段格式化与图表坐标投影，不含任何游戏数值公式。
          </footer>
        </div>
      </div>
    </section>
  );
}
