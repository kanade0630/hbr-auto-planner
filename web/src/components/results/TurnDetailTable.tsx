import { ChevronDown, ChevronRight } from "lucide-react";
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
  head: "bg-muted/70",
  headText: "text-muted-foreground",
  cell: "",
  label: "text-foreground",
  subtle: "text-muted-foreground",
};

const STATIC_CLASSES: ColumnClasses = {
  border: "border-slate-200",
  head: "bg-slate-100",
  headText: "text-slate-600",
  cell: "bg-white",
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

  const hasNonEmptyLabel = labelArr.some((label) =>
    Boolean(label && label.trim()),
  );
  const hasSecondaryAlive = aliveArr.length > 1 && aliveArr.slice(1).some(Boolean);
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
      view.inscriptionHits > 0;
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
              : "border-border bg-muted/40",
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
            <span className="ml-1 font-medium text-sky-600">被动</span>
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
        "w-full border-collapse text-left text-[11px]",
        staticLayout ? "table-fixed" : "min-w-[1220px]",
      )}
    >
      <colgroup>
        <col className={staticLayout ? "w-[9%]" : "w-[104px]"} />
        <col className={staticLayout ? "w-[19%]" : "w-[230px]"} />
        <col className={staticLayout ? "w-[20%]" : "w-[250px]"} />
        <col className={staticLayout ? "w-[10%]" : "w-[116px]"} />
        <col className={staticLayout ? "w-[16%]" : "w-[208px]"} />
        <col className={staticLayout ? "w-[14%]" : "w-[172px]"} />
        <col className={staticLayout ? "w-[12%]" : "w-[145px]"} />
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
          const enemyInfo = buildEnemySlots(state);

          return (
            <tr
              key={`${turnNumber}-${state?.subTurn ?? 0}-${index}`}
              className={cn(
                "align-top",
                staticLayout
                  ? index % 2 === 1
                    ? "bg-slate-50/70"
                    : "bg-white"
                  : index % 2 === 1
                    ? "bg-muted/20"
                    : "",
              )}
            >
              <td
                className={cn(
                  "border px-2 py-2 align-top",
                  classes.border,
                  classes.cell,
                )}
              >
                <div className={cn("font-semibold", classes.label)}>
                  T{turnNumber}
                  <span className={cn("ml-1 font-normal", classes.subtle)}>
                    / {state?.subTurn ?? "—"}
                  </span>
                </div>
                <div className="mt-1 flex flex-wrap items-center gap-1">
                  {turnKind && (
                    <Badge
                      variant={
                        turnKind === "OD"
                          ? "warning"
                          : turnKind === "EXTRA"
                            ? "secondary"
                            : "outline"
                      }
                      className="px-1.5 py-0 text-[10px]"
                    >
                      {turnKind}
                    </Badge>
                  )}
                  {activeOdLevel > 0 && (
                    <Badge
                      variant="warning"
                      className="px-1.5 py-0 text-[10px]"
                    >
                      OD Lv.{activeOdLevel}
                    </Badge>
                  )}
                  {hasSynchroInfo && (
                    <>
                      {synchroGauge > 0 && (
                        <Badge
                          variant="outline"
                          className="border-indigo-200 bg-indigo-50 px-1 py-0 text-[10px] leading-4 text-indigo-700"
                        >
                          同步 {formatPercent(synchroGauge, 1)}
                        </Badge>
                      )}
                      {synchroBurstActive && (
                        <Badge
                          variant="default"
                          className="px-1 py-0 text-[10px] leading-4"
                        >
                          同步爆裂
                        </Badge>
                      )}
                      {synchroFullOdGranted && (
                        <Badge
                          variant="success"
                          className="px-1 py-0 text-[10px] leading-4"
                        >
                          满OD已发
                        </Badge>
                      )}
                      {synchroBacklineActionUnlocked && (
                        <Badge
                          variant="secondary"
                          className="px-1 py-0 text-[10px] leading-4"
                        >
                          后排同动
                        </Badge>
                      )}
                    </>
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
                              : "border-border bg-background",
                          )}
                        >
                          <div className={cn("font-medium", classes.label)}>
                            {resolveSlotLabel(memberIndex, state)} · {styleName}
                          </div>
                          <div className={classes.subtle}>
                            {skillName} → 目标 {formatTargetLabel(log.targetIndex)}
                          </div>
                          <div className="mt-0.5 flex flex-wrap gap-x-2 gap-y-0.5">
                            <span>
                              伤 {formatDamage(log.damage)}
                            </span>
                            <span>
                              DP {formatSigned(log.dpDelta, 1)} / HP{" "}
                              {formatSigned(log.hpDelta, 1)}
                            </span>
                            <span>
                              SP {log.spBefore ?? "—"}→{log.spAfter ?? "—"}
                            </span>
                            <span>OD {formatSigned(log.odDelta, 2)}</span>
                            <span>
                              破坏率 {formatProbabilityPercent(log.breakRateAfter, 2)}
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
                    const reinforcedElemLabel = formatElementLabel(
                      state?.reinforcedElement?.[slotIndex],
                    );
                    const marks = extractMemberMarks(state, slotIndex);
                    const hasExtraBadges =
                      isDivineMight || isReinforced || marks.length > 0;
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
                          <span className={cn("font-mono", classes.label)}>
                            {formatDecimal(current, 0)}
                            <span
                              className={cn(
                                "ml-1 text-[10px]",
                                delta !== undefined && delta > 0
                                  ? "text-emerald-600"
                                  : delta !== undefined && delta < 0
                                    ? "text-rose-600"
                                    : classes.subtle,
                              )}
                            >
                              {formatSigned(delta, 0)}
                            </span>
                          </span>
                        </div>
                        {hasExtraBadges && (
                          <div className="flex flex-wrap gap-1 pl-5">
                            {isDivineMight && (
                              <span className="inline-flex items-center rounded border border-amber-300 bg-amber-50 px-1 text-[10px] leading-4 text-amber-800">
                                神威
                              </span>
                            )}
                            {isReinforced && (
                              <span className="inline-flex items-center rounded border border-indigo-200 bg-indigo-50 px-1 text-[10px] leading-4 text-indigo-700">
                                {reinforcedElemLabel
                                  ? `沉浸·${reinforcedElemLabel}`
                                  : "沉浸"}
                              </span>
                            )}
                            {marks.map((mark) => (
                              <span
                                key={mark.key}
                                className={cn(
                                  "inline-flex items-center rounded border px-1 text-[10px] leading-4",
                                  MARK_BADGE_CLASSES[mark.key],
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
                <div className={cn("font-medium", classes.label)}>
                  OD {formatPercent(state?.odGauge, 1)}
                </div>
                <div className={classes.subtle}>
                  等级 Lv.{state?.activeOdLevel ?? 0} · 剩余{" "}
                  {state?.odTurnsRemaining ?? 0} 回合
                </div>
                {pendingOdQueue.length > 0 && (
                  <div className={cn("mt-1", classes.subtle)}>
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
                    return (
                      <div
                        key={enemy.slotIndex}
                        className={cn(
                          enemyInfo.isMultiEnemy &&
                            "rounded border px-1.5 py-1 leading-4",
                          enemyInfo.isMultiEnemy &&
                            (staticLayout
                              ? "border-slate-200 bg-slate-50/70"
                              : "border-border bg-muted/30"),
                          !enemy.alive && "opacity-60",
                        )}
                      >
                        <div className={cn("flex flex-wrap items-center gap-1", classes.label)}>
                          {slotTitle && (
                            <span className="font-medium break-words">
                              {slotTitle}
                            </span>
                          )}
                          <span>血条 #{enemy.barIndex ?? "—"}</span>
                          {!enemy.alive && (
                            <Badge
                              variant="outline"
                              className="px-1 py-0 text-[10px] leading-4"
                            >
                              已倒下
                            </Badge>
                          )}
                          {enemy.broken && (
                            <Badge
                              variant="destructive"
                              className="px-1 py-0 text-[10px] leading-4"
                            >
                              已破盾
                            </Badge>
                          )}
                        </div>
                        <div className={classes.subtle}>
                          DP {formatDecimal(enemy.dp, 1)} · HP{" "}
                          {formatDecimal(enemy.hp, 1)}
                        </div>
                        <div className={classes.subtle}>
                          破坏率 {formatProbabilityPercent(enemy.breakRate, 2)}
                        </div>
                        {enemy.elementShieldRemaining > 0 && (
                          <div className="mt-0.5 text-sky-600">
                            元素护盾剩余 {enemy.elementShieldRemaining}
                          </div>
                        )}
                        {showInscription && (
                          <div className="mt-0.5 text-violet-700">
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
                        <span className="font-medium text-sky-700">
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
            "rounded-md border",
            classes.border,
            "bg-white",
          )}
        >
          {table}
        </div>
      ) : (
        <div className="overflow-x-auto rounded-md border border-border">
          {table}
        </div>
      )}
    </section>
  );
}
