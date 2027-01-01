import type {
  BattleStateSnapshot,
  CalcStatsResponse,
  CatalogIndexItem,
  CatalogIndexResponse,
  DamageRiskSummary,
  FloatDistribution,
  OptimizationObjective,
  ScoreResult,
  SimulateResponse,
  SolveCandidateDto,
  TurnSimulationRecord,
} from "@/api/client";

export type ActionLogEntry = {
  memberIndex?: number;
  skillId?: number;
  targetIndex?: number;
  damage?: number;
  dpDelta?: number;
  hpDelta?: number;
  breakRateAfter?: number;
  odDelta?: number;
  spBefore?: number;
  spAfter?: number;
  note?: string;
};

export type TurnEventLogEntry = {
  phase?: string;
  turn?: number;
  subTurn?: number;
  turnKind?: string;
  message?: string;
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

export function toFiniteNumber(value: unknown): number | undefined {
  return typeof value === "number" && Number.isFinite(value) ? value : undefined;
}

/**
 * 后端日志接口没有序列化类型判别字段，这里按字段特征区分行动日志与回合事件。
 */
export function isActionLog(entry: unknown): entry is ActionLogEntry {
  if (!isRecord(entry)) {
    return false;
  }
  const hasEventField =
    "phase" in entry || "message" in entry || "turnKind" in entry;
  const hasActionField =
    "memberIndex" in entry ||
    "skillId" in entry ||
    "damage" in entry ||
    "dpDelta" in entry ||
    "hpDelta" in entry ||
    "breakRateAfter" in entry ||
    "odDelta" in entry ||
    "spBefore" in entry ||
    "spAfter" in entry;
  if (hasEventField && !hasActionField) {
    return false;
  }
  return hasActionField || typeof entry.note === "string";
}

export function isTurnEventLog(entry: unknown): entry is TurnEventLogEntry {
  if (!isRecord(entry)) {
    return false;
  }
  if ("phase" in entry || "message" in entry || "turnKind" in entry) {
    return true;
  }
  return !isActionLog(entry) && ("turn" in entry || "subTurn" in entry);
}

export type NormalizedResultView = {
  source: "candidate" | "simulation";
  label: string;
  rank?: number;
  objective?: OptimizationObjective;
  objectiveValue?: number;
  totalDamage?: number;
  maxSingleDamage?: number;
  estimatedScore?: number;
  scoreEstimate?: ScoreResult;
  totalTurns?: number;
  turns: TurnSimulationRecord[];
  finalState?: BattleStateSnapshot;
  risk?: DamageRiskSummary;
  distribution?: FloatDistribution;
};

export function normalizeCandidateResult(
  candidate: SolveCandidateDto,
  objective?: OptimizationObjective | null,
): NormalizedResultView {
  const turns = candidate.turnResults ?? [];
  const finalState = turns.length > 0 ? turns[turns.length - 1]?.state : undefined;
  const rank = toFiniteNumber(candidate.rank);
  return {
    source: "candidate",
    label: rank !== undefined ? `求解候选 #${rank}` : "求解候选方案",
    ...(rank !== undefined ? { rank } : {}),
    ...(objective ? { objective } : {}),
    ...(candidate.objectiveValue !== undefined
      ? { objectiveValue: candidate.objectiveValue }
      : {}),
    ...(candidate.totalDamage !== undefined
      ? { totalDamage: candidate.totalDamage }
      : {}),
    ...(candidate.maxSingleDamage !== undefined
      ? { maxSingleDamage: candidate.maxSingleDamage }
      : {}),
    ...(candidate.estimatedScore !== undefined
      ? { estimatedScore: candidate.estimatedScore }
      : {}),
    totalTurns: candidate.totalTurns ?? turns.length,
    turns,
    ...(finalState ? { finalState } : {}),
    ...(candidate.burstRisk ? { risk: candidate.burstRisk } : {}),
    ...(candidate.burstDistribution
      ? { distribution: candidate.burstDistribution }
      : {}),
  };
}

export function normalizeSimulationResult(
  sim: SimulateResponse,
): NormalizedResultView {
  const turns = sim.turns ?? [];
  const lastState = turns.length > 0 ? turns[turns.length - 1]?.state : undefined;
  const finalState = sim.finalState ?? lastState;
  const totalDamage =
    finalState?.totalDamage !== undefined
      ? finalState.totalDamage
      : sim.scoreEstimate?.totalDmg;
  return {
    source: "simulation",
    label: "手动复演结果",
    ...(totalDamage !== undefined ? { totalDamage } : {}),
    ...(finalState?.maxSingleDamage !== undefined
      ? { maxSingleDamage: finalState.maxSingleDamage }
      : {}),
    ...(sim.scoreEstimate ? { scoreEstimate: sim.scoreEstimate } : {}),
    ...(sim.scoreEstimate?.totalScore !== undefined
      ? { estimatedScore: sim.scoreEstimate.totalScore }
      : {}),
    totalTurns: turns.length,
    turns,
    ...(finalState ? { finalState } : {}),
    ...(sim.floatRisk?.risk ? { risk: sim.floatRisk.risk } : {}),
    ...(sim.floatRisk?.distribution
      ? { distribution: sim.floatRisk.distribution }
      : {}),
  };
}

export type CatalogLookup = {
  resolveStyleName: (
    styleId: number | null | undefined,
    fallbackLabel?: string,
  ) => string;
  resolveSkillName: (
    skillId: number | null | undefined,
    memberIndex?: number,
    calcStats?: CalcStatsResponse | null,
  ) => string;
  resolveEnemyName: (
    enemyId: number | null | undefined,
    fallbackLabel?: string,
  ) => string;
};

function pickCatalogName(item: CatalogIndexItem | undefined): string | undefined {
  if (!item) {
    return undefined;
  }
  return item.nameZh || item.nameJa || item.label || undefined;
}

function findCatalogItem(
  items: CatalogIndexItem[] | undefined,
  id: number,
): CatalogIndexItem | undefined {
  if (!items) {
    return undefined;
  }
  const target = String(id);
  return items.find((item) => String(item.id) === target);
}

export function createCatalogLookup(
  catalog?: CatalogIndexResponse | null,
): CatalogLookup {
  return {
    resolveStyleName(styleId, fallbackLabel) {
      if (styleId === undefined || styleId === null || styleId === 0) {
        return fallbackLabel || "—";
      }
      const name = pickCatalogName(findCatalogItem(catalog?.styles, styleId));
      return name ?? (fallbackLabel || `#${styleId}`);
    },
    resolveSkillName(skillId, memberIndex, calcStats) {
      if (skillId === undefined || skillId === null) {
        return "—";
      }
      if (skillId === -1) {
        return "普通攻击";
      }
      const members = calcStats?.members ?? [];
      const member =
        memberIndex !== undefined
          ? members.find((item) => item.index === memberIndex) ??
            members[memberIndex]
          : undefined;
      const availableSkill = member?.availableSkills?.find(
        (item) => item.id === skillId,
      );
      const memberName = availableSkill
        ? availableSkill.nameZh ||
          availableSkill.nameJa ||
          availableSkill.label
        : undefined;
      if (memberName) {
        return memberName;
      }
      const catalogName = pickCatalogName(
        findCatalogItem(catalog?.skills, skillId),
      );
      return catalogName ?? `#${skillId}`;
    },
    resolveEnemyName(enemyId, fallbackLabel) {
      if (enemyId === undefined || enemyId === null || enemyId === 0) {
        return fallbackLabel || "—";
      }
      const name = pickCatalogName(findCatalogItem(catalog?.enemies, enemyId));
      return name ?? (fallbackLabel || `#${enemyId}`);
    },
  };
}

export type NumberFormatOptions = {
  minimumFractionDigits?: number;
  maximumFractionDigits?: number;
};

export function formatNumber(
  value: number | null | undefined,
  options: NumberFormatOptions = {},
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  const minimumFractionDigits = options.minimumFractionDigits ?? 0;
  const maximumFractionDigits = Math.max(
    minimumFractionDigits,
    options.maximumFractionDigits ?? minimumFractionDigits,
  );
  return value.toLocaleString("en-US", {
    minimumFractionDigits,
    maximumFractionDigits,
  });
}

export function formatDecimal(
  value: number | null | undefined,
  fractionDigits = 1,
): string {
  return formatNumber(value, {
    minimumFractionDigits: fractionDigits,
    maximumFractionDigits: fractionDigits,
  });
}

export function formatInteger(value: number | null | undefined): string {
  return formatNumber(value, { maximumFractionDigits: 0 });
}

export function formatDamage(value: number | null | undefined): string {
  return formatNumber(value, { maximumFractionDigits: 1 });
}

export function formatSigned(
  value: number | null | undefined,
  fractionDigits = 0,
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  const rounded = Number(value.toFixed(fractionDigits));
  if (rounded === 0) {
    return formatDecimal(0, fractionDigits);
  }
  const sign = rounded > 0 ? "+" : "-";
  return `${sign}${formatDecimal(Math.abs(rounded), fractionDigits)}`;
}

/**
 * 后端 odGauge 已是百分数口径（100.0 即 100%），这里只做小数位格式化；
 * breakRate / breakRateAfter 为小数倍率口径（1.0 即 100%），请使用 formatProbabilityPercent。
 */
export function formatPercent(
  value: number | null | undefined,
  fractionDigits = 1,
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  return `${formatDecimal(value, fractionDigits)}%`;
}

/**
 * 存活概率、目标达成率等 [0, 1] 比例字段转为百分数文本展示。
 */
export function formatProbabilityPercent(
  value: number | null | undefined,
  fractionDigits = 1,
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  return formatPercent(value * 100, fractionDigits);
}

/**
 * 浮动偏差 up ∈ [-0.1, 0.1] 转为带正负号的百分数文本展示。
 */
export function formatSignedPercentRatio(
  value: number | null | undefined,
  fractionDigits = 1,
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  return `${formatSigned(value * 100, fractionDigits)}%`;
}

/**
 * 行动目标编号转友好文案：-1/-2/-3 对应敌方槽位 1~3，0~5 对应我方槽位 1~6。
 */
export function formatTargetLabel(
  targetIndex: number | null | undefined,
): string {
  if (targetIndex === null || targetIndex === undefined || !Number.isFinite(targetIndex)) {
    return "—";
  }
  switch (targetIndex) {
    case -1:
      return "主敌";
    case -2:
      return "敌2";
    case -3:
      return "敌3";
    default:
      if (targetIndex >= 0 && targetIndex <= 5) {
        return `我方槽位${targetIndex + 1}`;
      }
      return `#${targetIndex}`;
  }
}

/**
 * 属性英文标识转中文简称，用于沉浸属性与印记展示。
 */
export function formatElementLabel(
  element: string | null | undefined,
): string {
  if (!element) {
    return "";
  }
  switch (element.trim().toLowerCase()) {
    case "fire":
      return "火";
    case "ice":
      return "冰";
    case "thunder":
      return "雷";
    case "light":
      return "光";
    case "dark":
      return "暗";
    default:
      return element.trim();
  }
}

export type ElementMarkEntry = {
  key: "fire" | "ice" | "thunder" | "light" | "dark";
  label: string;
  level: number;
};

/**
 * 提取指定队员的非零五属性印记等级。
 */
export function extractMemberMarks(
  state: BattleStateSnapshot | undefined,
  slotIndex: number,
): ElementMarkEntry[] {
  if (!state) {
    return [];
  }
  const defs: Array<{
    key: ElementMarkEntry["key"];
    label: string;
    values: number[] | undefined;
  }> = [
    { key: "fire", label: "火", values: state.fireMark },
    { key: "ice", label: "冰", values: state.iceMark },
    { key: "thunder", label: "雷", values: state.thunderMark },
    { key: "light", label: "光", values: state.lightMark },
    { key: "dark", label: "暗", values: state.darkMark },
  ];
  const marks: ElementMarkEntry[] = [];
  for (const def of defs) {
    const level = toFiniteNumber(def.values?.[slotIndex]);
    if (level !== undefined && level > 0) {
      marks.push({ key: def.key, label: def.label, level });
    }
  }
  return marks;
}

export function formatTurnKindLabel(
  turnKind: string | null | undefined,
): string {
  if (!turnKind) {
    return "—";
  }
  switch (turnKind) {
    case "NORMAL":
      return "常规";
    case "OD":
      return "OD";
    case "EXTRA":
      return "额外回合";
    default:
      return turnKind;
  }
}

export function formatObjectiveLabel(
  objective: OptimizationObjective | string | null | undefined,
): string {
  if (!objective) {
    return "—";
  }
  switch (objective) {
    case "MAX_SINGLE_BURST":
      return "单次核爆";
    case "MAX_TOTAL_DAMAGE":
      return "总伤害最大化";
    case "MAX_SCORE":
      return "最高总分";
    default:
      return String(objective);
  }
}

export function extractOdRhythm(turns: TurnSimulationRecord[]): string {
  const labels: string[] = [];
  const seen = new Set<string>();
  turns.forEach((record, index) => {
    const state = record.state;
    if (!state) {
      return;
    }
    const activeOdLevel = toFiniteNumber(state.activeOdLevel) ?? 0;
    if (activeOdLevel <= 0 && state.turnKind !== "OD") {
      return;
    }
    const turnNumber =
      toFiniteNumber(state.turn) ??
      (toFiniteNumber(record.turnIndex) ?? index) + 1;
    const label =
      activeOdLevel > 0
        ? `T${turnNumber}(OD${activeOdLevel})`
        : `T${turnNumber}(OD)`;
    if (seen.has(label)) {
      return;
    }
    seen.add(label);
    labels.push(label);
  });
  return labels.length > 0 ? labels.join(" · ") : "—";
}

/**
 * 整场回合中出现过的关键战斗状态摘要。
 * 所有字段均对旧快照缺省值保持兼容，缺失时返回空数组 / 0 / undefined。
 */
export type HighlightStateSummary = {
  suspendedTurns: number[];
  allOutAttackTurns: number[];
  ogreModeTurnCount: number;
  ogreRecoilTurnCount: number;
  maxBreakDownTurns: number;
  maxChargeSteps: number;
  minCountdownTurns: number | undefined;
  hasAny: boolean;
};

/**
 * 汇总整场回合中出现的挂起主回合、总攻击就绪、鬼神状态、鬼神反动、
 * 敌方破盾倒地、蓄力步进与倒计时等关键新状态，供结果工作台与导出海报复用。
 */
export function extractHighlightStateSummary(
  turns: TurnSimulationRecord[],
): HighlightStateSummary {
  const suspendedTurnSet = new Set<number>();
  const allOutAttackTurnSet = new Set<number>();
  const ogreModeTurnSet = new Set<number>();
  const ogreRecoilTurnSet = new Set<number>();
  let maxBreakDownTurns = 0;
  let maxChargeSteps = 0;
  let minCountdownTurns: number | undefined;

  turns.forEach((record, index) => {
    const state = record.state;
    if (!state) {
      return;
    }
    const turnNumber =
      toFiniteNumber(state.turn) ??
      (toFiniteNumber(record.turnIndex) ?? index) + 1;

    if (state.suspendedNormalTurn === true) {
      suspendedTurnSet.add(turnNumber);
    }
    if (state.allOutAttackAvailable === true) {
      allOutAttackTurnSet.add(turnNumber);
    }
    if (Array.isArray(state.ogreMode) && state.ogreMode.some(Boolean)) {
      ogreModeTurnSet.add(turnNumber);
    }
    if (Array.isArray(state.ogreRecoil) && state.ogreRecoil.some(Boolean)) {
      ogreRecoilTurnSet.add(turnNumber);
    }

    for (const rawValue of state.enemyBreakDownTurns ?? []) {
      const value = toFiniteNumber(rawValue);
      if (value !== undefined && value > 0 && value > maxBreakDownTurns) {
        maxBreakDownTurns = value;
      }
    }
    for (const rawValue of state.enemyChargeSteps ?? []) {
      const value = toFiniteNumber(rawValue);
      if (value !== undefined && value > 0 && value > maxChargeSteps) {
        maxChargeSteps = value;
      }
    }
    for (const rawValue of state.enemyCountdownTurns ?? []) {
      const value = toFiniteNumber(rawValue);
      if (
        value !== undefined &&
        value > 0 &&
        (minCountdownTurns === undefined || value < minCountdownTurns)
      ) {
        minCountdownTurns = value;
      }
    }
  });

  const suspendedTurns = Array.from(suspendedTurnSet).sort((a, b) => a - b);
  const allOutAttackTurns = Array.from(allOutAttackTurnSet).sort(
    (a, b) => a - b,
  );
  const ogreModeTurnCount = ogreModeTurnSet.size;
  const ogreRecoilTurnCount = ogreRecoilTurnSet.size;
  const hasAny =
    suspendedTurns.length > 0 ||
    allOutAttackTurns.length > 0 ||
    ogreModeTurnCount > 0 ||
    ogreRecoilTurnCount > 0 ||
    maxBreakDownTurns > 0 ||
    maxChargeSteps > 0 ||
    minCountdownTurns !== undefined;

  return {
    suspendedTurns,
    allOutAttackTurns,
    ogreModeTurnCount,
    ogreRecoilTurnCount,
    maxBreakDownTurns,
    maxChargeSteps,
    minCountdownTurns,
    hasAny,
  };
}

/**
 * 将回合号列表格式化为紧凑标签，例如 [2, 5] -> "T2、T5"。
 */
export function formatTurnTagList(turns: number[]): string {
  const validTurns = turns.filter(
    (turn): turn is number =>
      Number.isFinite(turn) && Number.isInteger(turn) && turn > 0,
  );
  if (validTurns.length === 0) {
    return "—";
  }
  return validTurns.map((turn) => `T${turn}`).join("、");
}

function pad2(value: number): string {
  return value.toString().padStart(2, "0");
}

export function formatFileTimestamp(date: Date = new Date()): string {
  return `${date.getFullYear()}${pad2(date.getMonth() + 1)}${pad2(
    date.getDate(),
  )}-${pad2(date.getHours())}${pad2(date.getMinutes())}${pad2(
    date.getSeconds(),
  )}`;
}

export function formatDateTime(
  value: Date | string | number | null | undefined,
): string {
  if (value === null || value === undefined) {
    return "—";
  }
  const date = value instanceof Date ? value : new Date(value);
  if (Number.isNaN(date.getTime())) {
    return "—";
  }
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(
    date.getDate(),
  )} ${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(
    date.getSeconds(),
  )}`;
}

export function buildTimestampedFileName(
  prefix: string,
  mode: string | null | undefined,
  turns: number | null | undefined,
  extension: string,
  date: Date = new Date(),
): string {
  const modeSlug = (mode ?? "normal").toLowerCase();
  const turnsSlug =
    turns !== null && turns !== undefined && Number.isFinite(turns)
      ? String(turns)
      : "0";
  return `${prefix}-${modeSlug}-T${turnsSlug}-${formatFileTimestamp(
    date,
  )}.${extension}`;
}
