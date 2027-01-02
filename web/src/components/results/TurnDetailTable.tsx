import {
  AlertTriangle,
  ChevronDown,
  ChevronRight,
  Flame,
  Pause,
  ShieldOff,
  Sparkles,
  Timer,
  Zap,
} from "lucide-react";
import { useState } from "react";

import type {
  BattleStateSnapshot,
  CalcStatsResponse,
  CatalogIndexResponse,
  PartyMemberRequest,
  StatusEntrySnapshot,
  TurnSimulationRecord,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";

import {
  createCatalogLookup,
  extractMemberMarks,
  formatDamage,
  formatDecimal,
  formatElementLabel,
  formatPercent,
  formatProbabilityPercent,
  formatSigned,
  formatTargetLabel,
  isActionLog,
  isTurnEventLog,
  toFiniteNumber,
  type ActionLogEntry,
  type ElementMarkEntry,
  type TurnEventLogEntry,
} from "./resultFormatters";

export type TurnDetailTableProps = {
  turns: TurnSimulationRecord[];
  party?: PartyMemberRequest[];
  calcStats?: CalcStatsResponse | null;
  catalog?: CatalogIndexResponse;
  staticLayout?: boolean;
  title?: string;
  emptyMessage?: string;
};

const COLLAPSE_THRESHOLD = 4;

type ColumnClasses = {
  border: string;
  head: string;
  headText: string;
  cell: string;
  label: string;
  subtle: string;
};

const INTERACTIVE_CLASSES: ColumnClasses = {
  border: "border-border",
  head: "bg-card/95 backdrop-blur-sm",
  headText: "text-muted-foreground",
  cell: "",
  label: "text-foreground",
  subtle: "text-muted-foreground",
};

const STATIC_CLASSES: ColumnClasses = {
  border: "border-slate-200",
  head: "bg-slate-100",
  headText: "text-slate-600",
  cell: "",
  label: "text-slate-900",
  subtle: "text-slate-500",
};

const MARK_BADGE_CLASSES: Record<ElementMarkEntry["key"], string> = {
  fire: "border-rose-200 bg-rose-50 text-rose-700",
  ice: "border-sky-200 bg-sky-50 text-sky-700",
  thunder: "border-amber-200 bg-amber-50 text-amber-700",
  light: "border-yellow-200 bg-yellow-50 text-yellow-700",
  dark: "border-violet-200 bg-violet-50 text-violet-700",
};

const MARK_BADGE_DARK_CLASSES: Record<ElementMarkEntry["key"], string> = {
  fire: "dark:border-rose-500/40 dark:bg-rose-950/50 dark:text-rose-200",
  ice: "dark:border-sky-500/40 dark:bg-sky-950/50 dark:text-sky-200",
  thunder: "dark:border-amber-500/40 dark:bg-amber-950/50 dark:text-amber-200",
  light: "dark:border-yellow-500/40 dark:bg-yellow-950/50 dark:text-yellow-200",
  dark: "dark:border-violet-500/40 dark:bg-violet-950/50 dark:text-violet-200",
};

/**
 * 交互模式补齐暗色变体，白底静态海报保持纯浅色打印配色。
 */
const STATIC_LOCK_CLASSES: Record<string, string> = {
  "border-orange-300 bg-orange-50 text-orange-800":
    "dark:border-orange-300 dark:bg-orange-50 dark:text-orange-800",
  "border-rose-300 bg-rose-50 text-rose-700":
    "dark:border-rose-300 dark:bg-rose-50 dark:text-rose-700",
  "border-indigo-200 bg-indigo-50 text-indigo-700":
    "dark:border-indigo-200 dark:bg-indigo-50 dark:text-indigo-700",
  "border-red-300 bg-red-50 text-red-700":
    "dark:border-red-300 dark:bg-red-50 dark:text-red-700",
  "border-amber-300 bg-amber-50 text-amber-800":
    "dark:border-amber-300 dark:bg-amber-50 dark:text-amber-800",
  "border-slate-300 bg-white text-slate-600":
    "dark:border-slate-300 dark:bg-white dark:text-slate-600",
  "border-sky-300 bg-sky-50 text-sky-800":
    "dark:border-sky-300 dark:bg-sky-50 dark:text-sky-800",
  "border-rose-300 bg-rose-50 text-rose-800":
    "dark:border-rose-300 dark:bg-rose-50 dark:text-rose-800",
};

function themedTone(
  light: string,
  dark: string,
  staticLayout: boolean,
): string {
  if (!staticLayout) {
    return `${light} ${dark}`;
  }
  // 白底静态海报即使处于全局暗色主题，也要用同名 dark 变体锁定浅色打印配色
  const lockedLight = STATIC_LOCK_CLASSES[light];
  return lockedLight ? `${light} ${lockedLight}` : light;
}

type EnemySlotView = {
  slotIndex: number;
  label?: string;
  alive: boolean;
  barIndex?: number;
  dp?: number;
  hp?: number;
  breakRate?: number;
  broken: boolean;
  elementShieldRemaining: number;
  inscriptionDamage: number;
  inscriptionHits: number;
  breakDownTurns: number;
  chargeSteps: number;
  countdownTurns: number;
};

/**
 * 解析当前回合快照中的敌方槽位列表，兼容单敌标量与多敌数组字段。
 */
function buildEnemySlots(state: BattleStateSnapshot | undefined): {
  isMultiEnemy: boolean;
  slots: EnemySlotView[];
} {
  const aliveArr = state?.enemyAlive ?? [];
  const labelArr = state?.enemyLabels ?? [];
  const barArr = state?.enemyBarIndices ?? [];
  const dpArr = state?.enemyDps ?? [];
  const hpArr = state?.enemyHps ?? [];
  const breakRateArr = state?.enemyBreakRates ?? [];
  const brokenArr = state?.enemyBrokens ?? [];
  const shieldArr = state?.enemyElementShieldRemainings ?? [];
  const insDmgArr = state?.enemyInscriptionDamages ?? [];
  const insHitArr = state?.enemyInscriptionHits ?? [];
  const breakDownArr = state?.enemyBreakDownTurns ?? [];
  const chargeArr = state?.enemyChargeSteps ?? [];
  const countdownArr = state?.enemyCountdownTurns ?? [];

  const hasNonEmptyLabel = labelArr.some((label) =>
    Boolean(label && label.trim()),
  );
  const hasSecondaryAlive =
    aliveArr.length > 1 && aliveArr.slice(1).some(Boolean);
  const hasSecondaryLabel =
    labelArr.length > 1 &&
    labelArr.slice(1).some((label) => Boolean(label && label.trim()));
  const isMultiEnemy =
    (aliveArr.length > 1 && (hasSecondaryAlive || hasNonEmptyLabel)) ||
    hasSecondaryLabel;

  const toSlotView = (slotIndex: number): EnemySlotView => {
    const isPrimary = slotIndex === 0;
    const rawLabel = labelArr[slotIndex]?.trim();
    const alive =
      aliveArr.length > slotIndex ? Boolean(aliveArr[slotIndex]) : true;
    const barIndex =
      toFiniteNumber(barArr[slotIndex]) ??
      (isPrimary ? toFiniteNumber(state?.barIndex) : undefined);
    const dp =
      toFiniteNumber(dpArr[slotIndex]) ??
      (isPrimary ? toFiniteNumber(state?.enemyDp) : undefined);
    const hp =
      toFiniteNumber(hpArr[slotIndex]) ??
      (isPrimary ? toFiniteNumber(state?.enemyHp) : undefined);
    const breakRate =
      toFiniteNumber(breakRateArr[slotIndex]) ??
      (isPrimary ? toFiniteNumber(state?.breakRate) : undefined);
    const broken =
      brokenArr.length > slotIndex
        ? Boolean(brokenArr[slotIndex])
        : isPrimary
          ? Boolean(state?.broken)
          : false;
    const elementShieldRemaining =
      toFiniteNumber(shieldArr[slotIndex]) ??
      (isPrimary ? toFiniteNumber(state?.elementShieldRemaining) ?? 0 : 0);
    const inscriptionDamage = toFiniteNumber(insDmgArr[slotIndex]) ?? 0;
    const inscriptionHits = toFiniteNumber(insHitArr[slotIndex]) ?? 0;
    const positiveValue = (value: unknown): number => {
      const parsed = toFiniteNumber(value);
      return parsed !== undefined && parsed > 0 ? parsed : 0;
    };
    const breakDownTurns = positiveValue(breakDownArr[slotIndex]);
    const chargeSteps = positiveValue(chargeArr[slotIndex]);
    const countdownTurns = positiveValue(countdownArr[slotIndex]);

    return {
      slotIndex,
      ...(rawLabel ? { label: rawLabel } : {}),
      alive,
      ...(barIndex !== undefined ? { barIndex } : {}),
      ...(dp !== undefined ? { dp } : {}),
      ...(hp !== undefined ? { hp } : {}),
      ...(breakRate !== undefined ? { breakRate } : {}),
      broken,
      elementShieldRemaining,
      inscriptionDamage,
      inscriptionHits,
      breakDownTurns,
      chargeSteps,
      countdownTurns,
    };
  };

  if (!isMultiEnemy) {
    return {
      isMultiEnemy: false,
      slots: [toSlotView(0)],
    };
  }

  const maxLen = Math.max(
    aliveArr.length,
    labelArr.length,
    barArr.length,
    dpArr.length,
    hpArr.length,
    breakRateArr.length,
    brokenArr.length,
    shieldArr.length,
    insDmgArr.length,
    insHitArr.length,
    breakDownArr.length,
    chargeArr.length,
    countdownArr.length,
    1,
  );
  const slots: EnemySlotView[] = [];
  for (let slotIndex = 0; slotIndex < maxLen; slotIndex += 1) {
    const view = toSlotView(slotIndex);
    const hasMeaningfulData =
      slotIndex === 0 ||
      view.alive ||
      Boolean(view.label) ||
      (view.dp ?? 0) > 0 ||
      (view.hp ?? 0) > 0 ||
      view.elementShieldRemaining > 0 ||
      view.inscriptionDamage > 0 ||
      view.inscriptionHits > 0 ||
      view.breakDownTurns > 0 ||
      view.chargeSteps > 0 ||
      view.countdownTurns > 0;
    if (hasMeaningfulData) {
      slots.push(view);
    }
  }
  return { isMultiEnemy: true, slots };
}

function resolveSlotLabel(
  memberIndex: number | undefined,
  state: BattleStateSnapshot | undefined,
): string {
  if (memberIndex === undefined) {
    return "未知成员";
  }
  const order = state?.order;
  if (Array.isArray(order)) {
    const position = order.indexOf(memberIndex);
    if (position >= 0 && position < 3) {
      return `前排 ${position + 1}`;
    }
    if (position >= 3 && position < 6) {
      return `后排 ${position - 2}`;
    }
  }
  if (memberIndex < 3) {
    return `前排 ${memberIndex + 1}`;
  }
  return `后排 ${memberIndex - 2}`;
}

function StatusStack({
  statuses,
  staticLayout,
  classes,
}: {
  statuses: StatusEntrySnapshot[];
  staticLayout: boolean;
  classes: ColumnClasses;
}) {
  const [expanded, setExpanded] = useState(false);

  if (statuses.length === 0) {
    return <span className={classes.subtle}>—</span>;
  }

  const collapsible = !staticLayout && statuses.length > COLLAPSE_THRESHOLD;
  const visibleStatuses =
    collapsible && !expanded
      ? statuses.slice(0, COLLAPSE_THRESHOLD)
      : statuses;

  return (
    <div className="space-y-1">
      {visibleStatuses.map((status, index) => (
        <div
          key={`${status.id ?? "status"}-${status.owner ?? "o"}-${
            status.target ?? "t"
          }-${index}`}
          className={cn(
            "rounded border px-1.5 py-0.5 text-[11px] leading-4",
            staticLayout
              ? "border-slate-200 bg-slate-50"
              : "border-border bg-muted/40 dark:border-[var(--border-glass)]",
          )}
        >
          <span className={cn("font-medium", classes.label)}>
            #{status.id ?? "—"}
          </span>
          <span className={classes.subtle}>
            {" "}
            值 {formatDecimal(status.value, 2)} · 余 {status.remaining ?? "—"} ·{" "}
            {status.owner ?? "—"}→{status.target ?? "—"}
          </span>
          {status.passive && (
            <span
              className={cn(
                "ml-1 font-medium",
                staticLayout
                  ? "text-sky-700"
                  : "text-sky-600 dark:text-sky-300",
              )}
            >
              被动
            </span>
          )}
        </div>
      ))}
      {collapsible && (
        <Button
          type="button"
          variant="ghost"
          size="sm"
          className="h-6 px-1.5 text-[11px]"
          onClick={() => setExpanded((value) => !value)}
        >
          {expanded ? (
            <ChevronDown className="h-3 w-3" aria-hidden="true" />
          ) : (
            <ChevronRight className="h-3 w-3" aria-hidden="true" />
          )}
          {expanded ? "收起" : `展开全部（共 ${statuses.length} 条）`}
        </Button>
      )}
    </div>
  );
}

export function TurnDetailTable(props: TurnDetailTableProps) {
  const {
    turns,
    party,
    calcStats,
    catalog,
    staticLayout = false,
    title = "逐回合详表",
    emptyMessage = "暂无复演回合数据，请先在“关卡与求解”中运行求解或手动复演。",
  } = props;

  const lookup = createCatalogLookup(catalog);
  const classes = staticLayout ? STATIC_CLASSES : INTERACTIVE_CLASSES;

  if (turns.length === 0) {
    return (
      <section className="space-y-2">
        <h3
          className={cn(
            "text-sm font-semibold",
            staticLayout ? "text-slate-800" : "text-foreground",
          )}
        >
          {title}
        </h3>
        <div
          className={cn(
            "rounded-md border border-dashed px-4 py-8 text-center text-xs",
            staticLayout
              ? "border-slate-300 bg-slate-50 text-slate-500"
              : "border-border bg-muted/30 text-muted-foreground",
          )}
        >
          {emptyMessage}
        </div>
      </section>
    );
  }

  const table = (
    <table
      className={cn(
        "w-full border-collapse text-left text-[11px] tabular-nums",
        staticLayout ? "table-fixed" : "min-w-[1260px]",
      )}
    >
      <colgroup>
        <col className={staticLayout ? "w-[9%]" : "w-[112px]"} />
        <col className={staticLayout ? "w-[19%]" : "w-[230px]"} />
        <col className={staticLayout ? "w-[20%]" : "w-[250px]"} />
        <col className={staticLayout ? "w-[10%]" : "w-[116px]"} />
        <col className={staticLayout ? "w-[16%]" : "w-[208px]"} />
        <col className={staticLayout ? "w-[14%]" : "w-[172px]"} />
        <col className={staticLayout ? "w-[12%]" : "w-[172px]"} />
      </colgroup>
      <thead
        className={cn(
          classes.head,
          !staticLayout && "sticky top-0 z-10",
        )}
      >
        <tr>
          {[
            "回合 / 类型",
            "本回合行动",
            "6 人 SP",
            "OD 槽",
            "敌方状态",
            "生效状态栈",
            "事件与日志",
          ].map((column) => (
            <th
              key={column}
              scope="col"
              className={cn(
                "border px-2 py-2 align-top text-[11px] font-semibold",
                classes.border,
                classes.headText,
                !staticLayout && "sticky top-0 z-10",
              )}
            >
              {column}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {turns.map((record, index) => {
          const state = record.state;
          const previousState = turns[index - 1]?.state;
          const logs = record.logs ?? [];
          const actionLogs = logs.filter((entry) =>
            isActionLog(entry),
          ) as ActionLogEntry[];
          const eventLogs = logs.filter((entry) =>
            isTurnEventLog(entry),
          ) as unknown as TurnEventLogEntry[];
          const turnNumber =
            toFiniteNumber(state?.turn) ??
            (toFiniteNumber(record.turnIndex) ?? index) + 1;
          const activeOdLevel = toFiniteNumber(state?.activeOdLevel) ?? 0;
          const turnKind = state?.turnKind;
          const spValues = state?.sp ?? [];
          const order = state?.order;
          const statuses = state?.statuses ?? [];
          const pendingOdQueue = state?.pendingOdQueue ?? [];
          const synchroGauge = toFiniteNumber(state?.synchroGauge) ?? 0;
          const synchroBurstActive = Boolean(state?.synchroBurstActive);
          const synchroFullOdGranted = Boolean(state?.synchroFullOdGranted);
          const synchroBacklineActionUnlocked = Boolean(
            state?.synchroBacklineActionUnlocked,
          );
          const hasSynchroInfo =
            synchroGauge > 0 ||
            synchroBurstActive ||
            synchroFullOdGranted ||
            synchroBacklineActionUnlocked;
          const transcendenceGauge =
            toFiniteNumber(state?.elementTranscendenceGauge) ?? 0;
          const transcendenceBurstActive = Boolean(
            state?.elementTranscendenceBurstActive,
          );
          const hasHighBoost = Array.isArray(state?.highBoostActive)
            ? state.highBoostActive.some(Boolean)
            : false;
          const suspendedNormalTurn = state?.suspendedNormalTurn === true;
          const allOutAttackAvailable =
            state?.allOutAttackAvailable === true;
          const enemyInfo = buildEnemySlots(state);
          // 行首色带优先级：挂起主回合 > OD 回合 > EXTRA 回合 > 常规
          const rowAccentClass = suspendedNormalTurn
            ? "border-l-[3px] border-l-orange-500"
            : activeOdLevel > 0 || turnKind === "OD"
              ? "border-l-[3px] border-l-amber-500"
              : turnKind === "EXTRA"
                ? "border-l-[3px] border-l-violet-500"
                : staticLayout
                  ? "border-l-[3px] border-l-slate-300"
                  : "border-l-[3px] border-l-transparent";

          return (
            <tr
              key={`${turnNumber}-${state?.subTurn ?? 0}-${index}`}
              className={cn(
                "align-top",
                staticLayout
                  ? index % 2 === 1
                    ? "bg-slate-50/70"
                    : "bg-white"
                  : cn(
                      "transition-colors hover:bg-accent/35",
                      index % 2 === 1 ? "bg-muted/20" : "",
                    ),
              )}
            >
              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                  rowAccentClass,
                )}
              >
                <div className={cn("font-semibold", classes.label)}>
                  T{turnNumber}
                  <span className={cn("ml-1 font-normal", classes.subtle)}>
                    / {state?.subTurn ?? "—"}
                  </span>
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-1">
                  {suspendedNormalTurn && (
                    <Badge
                      variant="outline"
                      className={cn(
                        "shrink-0 whitespace-nowrap px-1.5 py-0 text-[10px] leading-4",
                        themedTone(
                          "border-orange-300 bg-orange-50 text-orange-800",
                          "dark:border-orange-500/50 dark:bg-orange-950/60 dark:text-orange-200",
                          staticLayout,
                        ),
                      )}
                    >
                      <Pause className="h-2.5 w-2.5" aria-hidden="true" />
                      挂起主回合
                    </Badge>
                  )}
                  {allOutAttackAvailable && (
                    <Badge
                      variant="outline"
                      className={cn(
                        "shrink-0 whitespace-nowrap px-1.5 py-0 text-[10px] leading-4",
                        themedTone(
                          "border-rose-300 bg-rose-50 text-rose-700",
                          "dark:border-rose-500/50 dark:bg-rose-950/60 dark:text-rose-200",
                          staticLayout,
                        ),
                      )}
                    >
                      <Sparkles className="h-2.5 w-2.5" aria-hidden="true" />
                      总攻击就绪
                    </Badge>
                  )}
                  {turnKind && (
                    <Badge
                      variant={
                        turnKind === "OD"
                          ? "warning"
                          : turnKind === "EXTRA"
                            ? "secondary"
                            : "outline"
                      }
                      className="shrink-0 whitespace-nowrap px-1.5 py-0 text-[10px]"
                    >
                      {turnKind}
                    </Badge>
                  )}
                  {activeOdLevel > 0 && (
                    <Badge
                      variant="warning"
                      className="shrink-0 whitespace-nowrap px-1.5 py-0 text-[10px] tabular-nums"
                    >
                      OD Lv.{activeOdLevel}
                    </Badge>
                  )}
                  {hasSynchroInfo && (
                    <>
                      {synchroGauge > 0 && (
                        <Badge
                          variant="outline"
                          className={cn(
                            "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4 tabular-nums",
                            themedTone(
                              "border-indigo-200 bg-indigo-50 text-indigo-700",
                              "dark:border-indigo-500/40 dark:bg-indigo-950/50 dark:text-indigo-200",
                              staticLayout,
                            ),
                          )}
                        >
                          同步 {formatPercent(synchroGauge, 1)}
                        </Badge>
                      )}
                      {synchroBurstActive && (
                        <Badge
                          variant="default"
                          className="shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4"
                        >
                          同步爆裂
                        </Badge>
                      )}
                      {synchroFullOdGranted && (
                        <Badge
                          variant="success"
                          className="shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4"
                        >
                          满OD已发
                        </Badge>
                      )}
                      {synchroBacklineActionUnlocked && (
                        <Badge
                          variant="secondary"
                          className="shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4"
                        >
                          后排同动
                        </Badge>
                      )}
                    </>
                  )}
                  {transcendenceGauge > 0 && (
                    <Badge
                      variant="outline"
                      className={cn(
                        "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4 tabular-nums",
                        themedTone(
                          "border-amber-200 bg-amber-50 text-amber-700",
                          "dark:border-amber-500/40 dark:bg-amber-950/50 dark:text-amber-200",
                          staticLayout,
                        ),
                      )}
                    >
                      超越 {formatPercent(transcendenceGauge, 1)}
                    </Badge>
                  )}
                  {transcendenceBurstActive && (
                    <Badge
                      variant="default"
                      className="shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4"
                    >
                      属性爆裂
                    </Badge>
                  )}
                  {hasHighBoost && (
                    <Badge
                      variant="outline"
                      className={cn(
                        "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4",
                        themedTone(
                          "border-teal-200 bg-teal-50 text-teal-700",
                          "dark:border-teal-500/40 dark:bg-teal-950/50 dark:text-teal-200",
                          staticLayout,
                        ),
                      )}
                    >
                      高阶增强
                    </Badge>
                  )}
                </div>
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                {actionLogs.length === 0 ? (
                  <span className={classes.subtle}>—</span>
                ) : (
                  <div className="space-y-1.5">
                    {actionLogs.map((log, logIndex) => {
                      const memberIndex = log.memberIndex;
                      const member =
                        memberIndex !== undefined
                          ? party?.find((item) => item.index === memberIndex) ??
                            party?.[memberIndex]
                          : undefined;
                      const calcMember =
                        memberIndex !== undefined
                          ? calcStats?.members?.find(
                              (item) => item.index === memberIndex,
                            ) ?? calcStats?.members?.[memberIndex]
                          : undefined;
                      const styleId = member?.styleId ?? calcMember?.styleId;
                      const styleName = lookup.resolveStyleName(
                        styleId,
                        member?.characterLabel || calcMember?.characterLabel,
                      );
                      const skillName = lookup.resolveSkillName(
                        log.skillId,
                        memberIndex,
                        calcStats,
                      );
                      return (
                        <div
                          key={`${log.memberIndex ?? "m"}-${
                            log.skillId ?? "s"
                          }-${logIndex}`}
                          className={cn(
                            "rounded border px-1.5 py-1 leading-4",
                            staticLayout
                              ? "border-slate-200 bg-white"
                              : "border-border bg-background dark:border-[var(--border-glass)]",
                          )}
                        >
                          <div className={cn("font-medium", classes.label)}>
                            {resolveSlotLabel(memberIndex, state)} · {styleName}
                          </div>
                          <div className={classes.subtle}>
                            {skillName} → 目标 {formatTargetLabel(log.targetIndex)}
                          </div>
                          <div className="mt-0.5 flex flex-wrap gap-x-2 gap-y-0.5 tabular-nums">
                            <span>伤 {formatDamage(log.damage)}</span>
                            <span>
                              DP {formatSigned(log.dpDelta, 1)} / HP{" "}
                              {formatSigned(log.hpDelta, 1)}
                            </span>
                            <span>
                              SP {log.spBefore ?? "—"}→{log.spAfter ?? "—"}
                            </span>
                            <span>OD {formatSigned(log.odDelta, 2)}</span>
                            <span>
                              破坏率{" "}
                              {formatProbabilityPercent(log.breakRateAfter, 2)}
                            </span>
                          </div>
                          {log.note && (
                            <div
                              className={cn(
                                "mt-0.5 break-words text-[10px] leading-4",
                                classes.subtle,
                              )}
                            >
                              说明：{log.note}
                            </div>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )}
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                <div className="space-y-1">
                  {Array.from({ length: 6 }).map((_, slotIndex) => {
                    const current = toFiniteNumber(spValues[slotIndex]);
                    const previous = toFiniteNumber(
                      previousState?.sp?.[slotIndex],
                    );
                    const delta =
                      current !== undefined && previous !== undefined
                        ? current - previous
                        : undefined;
                    const orderPosition = Array.isArray(order)
                      ? order.indexOf(slotIndex)
                      : -1;
                    const rowLabel =
                      orderPosition >= 0 && orderPosition < 3
                        ? "前"
                        : orderPosition >= 3 && orderPosition < 6
                          ? "后"
                          : slotIndex < 3
                            ? "前"
                            : "后";
                    const isDivineMight = Boolean(
                      state?.divineMightMode?.[slotIndex],
                    );
                    const isReinforced = Boolean(
                      state?.reinforcedMode?.[slotIndex],
                    );
                    const isOgreMode = state?.ogreMode?.[slotIndex] === true;
                    const isOgreRecoil =
                      state?.ogreRecoil?.[slotIndex] === true;
                    const reinforcedElemLabel = formatElementLabel(
                      state?.reinforcedElement?.[slotIndex],
                    );
                    const marks = extractMemberMarks(state, slotIndex);
                    const hasExtraBadges =
                      isDivineMight ||
                      isReinforced ||
                      isOgreMode ||
                      isOgreRecoil ||
                      marks.length > 0;
                    return (
                      <div key={slotIndex} className="space-y-0.5">
                        <div className="flex items-center justify-between gap-1">
                          <span className={classes.subtle}>
                            <span
                              className={cn(
                                "mr-1 inline-block rounded px-1 text-[10px]",
                                staticLayout
                                  ? "bg-slate-100 text-slate-600"
                                  : "bg-muted text-muted-foreground",
                              )}
                            >
                              {rowLabel}
                            </span>
                            {slotIndex + 1}
                          </span>
                          <span
                            className={cn(
                              "text-right font-mono tabular-nums",
                              classes.label,
                            )}
                          >
                            {formatDecimal(current, 0)}
                            <span
                              className={cn(
                                "ml-1 text-[10px] tabular-nums",
                                delta !== undefined && delta > 0
                                  ? staticLayout
                                    ? "text-emerald-600"
                                    : "text-emerald-600 dark:text-emerald-400"
                                  : delta !== undefined && delta < 0
                                    ? staticLayout
                                      ? "text-rose-600"
                                      : "text-rose-600 dark:text-rose-400"
                                    : classes.subtle,
                              )}
                            >
                              {formatSigned(delta, 0)}
                            </span>
                          </span>
                        </div>
                        {hasExtraBadges && (
                          <div className="flex flex-wrap gap-1 pl-5">
                            {isOgreMode && (
                              <span
                                className={cn(
                                  "inline-flex shrink-0 items-center gap-0.5 whitespace-nowrap rounded border px-1 text-[10px] leading-4",
                                  themedTone(
                                    "border-red-300 bg-red-50 text-red-700",
                                    "dark:border-red-500/50 dark:bg-red-950/60 dark:text-red-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                <Flame
                                  className="h-2.5 w-2.5"
                                  aria-hidden="true"
                                />
                                鬼神
                              </span>
                            )}
                            {isOgreRecoil && (
                              <span
                                title="鬼神反动 / 本回合不可行动"
                                className={cn(
                                  "inline-flex shrink-0 items-center gap-0.5 whitespace-nowrap rounded border px-1 text-[10px] leading-4",
                                  themedTone(
                                    "border-amber-300 bg-amber-50 text-amber-800",
                                    "dark:border-violet-400/50 dark:bg-violet-950/50 dark:text-violet-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                <AlertTriangle
                                  className="h-2.5 w-2.5"
                                  aria-hidden="true"
                                />
                                鬼神反动
                              </span>
                            )}
                            {isDivineMight && (
                              <span
                                className={cn(
                                  "inline-flex shrink-0 items-center whitespace-nowrap rounded border px-1 text-[10px] leading-4",
                                  themedTone(
                                    "border-amber-300 bg-amber-50 text-amber-800",
                                    "dark:border-amber-500/40 dark:bg-amber-950/50 dark:text-amber-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                神威
                              </span>
                            )}
                            {isReinforced && (
                              <span
                                className={cn(
                                  "inline-flex shrink-0 items-center whitespace-nowrap rounded border px-1 text-[10px] leading-4",
                                  themedTone(
                                    "border-indigo-200 bg-indigo-50 text-indigo-700",
                                    "dark:border-indigo-500/40 dark:bg-indigo-950/50 dark:text-indigo-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                {reinforcedElemLabel
                                  ? `沉浸·${reinforcedElemLabel}`
                                  : "沉浸"}
                              </span>
                            )}
                            {marks.map((mark) => (
                              <span
                                key={mark.key}
                                className={cn(
                                  "inline-flex shrink-0 items-center whitespace-nowrap rounded border px-1 text-[10px] leading-4 tabular-nums",
                                  MARK_BADGE_CLASSES[mark.key],
                                  !staticLayout &&
                                    MARK_BADGE_DARK_CLASSES[mark.key],
                                )}
                              >
                                {mark.label}Lv.{mark.level}
                              </span>
                            ))}
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                <div className={cn("font-medium tabular-nums", classes.label)}>
                  OD {formatPercent(state?.odGauge, 1)}
                </div>
                <div className={cn("tabular-nums", classes.subtle)}>
                  等级 Lv.{state?.activeOdLevel ?? 0} · 剩余{" "}
                  {state?.odTurnsRemaining ?? 0} 回合
                </div>
                {pendingOdQueue.length > 0 && (
                  <div className={cn("mt-1 tabular-nums", classes.subtle)}>
                    待生效队列：{pendingOdQueue.join(" / ")}
                  </div>
                )}
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                <div className="space-y-1.5">
                  {enemyInfo.slots.map((enemy) => {
                    const showInscription =
                      enemy.inscriptionDamage > 0 || enemy.inscriptionHits > 0;
                    const slotTitle = enemyInfo.isMultiEnemy
                      ? enemy.label
                        ? `敌${enemy.slotIndex + 1} · ${enemy.label}`
                        : `敌${enemy.slotIndex + 1}`
                      : enemy.label;
                    const hasNewState =
                      enemy.breakDownTurns > 0 ||
                      enemy.chargeSteps > 0 ||
                      enemy.countdownTurns > 0;
                    return (
                      <div
                        key={enemy.slotIndex}
                        className={cn(
                          enemyInfo.isMultiEnemy &&
                            "rounded border px-1.5 py-1 leading-4",
                          enemyInfo.isMultiEnemy &&
                            (staticLayout
                              ? "border-slate-200 bg-slate-50/70"
                              : "border-border bg-muted/30 dark:border-[var(--border-glass)]"),
                          !enemy.alive && "opacity-60",
                        )}
                      >
                        <div
                          className={cn(
                            "flex flex-wrap items-center gap-1",
                            classes.label,
                          )}
                        >
                          {slotTitle && (
                            <span className="break-words font-medium">
                              {slotTitle}
                            </span>
                          )}
                          <span className="tabular-nums">
                            血条 #{enemy.barIndex ?? "—"}
                          </span>
                          {!enemy.alive && (
                            <Badge
                              variant="outline"
                              className={cn(
                                "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4",
                                staticLayout &&
                                  themedTone(
                                    "border-slate-300 bg-white text-slate-600",
                                    "",
                                    true,
                                  ),
                              )}
                            >
                              已倒下
                            </Badge>
                          )}
                          {enemy.broken && (
                            <Badge
                              variant="destructive"
                              className="shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4"
                            >
                              已破盾
                            </Badge>
                          )}
                        </div>
                        <div className={cn("tabular-nums", classes.subtle)}>
                          DP {formatDecimal(enemy.dp, 1)} · HP{" "}
                          {formatDecimal(enemy.hp, 1)}
                        </div>
                        <div className={cn("tabular-nums", classes.subtle)}>
                          破坏率{" "}
                          {formatProbabilityPercent(enemy.breakRate, 2)}
                        </div>
                        {hasNewState && (
                          <div className="mt-1 flex flex-wrap gap-1">
                            {enemy.breakDownTurns > 0 && (
                              <Badge
                                variant="outline"
                                className={cn(
                                  "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4 tabular-nums",
                                  themedTone(
                                    "border-amber-300 bg-amber-50 text-amber-800",
                                    "dark:border-amber-500/40 dark:bg-amber-950/50 dark:text-amber-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                <ShieldOff
                                  className="h-2.5 w-2.5"
                                  aria-hidden="true"
                                />
                                倒地 余 {enemy.breakDownTurns} 回合
                              </Badge>
                            )}
                            {enemy.chargeSteps > 0 && (
                              <Badge
                                variant="outline"
                                className={cn(
                                  "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4 tabular-nums",
                                  themedTone(
                                    "border-sky-300 bg-sky-50 text-sky-800",
                                    "dark:border-sky-500/40 dark:bg-sky-950/50 dark:text-sky-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                <Zap
                                  className="h-2.5 w-2.5"
                                  aria-hidden="true"
                                />
                                蓄力 {enemy.chargeSteps} 阶
                              </Badge>
                            )}
                            {enemy.countdownTurns > 0 && (
                              <Badge
                                variant="outline"
                                className={cn(
                                  "shrink-0 whitespace-nowrap px-1 py-0 text-[10px] leading-4 tabular-nums",
                                  themedTone(
                                    "border-rose-300 bg-rose-50 text-rose-800",
                                    "dark:border-rose-500/40 dark:bg-rose-950/50 dark:text-rose-200",
                                    staticLayout,
                                  ),
                                )}
                              >
                                <Timer
                                  className="h-2.5 w-2.5"
                                  aria-hidden="true"
                                />
                                倒计时 {enemy.countdownTurns} 回合
                              </Badge>
                            )}
                          </div>
                        )}
                        {enemy.elementShieldRemaining > 0 && (
                          <div
                            className={cn(
                              "mt-0.5 tabular-nums",
                              staticLayout
                                ? "text-sky-700"
                                : "text-sky-600 dark:text-sky-300",
                            )}
                          >
                            元素护盾剩余 {enemy.elementShieldRemaining}
                          </div>
                        )}
                        {showInscription && (
                          <div
                            className={cn(
                              "mt-0.5 tabular-nums",
                              staticLayout
                                ? "text-violet-700"
                                : "text-violet-700 dark:text-violet-300",
                            )}
                          >
                            刻印 {formatDamage(enemy.inscriptionDamage)}（
                            {enemy.inscriptionHits} Hit）
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                <StatusStack
                  statuses={statuses}
                  staticLayout={staticLayout}
                  classes={classes}
                />
              </td>

              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                {eventLogs.length === 0 && actionLogs.length === 0 ? (
                  <span className={classes.subtle}>—</span>
                ) : (
                  <div className="space-y-1">
                    {eventLogs.map((event, eventIndex) => (
                      <div
                        key={`event-${eventIndex}`}
                        className="leading-4"
                      >
                        <span
                          className={cn(
                            "font-medium",
                            staticLayout
                              ? "text-sky-700"
                              : "text-sky-600 dark:text-sky-300",
                          )}
                        >
                          [{event.phase || event.turnKind || "事件"}]
                        </span>{" "}
                        <span className={classes.label}>
                          {event.message || "—"}
                        </span>
                      </div>
                    ))}
                    {actionLogs
                      .filter((log) => Boolean(log.note))
                      .map((log, noteIndex) => (
                        <div
                          key={`note-${noteIndex}`}
                          className={cn("leading-4", classes.subtle)}
                        >
                          [乘区/说明] {log.note}
                        </div>
                      ))}
                  </div>
                )}
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );

  return (
    <section className="space-y-2">
      <h3
        className={cn(
          "text-sm font-semibold",
          staticLayout ? "text-slate-800" : "text-foreground",
        )}
      >
        {title}
      </h3>
      {staticLayout ? (
        <div
          className={cn(
            "overflow-hidden rounded-md border bg-white",
            classes.border,
          )}
        >
          {table}
        </div>
      ) : (
        <div className="max-h-[72vh] overflow-auto rounded-md border border-border">
          {table}
        </div>
      )}
    </section>
  );
}
