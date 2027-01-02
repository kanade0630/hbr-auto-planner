import { create } from "zustand";

import type {
  ActionChoice,
  BattleMode,
  BattleSetupRequest,
  CalcStatsResponse,
  ElementTranscendenceSetupRequest,
  EnemySetupRequest,
  FloatProbOptions,
  OptimizationObjective,
  PartyMemberRequest,
  PinnedAction,
  PinnedTurn,
  ScoreEstimateOptions,
  SimulateRequest,
  SimulateResponse,
  SolveCandidateDto,
  SolveJobRequest,
  SolveJobStatus,
  SolveJobStatusDto,
  SolveProgressDto,
  SolveResultDto,
  SwapOp,
  SynchroSetupRequest,
  TurnDecisionDto,
} from "@/api/client";

export type PlannerStageMode = "score-attack" | "custom-dummy";
export type IncomingDamageMode = NonNullable<
  BattleSetupRequest["incomingDamageMode"]
>;
export type ProbabilisticMode = NonNullable<
  BattleSetupRequest["probabilisticMode"]
>;

export type PlannerSolveOptions = {
  targetTurns: number;
  exactTurnCount: boolean;
  objective: OptimizationObjective;
  mainDpsMemberIndex: number | null;
  survivalCheckEnabled: boolean;
  beamWidth: number;
  timeBudgetMillis: number;
  topK: number;
  scoreDifficulty: number;
  scoreModifier: number;
  incomingDamageMode: IncomingDamageMode;
  noBreakCheckEnabled: boolean;
  probabilisticMode: ProbabilisticMode;
};

export const PARTY_SLOT_COUNT = 6;

export const PLANNER_STATE_VERSION = 2;
export const INCOMING_DAMAGE_MODES: readonly IncomingDamageMode[] = [
  "DISABLED",
  "AVERAGE",
  "MAX_ROLL",
];
export const PROBABILISTIC_MODES: readonly ProbabilisticMode[] = [
  "PESSIMISTIC",
  "OPTIMISTIC",
];

// 单个回合允许的最大行动条数（支持前排与后排同动）
const MAX_TURN_ACTIONS = 6;
// 目标索引合法范围：-3..-1 为敌方槽位，0..5 为我方槽位
const MIN_TARGET_INDEX = -3;
const MAX_TARGET_INDEX = 5;
// 技能 ID 允许的最小值（-1 表示普通攻击）
const MIN_SKILL_ID = -1;

const STAGE_MODES: readonly PlannerStageMode[] = [
  "score-attack",
  "custom-dummy",
];
const BATTLE_MODES: readonly BattleMode[] = ["NORMAL", "EX"];
const OBJECTIVES: readonly OptimizationObjective[] = [
  "MAX_SINGLE_BURST",
  "MAX_TOTAL_DAMAGE",
  "MAX_SCORE",
];

const DEFAULT_SOLVE_OPTIONS: PlannerSolveOptions = {
  targetTurns: 10,
  exactTurnCount: true,
  objective: "MAX_SCORE",
  mainDpsMemberIndex: 0,
  survivalCheckEnabled: true,
  beamWidth: 48,
  timeBudgetMillis: 3000,
  topK: 5,
  scoreDifficulty: 40,
  scoreModifier: 1,
  incomingDamageMode: "AVERAGE",
  noBreakCheckEnabled: false,
  probabilisticMode: "PESSIMISTIC",
};

const DEFAULT_ENEMY: EnemySetupRequest = {
  enemyLabel: "",
  dummyDp: 0,
  dummyHp: 0,
};

const DEFAULT_FLOAT_PROB_OPTIONS: FloatProbOptions = {
  hitCount: 1,
  superChain: 0,
  bigChain: 0,
  midChain: 0,
  smallChain: 0,
};

const DEFAULT_SCORE_OPTIONS: ScoreEstimateOptions = {
  difficulty: 40,
  targets: 1,
  bonusDmg: 0,
  damageCoeff: 1,
  modifier: 1,
  hasShield: false,
};

const DEFAULT_MANUAL_TURN: TurnDecisionDto = {
  preOdLevel: 0,
  swaps: [],
  actions: [],
  postOdLevel: 0,
};

const REQUIRED_MANUAL_STATS: readonly {
  key: "str" | "dex" | "vit" | "spr" | "intel" | "luck" | "dp" | "hp";
  label: string;
}[] = [
  { key: "str", label: "力" },
  { key: "dex", label: "器" },
  { key: "vit", label: "体" },
  { key: "spr", label: "精" },
  { key: "intel", label: "知" },
  { key: "luck", label: "运" },
  { key: "dp", label: "DP" },
  { key: "hp", label: "HP" },
];

export function createEmptyPartyMember(index: number): PartyMemberRequest {
  return {
    index,
    styleId: 0,
    characterLabel: "",
    limitBreak: 0,
    skillLevel: 10,
    skillIds: [],
    ring: false,
    silverNecklace: false,
    hpEarring: false,
    hitCount: 0,
    odEarringPercent: 0,
    breakNecklace: false,
    initialSpBonus: 0,
    accessoryIds: [],
    latentAbilityIds: [],
    masterPassiveIds: [],
  };
}

/**
 * 校验队伍是否满足执行求解或复演的前置条件。
 */
export function validatePartyForExecution(
  party: PartyMemberRequest[],
): string | null {
  const configuredEntries = party
    .map((member, arrayIndex) => ({
      member,
      slotNumber: (member.index ?? arrayIndex) + 1,
    }))
    .filter(
      ({ member }) =>
        (member.styleId ?? 0) > 0 ||
        (member.characterLabel ?? "").trim() !== "",
    );

  if (configuredEntries.length === 0) {
    return "请先至少配置 1 名队员，再执行求解或复演。";
  }

  for (const { member, slotNumber } of configuredEntries) {
    const invalidLabels = REQUIRED_MANUAL_STATS.filter(({ key }) => {
      const value = member[key];
      return typeof value !== "number" || !Number.isFinite(value) || value < 0;
    }).map(({ label }) => label);

    if (invalidLabels.length > 0) {
      return `槽位 ${slotNumber} 的最终面板未填写完整或存在无效值：${invalidLabels.join("、")}（须为大于等于 0 的有限数字）。`;
    }

    if (member.hpEarring === true) {
      const hitCount = member.hitCount;
      if (
        typeof hitCount !== "number" ||
        !Number.isInteger(hitCount) ||
        hitCount < 1
      ) {
        return `槽位 ${slotNumber} 已开启 HP 耳环，命中次数必须为大于等于 1 的整数。`;
      }
    }

    if (member.odEarringPercent !== undefined) {
      const odPercent = member.odEarringPercent;
      if (
        typeof odPercent !== "number" ||
        !Number.isFinite(odPercent) ||
        odPercent < 0
      ) {
        return `槽位 ${slotNumber} 的 OD 耳环百分比必须为大于等于 0 的有限数字。`;
      }
    }
  }

  return null;
}

function createEmptyParty(): PartyMemberRequest[] {
  return Array.from({ length: PARTY_SLOT_COUNT }, (_, index) =>
    createEmptyPartyMember(index),
  );
}

function cloneValue<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

function clampSlotIndex(index: number): number | null {
  return Number.isInteger(index) && index >= 0 && index < PARTY_SLOT_COUNT
    ? index
    : null;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isFiniteNumber(value: unknown): value is number {
  return typeof value === "number" && Number.isFinite(value);
}

function isInteger(value: unknown): value is number {
  return isFiniteNumber(value) && Number.isInteger(value);
}

function isBoolean(value: unknown): value is boolean {
  return typeof value === "boolean";
}

function isString(value: unknown): value is string {
  return typeof value === "string";
}

function isNumberArray(value: unknown): value is number[] {
  return Array.isArray(value) && value.every(isFiniteNumber);
}

function isIntegerArray(value: unknown): value is number[] {
  return Array.isArray(value) && value.every(isInteger);
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every(isString);
}

class PlannerImportError extends Error {}

function readOptionalNumber(
  source: Record<string, unknown>,
  key: string,
): number | undefined {
  const value = source[key];
  if (value === undefined) {
    return undefined;
  }
  if (!isFiniteNumber(value)) {
    throw new PlannerImportError(`${key} 必须是有限数字`);
  }
  return value;
}

function readOptionalInteger(
  source: Record<string, unknown>,
  key: string,
): number | undefined {
  const value = source[key];
  if (value === undefined) {
    return undefined;
  }
  if (!isInteger(value)) {
    throw new PlannerImportError(`${key} 必须是整数`);
  }
  return value;
}

function readOptionalString(
  source: Record<string, unknown>,
  key: string,
): string | undefined {
  const value = source[key];
  if (value === undefined) {
    return undefined;
  }
  if (!isString(value)) {
    throw new PlannerImportError(`${key} 必须是字符串`);
  }
  return value;
}

function readOptionalBoolean(
  source: Record<string, unknown>,
  key: string,
): boolean | undefined {
  const value = source[key];
  if (value === undefined) {
    return undefined;
  }
  if (!isBoolean(value)) {
    throw new PlannerImportError(`${key} 必须是布尔值`);
  }
  return value;
}

function readOptionalIntegerArray(
  source: Record<string, unknown>,
  key: string,
): number[] | undefined {
  const value = source[key];
  if (value === undefined) {
    return undefined;
  }
  if (!isIntegerArray(value)) {
    throw new PlannerImportError(`${key} 必须是整数数组`);
  }
  return value;
}

function readOptionalTargetIndex(
  source: Record<string, unknown>,
): number | undefined {
  const targetIndex = readOptionalInteger(source, "targetIndex");
  if (
    targetIndex !== undefined &&
    (targetIndex < MIN_TARGET_INDEX || targetIndex > MAX_TARGET_INDEX)
  ) {
    throw new PlannerImportError(
      `targetIndex 必须在 ${MIN_TARGET_INDEX} 到 ${MAX_TARGET_INDEX} 之间`,
    );
  }
  return targetIndex;
}

function readOptionalSkillId(
  source: Record<string, unknown>,
): number | undefined {
  const skillId = readOptionalInteger(source, "skillId");
  if (skillId !== undefined && skillId < MIN_SKILL_ID) {
    throw new PlannerImportError("skillId 必须大于等于 -1（-1 表示普通攻击）");
  }
  return skillId;
}

function normalizeSynchro(value: unknown): SynchroSetupRequest | null {
  if (value === undefined || value === null) {
    return null;
  }
  if (!isRecord(value)) {
    throw new PlannerImportError("synchro 必须是对象或 null");
  }
  const team = readOptionalString(value, "team");
  const initialGauge = readOptionalNumber(value, "initialGauge");
  if (
    initialGauge !== undefined &&
    (initialGauge < 0 || initialGauge > 1000)
  ) {
    throw new PlannerImportError("synchro.initialGauge 必须在 0 到 1000 之间");
  }
  return {
    ...(team !== undefined ? { team } : {}),
    ...(initialGauge !== undefined ? { initialGauge } : {}),
  };
}

function normalizeElementTranscendence(
  value: unknown,
): ElementTranscendenceSetupRequest | null {
  if (value === undefined || value === null) {
    return null;
  }
  if (!isRecord(value)) {
    throw new PlannerImportError("elementTranscendence 必须是对象或 null");
  }
  const element = readOptionalString(value, "element");
  const initialGauge = readOptionalNumber(value, "initialGauge");
  if (
    initialGauge !== undefined &&
    (initialGauge < 0 || initialGauge > 100)
  ) {
    throw new PlannerImportError(
      "elementTranscendence.initialGauge 必须在 0 到 100 之间",
    );
  }
  return {
    ...(element !== undefined ? { element } : {}),
    ...(initialGauge !== undefined ? { initialGauge } : {}),
  };
}

function normalizePartyMember(
  value: unknown,
  slotIndex: number,
): PartyMemberRequest {
  if (!isRecord(value)) {
    throw new PlannerImportError(`party 第 ${slotIndex + 1} 个槽位必须是对象`);
  }
  const styleId = readOptionalInteger(value, "styleId");
  const characterLabel = readOptionalString(value, "characterLabel");
  const limitBreak = readOptionalInteger(value, "limitBreak");
  const skillLevel = readOptionalInteger(value, "skillLevel");
  const hitCount = readOptionalInteger(value, "hitCount");
  const ring = readOptionalBoolean(value, "ring");
  const silverNecklace = readOptionalBoolean(value, "silverNecklace");
  const hpEarring = readOptionalBoolean(value, "hpEarring");
  const odEarringPercent = readOptionalNumber(value, "odEarringPercent");
  const breakNecklace = readOptionalBoolean(value, "breakNecklace");
  const initialSpBonus = readOptionalInteger(value, "initialSpBonus");
  const supportSkillId =
    value.supportSkillId === null
      ? undefined
      : readOptionalInteger(value, "supportSkillId");
  const skillIds = readOptionalIntegerArray(value, "skillIds");
  const accessoryIds = readOptionalIntegerArray(value, "accessoryIds");
  const latentAbilityIds = readOptionalIntegerArray(value, "latentAbilityIds");
  const masterPassiveIds = readOptionalIntegerArray(value, "masterPassiveIds");
  const str = readOptionalNumber(value, "str");
  const dex = readOptionalNumber(value, "dex");
  const vit = readOptionalNumber(value, "vit");
  const spr = readOptionalNumber(value, "spr");
  const intel = readOptionalNumber(value, "intel");
  const luck = readOptionalNumber(value, "luck");
  const dp = readOptionalNumber(value, "dp");
  const hp = readOptionalNumber(value, "hp");
  // 新增字段在缺省时回落为默认值，确保兼容历史预设 JSON
  return {
    index: slotIndex,
    styleId,
    characterLabel,
    limitBreak,
    skillLevel,
    skillIds: skillIds ?? [],
    ring,
    silverNecklace,
    hpEarring,
    hitCount,
    odEarringPercent: odEarringPercent ?? 0,
    breakNecklace: breakNecklace ?? false,
    initialSpBonus: initialSpBonus ?? 0,
    accessoryIds: accessoryIds ?? [],
    ...(supportSkillId !== undefined ? { supportSkillId } : {}),
    latentAbilityIds: latentAbilityIds ?? [],
    masterPassiveIds: masterPassiveIds ?? [],
    ...(str !== undefined ? { str } : {}),
    ...(dex !== undefined ? { dex } : {}),
    ...(vit !== undefined ? { vit } : {}),
    ...(spr !== undefined ? { spr } : {}),
    ...(intel !== undefined ? { intel } : {}),
    ...(luck !== undefined ? { luck } : {}),
    ...(dp !== undefined ? { dp } : {}),
    ...(hp !== undefined ? { hp } : {}),
  };
}

function normalizeEnemy(value: unknown): EnemySetupRequest {
  if (!isRecord(value)) {
    throw new PlannerImportError("enemy 必须是对象");
  }
  const enemyLabel = readOptionalString(value, "enemyLabel");
  const enemyId = readOptionalInteger(value, "enemyId");
  const dummyDp = readOptionalNumber(value, "dummyDp");
  const dummyHp = readOptionalNumber(value, "dummyHp");
  const paramBorder = readOptionalInteger(value, "paramBorder");
  const atkRate = readOptionalNumber(value, "atkRate");
  const scoreAttackBattleLabel = readOptionalString(
    value,
    "scoreAttackBattleLabel",
  );
  const enemySlotIndex = readOptionalInteger(value, "enemySlotIndex");
  return {
    ...(enemyLabel !== undefined ? { enemyLabel } : {}),
    ...(enemyId !== undefined ? { enemyId } : {}),
    ...(dummyDp !== undefined ? { dummyDp } : {}),
    ...(dummyHp !== undefined ? { dummyHp } : {}),
    ...(paramBorder !== undefined ? { paramBorder } : {}),
    ...(atkRate !== undefined ? { atkRate } : {}),
    ...(scoreAttackBattleLabel !== undefined
      ? { scoreAttackBattleLabel }
      : {}),
    ...(enemySlotIndex !== undefined ? { enemySlotIndex } : {}),
  };
}

function normalizePinnedAction(value: unknown): PinnedAction {
  if (!isRecord(value)) {
    throw new PlannerImportError("钉选行动必须是对象");
  }
  const memberIndex = readOptionalInteger(value, "memberIndex");
  const skillId = readOptionalSkillId(value);
  const targetIndex = readOptionalTargetIndex(value);
  const selectedElement = readOptionalString(value, "selectedElement");
  const damageLimiterOn = readOptionalBoolean(value, "damageLimiterOn");
  return {
    ...(memberIndex !== undefined ? { memberIndex } : {}),
    ...(skillId !== undefined ? { skillId } : {}),
    ...(targetIndex !== undefined ? { targetIndex } : {}),
    ...(selectedElement !== undefined ? { selectedElement } : {}),
    ...(damageLimiterOn !== undefined ? { damageLimiterOn } : {}),
  };
}

function resolvePinnedSubTurn(turn: PinnedTurn): number {
  return turn.subTurn ?? 0;
}

function normalizePinnedTurn(value: unknown): PinnedTurn {
  if (!isRecord(value)) {
    throw new PlannerImportError("钉选回合必须是对象");
  }
  const turn = readOptionalInteger(value, "turn");
  const subTurn = readOptionalInteger(value, "subTurn");
  if (subTurn !== undefined && subTurn < 0) {
    throw new PlannerImportError("subTurn 必须是大于等于 0 的整数");
  }
  const preOdLevel = readOptionalInteger(value, "preOdLevel");
  const postOdLevel = readOptionalInteger(value, "postOdLevel");
  const frontMemberOrder = readOptionalIntegerArray(value, "frontMemberOrder");
  const roleAbilityActivations = readOptionalIntegerArray(
    value,
    "roleAbilityActivations",
  );
  let actions: PinnedAction[] | undefined;
  if (value.actions !== undefined) {
    if (!Array.isArray(value.actions)) {
      throw new PlannerImportError("pinnedTurn.actions 必须是数组");
    }
    if (value.actions.length > MAX_TURN_ACTIONS) {
      throw new PlannerImportError(
        `pinnedTurn.actions 最多允许 ${MAX_TURN_ACTIONS} 条`,
      );
    }
    const normalizedActions: PinnedAction[] = [];
    for (const action of value.actions) {
      const normalized = normalizePinnedAction(action);
      normalizedActions.push(normalized);
    }
    actions = normalizedActions;
  }
  return {
    ...(turn !== undefined ? { turn } : {}),
    ...(subTurn !== undefined ? { subTurn } : {}),
    ...(preOdLevel !== undefined ? { preOdLevel } : {}),
    ...(postOdLevel !== undefined ? { postOdLevel } : {}),
    ...(frontMemberOrder !== undefined ? { frontMemberOrder } : {}),
    ...(actions !== undefined ? { actions } : {}),
    ...(roleAbilityActivations !== undefined
      ? { roleAbilityActivations }
      : {}),
  };
}

function normalizeSwapOp(value: unknown): SwapOp {
  if (!isRecord(value)) {
    throw new PlannerImportError("换位操作必须是对象");
  }
  const posA = readOptionalInteger(value, "posA");
  const posB = readOptionalInteger(value, "posB");
  return {
    ...(posA !== undefined ? { posA } : {}),
    ...(posB !== undefined ? { posB } : {}),
  };
}

function normalizeActionChoice(value: unknown): ActionChoice {
  if (!isRecord(value)) {
    throw new PlannerImportError("行动选择必须是对象");
  }
  const memberIndex = readOptionalInteger(value, "memberIndex");
  const skillId = readOptionalSkillId(value);
  const targetIndex = readOptionalTargetIndex(value);
  const selectedElement = readOptionalString(value, "selectedElement");
  const damageLimiterOn = readOptionalBoolean(value, "damageLimiterOn");
  return {
    ...(memberIndex !== undefined ? { memberIndex } : {}),
    ...(skillId !== undefined ? { skillId } : {}),
    ...(targetIndex !== undefined ? { targetIndex } : {}),
    ...(selectedElement !== undefined ? { selectedElement } : {}),
    ...(damageLimiterOn !== undefined ? { damageLimiterOn } : {}),
  };
}

function normalizeTurnDecision(value: unknown): TurnDecisionDto {
  if (!isRecord(value)) {
    throw new PlannerImportError("回合决策必须是对象");
  }
  const preOdLevel = readOptionalInteger(value, "preOdLevel");
  const postOdLevel = readOptionalInteger(value, "postOdLevel");
  const roleAbilityActivations = readOptionalIntegerArray(
    value,
    "roleAbilityActivations",
  );
  let swaps: SwapOp[] | undefined;
  if (value.swaps !== undefined) {
    if (!Array.isArray(value.swaps)) {
      throw new PlannerImportError("turn.swaps 必须是数组");
    }
    const normalizedSwaps: SwapOp[] = [];
    for (const swap of value.swaps) {
      const normalized = normalizeSwapOp(swap);
      normalizedSwaps.push(normalized);
    }
    swaps = normalizedSwaps;
  }
  let actions: ActionChoice[] | undefined;
  if (value.actions !== undefined) {
    if (!Array.isArray(value.actions)) {
      throw new PlannerImportError("turn.actions 必须是数组");
    }
    if (value.actions.length > MAX_TURN_ACTIONS) {
      throw new PlannerImportError(
        `turn.actions 最多允许 ${MAX_TURN_ACTIONS} 条`,
      );
    }
    const normalizedActions: ActionChoice[] = [];
    for (const action of value.actions) {
      const normalized = normalizeActionChoice(action);
      normalizedActions.push(normalized);
    }
    actions = normalizedActions;
  }
  return {
    ...(preOdLevel !== undefined ? { preOdLevel } : {}),
    ...(swaps !== undefined ? { swaps } : {}),
    ...(actions !== undefined ? { actions } : {}),
    ...(postOdLevel !== undefined ? { postOdLevel } : {}),
    ...(roleAbilityActivations !== undefined
      ? { roleAbilityActivations }
      : {}),
  };
}

function normalizeSolveOptions(value: unknown): PlannerSolveOptions {
  if (!isRecord(value)) {
    throw new PlannerImportError("solveOptions 必须是对象");
  }
  const targetTurns = readOptionalInteger(value, "targetTurns");
  const exactTurnCount = readOptionalBoolean(value, "exactTurnCount");
  const mainDpsMemberIndexRaw = value.mainDpsMemberIndex;
  const mainDpsMemberIndex =
    mainDpsMemberIndexRaw === null || mainDpsMemberIndexRaw === undefined
      ? mainDpsMemberIndexRaw
      : isInteger(mainDpsMemberIndexRaw)
        ? mainDpsMemberIndexRaw
        : Number.NaN;
  const survivalCheckEnabled = readOptionalBoolean(
    value,
    "survivalCheckEnabled",
  );
  const beamWidth = readOptionalInteger(value, "beamWidth");
  const timeBudgetMillis = readOptionalInteger(value, "timeBudgetMillis");
  const topK = readOptionalInteger(value, "topK");
  const scoreDifficulty = readOptionalInteger(value, "scoreDifficulty");
  const scoreModifier = readOptionalNumber(value, "scoreModifier");
  const objective = value.objective;
  const incomingDamageMode = value.incomingDamageMode;
  const noBreakCheckEnabled = readOptionalBoolean(
    value,
    "noBreakCheckEnabled",
  );
  const probabilisticMode = value.probabilisticMode;
  if (Number.isNaN(mainDpsMemberIndex)) {
    throw new PlannerImportError("mainDpsMemberIndex 必须是整数或 null");
  }
  if (
    objective !== undefined &&
    !(OBJECTIVES as readonly unknown[]).includes(objective)
  ) {
    throw new PlannerImportError("objective 无效");
  }
  if (
    incomingDamageMode !== undefined &&
    !(INCOMING_DAMAGE_MODES as readonly unknown[]).includes(
      incomingDamageMode,
    )
  ) {
    throw new PlannerImportError(
      "incomingDamageMode 无效，必须是 DISABLED、AVERAGE 或 MAX_ROLL",
    );
  }
  if (
    probabilisticMode !== undefined &&
    !(PROBABILISTIC_MODES as readonly unknown[]).includes(probabilisticMode)
  ) {
    throw new PlannerImportError(
      "probabilisticMode 无效，必须是 PESSIMISTIC 或 OPTIMISTIC",
    );
  }
  return {
    targetTurns: targetTurns ?? DEFAULT_SOLVE_OPTIONS.targetTurns,
    exactTurnCount:
      exactTurnCount ?? DEFAULT_SOLVE_OPTIONS.exactTurnCount,
    objective:
      (objective as OptimizationObjective | undefined) ??
      DEFAULT_SOLVE_OPTIONS.objective,
    mainDpsMemberIndex:
      mainDpsMemberIndex === undefined
        ? DEFAULT_SOLVE_OPTIONS.mainDpsMemberIndex
        : (mainDpsMemberIndex as number | null),
    survivalCheckEnabled:
      survivalCheckEnabled ?? DEFAULT_SOLVE_OPTIONS.survivalCheckEnabled,
    beamWidth: beamWidth ?? DEFAULT_SOLVE_OPTIONS.beamWidth,
    timeBudgetMillis:
      timeBudgetMillis ?? DEFAULT_SOLVE_OPTIONS.timeBudgetMillis,
    topK: topK ?? DEFAULT_SOLVE_OPTIONS.topK,
    scoreDifficulty:
      scoreDifficulty ?? DEFAULT_SOLVE_OPTIONS.scoreDifficulty,
    scoreModifier: scoreModifier ?? DEFAULT_SOLVE_OPTIONS.scoreModifier,
    incomingDamageMode:
      (incomingDamageMode as IncomingDamageMode | undefined) ??
      DEFAULT_SOLVE_OPTIONS.incomingDamageMode,
    noBreakCheckEnabled:
      noBreakCheckEnabled ?? DEFAULT_SOLVE_OPTIONS.noBreakCheckEnabled,
    probabilisticMode:
      (probabilisticMode as ProbabilisticMode | undefined) ??
      DEFAULT_SOLVE_OPTIONS.probabilisticMode,
  };
}

function normalizeFloatProbOptions(value: unknown): FloatProbOptions {
  if (!isRecord(value)) {
    throw new PlannerImportError("floatProbOptions 必须是对象");
  }
  const hitCount = readOptionalInteger(value, "hitCount");
  const superChain = readOptionalInteger(value, "superChain");
  const bigChain = readOptionalInteger(value, "bigChain");
  const midChain = readOptionalInteger(value, "midChain");
  const smallChain = readOptionalInteger(value, "smallChain");
  const targetDamage = readOptionalNumber(value, "targetDamage");
  const samples = readOptionalInteger(value, "samples");
  let bodyWeights: number[] | undefined;
  if (value.bodyWeights !== undefined) {
    if (!isNumberArray(value.bodyWeights)) {
      throw new PlannerImportError("bodyWeights 必须是数字数组");
    }
    bodyWeights = value.bodyWeights;
  }
  return {
    ...(bodyWeights !== undefined ? { bodyWeights } : {}),
    hitCount: hitCount ?? DEFAULT_FLOAT_PROB_OPTIONS.hitCount,
    superChain: superChain ?? DEFAULT_FLOAT_PROB_OPTIONS.superChain,
    bigChain: bigChain ?? DEFAULT_FLOAT_PROB_OPTIONS.bigChain,
    midChain: midChain ?? DEFAULT_FLOAT_PROB_OPTIONS.midChain,
    smallChain: smallChain ?? DEFAULT_FLOAT_PROB_OPTIONS.smallChain,
    ...(targetDamage !== undefined ? { targetDamage } : {}),
    ...(samples !== undefined ? { samples } : {}),
  };
}

function normalizeScoreOptions(value: unknown): ScoreEstimateOptions {
  if (!isRecord(value)) {
    throw new PlannerImportError("scoreOptions 必须是对象");
  }
  const difficulty = readOptionalInteger(value, "difficulty");
  const targets = readOptionalInteger(value, "targets");
  const bonusDmg = readOptionalNumber(value, "bonusDmg");
  const damageCoeff = readOptionalNumber(value, "damageCoeff");
  const modifier = readOptionalNumber(value, "modifier");
  const hasShield = readOptionalBoolean(value, "hasShield");
  return {
    difficulty: difficulty ?? DEFAULT_SCORE_OPTIONS.difficulty,
    targets: targets ?? DEFAULT_SCORE_OPTIONS.targets,
    bonusDmg: bonusDmg ?? DEFAULT_SCORE_OPTIONS.bonusDmg,
    damageCoeff: damageCoeff ?? DEFAULT_SCORE_OPTIONS.damageCoeff,
    modifier: modifier ?? DEFAULT_SCORE_OPTIONS.modifier,
    hasShield: hasShield ?? DEFAULT_SCORE_OPTIONS.hasShield,
  };
}

type ImportedPlannerState = {
  party: PartyMemberRequest[];
  synchro: SynchroSetupRequest | null;
  elementTranscendence: ElementTranscendenceSetupRequest | null;
  stageMode: PlannerStageMode;
  mode: BattleMode;
  scoreAttackId: number | null;
  ruleIds: number[];
  ruleLabels: string[];
  enemy: EnemySetupRequest;
  maxTurns: number;
  solveOptions: PlannerSolveOptions;
  pinnedTurns: PinnedTurn[];
  manualTurns: TurnDecisionDto[];
  floatProbOptions: FloatProbOptions;
  scoreOptions: ScoreEstimateOptions;
};

type ImportResult = { ok: true } | { ok: false; error: string };

function parseImportedState(json: string): ImportedPlannerState | string {
  let parsed: unknown;
  try {
    parsed = JSON.parse(json);
  } catch {
    return "状态 JSON 格式无效";
  }
  if (!isRecord(parsed)) {
    return "状态 JSON 顶层必须是对象";
  }
  if (parsed.version !== PLANNER_STATE_VERSION) {
    return `仅支持 version ${PLANNER_STATE_VERSION} 的规划状态`;
  }
  if (
    !Array.isArray(parsed.party) ||
    parsed.party.length !== PARTY_SLOT_COUNT
  ) {
    return `party 必须包含 ${PARTY_SLOT_COUNT} 个角色槽位`;
  }
  try {
    const party: PartyMemberRequest[] = [];
    for (let index = 0; index < PARTY_SLOT_COUNT; index += 1) {
      party.push(normalizePartyMember(parsed.party[index], index));
    }
    const synchro = normalizeSynchro(parsed.synchro);
    const elementTranscendence = normalizeElementTranscendence(
      parsed.elementTranscendence,
    );
    if (
      !STAGE_MODES.includes(parsed.stageMode as PlannerStageMode)
    ) {
      return "stageMode 无效";
    }
    if (!BATTLE_MODES.includes(parsed.mode as BattleMode)) {
      return "mode 无效";
    }
    const scoreAttackId = parsed.scoreAttackId;
    if (
      scoreAttackId !== null &&
      scoreAttackId !== undefined &&
      !isInteger(scoreAttackId)
    ) {
      return "scoreAttackId 必须是整数或 null";
    }
    if (!isIntegerArray(parsed.ruleIds)) {
      return "ruleIds 必须是整数数组";
    }
    if (!isStringArray(parsed.ruleLabels)) {
      return "ruleLabels 必须是字符串数组";
    }
    const enemy = normalizeEnemy(parsed.enemy);
    if (!isInteger(parsed.maxTurns) || parsed.maxTurns <= 0) {
      return "maxTurns 必须是大于 0 的整数";
    }
    const solveOptions = normalizeSolveOptions(parsed.solveOptions);
    if (!Array.isArray(parsed.pinnedTurns)) {
      return "pinnedTurns 必须是数组";
    }
    const pinnedTurns = parsed.pinnedTurns.map(normalizePinnedTurn);
    if (!Array.isArray(parsed.manualTurns)) {
      return "manualTurns 必须是数组";
    }
    const manualTurns = parsed.manualTurns.map(normalizeTurnDecision);
    const floatProbOptions = normalizeFloatProbOptions(
      parsed.floatProbOptions,
    );
    const scoreOptions = normalizeScoreOptions(parsed.scoreOptions);
    return {
      party,
      synchro,
      elementTranscendence,
      stageMode: parsed.stageMode as PlannerStageMode,
      mode: parsed.mode as BattleMode,
      scoreAttackId:
        scoreAttackId === undefined ? null : (scoreAttackId as number | null),
      ruleIds: [...parsed.ruleIds],
      ruleLabels: [...parsed.ruleLabels],
      enemy,
      maxTurns: parsed.maxTurns,
      solveOptions,
      pinnedTurns,
      manualTurns,
      floatProbOptions,
      scoreOptions,
    };
  } catch (error) {
    if (error instanceof PlannerImportError) {
      return error.message;
    }
    throw error;
  }
}

export type PlannerState = {
  party: PartyMemberRequest[];
  synchro: SynchroSetupRequest | null;
  elementTranscendence: ElementTranscendenceSetupRequest | null;
  calcStats: CalcStatsResponse | null;
  stageMode: PlannerStageMode;
  mode: BattleMode;
  scoreAttackId: number | null;
  ruleIds: number[];
  ruleLabels: string[];
  enemy: EnemySetupRequest;
  maxTurns: number;
  solveOptions: PlannerSolveOptions;
  pinnedTurns: PinnedTurn[];
  manualTurns: TurnDecisionDto[];
  activeJobId: string | null;
  solveProgress: SolveProgressDto | null;
  solveStatus: SolveJobStatus | null;
  solveResult: SolveResultDto | null;
  selectedCandidateIndex: number | null;
  simulationResult: SimulateResponse | null;
  floatProbOptions: FloatProbOptions;
  scoreOptions: ScoreEstimateOptions;

  updatePartyMember: (
    index: number,
    patch: Partial<PartyMemberRequest>,
  ) => void;
  swapPartyMembers: (a: number, b: number) => void;
  resetPartyMember: (index: number) => void;
  setSynchro: (synchro: SynchroSetupRequest | null) => void;
  setElementTranscendence: (
    elementTranscendence: ElementTranscendenceSetupRequest | null,
  ) => void;
  setCalcStats: (calcStats: CalcStatsResponse | null) => void;
  setStageMode: (stageMode: PlannerStageMode) => void;
  setMode: (mode: BattleMode) => void;
  setScoreAttackId: (scoreAttackId: number | null) => void;
  setRuleIds: (ruleIds: number[]) => void;
  setRuleLabels: (ruleLabels: string[]) => void;
  setScoreAttack: (
    scoreAttackId: number | null,
    ruleIds?: number[],
    ruleLabels?: string[],
  ) => void;
  selectScoreAttackBattle: (params: {
    scoreAttackId: number;
    battleLabel: string;
    difficulty: number;
    isEx: boolean;
    enemySlotIndex: number;
    enemyCount: number;
    enemyLabel: string;
    enemyId?: number;
    paramBorder?: number;
    atkRate?: number;
    clearRules?: boolean;
  }) => void;
  setEnemy: (patch: Partial<EnemySetupRequest>) => void;
  setMaxTurns: (maxTurns: number) => void;
  setSolveOptions: (patch: Partial<PlannerSolveOptions>) => void;
  setFloatProbOptions: (patch: Partial<FloatProbOptions>) => void;
  setScoreOptions: (patch: Partial<ScoreEstimateOptions>) => void;

  upsertPinnedTurn: (turn: PinnedTurn) => void;
  addPinnedTurn: (turn: PinnedTurn) => void;
  removePinnedTurn: (turnNumber: number, subTurn?: number) => void;
  clearPinnedTurns: () => void;

  setManualTurns: (turns: TurnDecisionDto[]) => void;
  updateManualTurn: (index: number, patch: Partial<TurnDecisionDto>) => void;
  addManualTurn: (turn?: TurnDecisionDto) => void;
  removeManualTurn: (index: number) => void;
  clearManualTurns: () => void;

  setActiveJob: (jobId: string | null) => void;
  setSolveProgress: (progress: SolveProgressDto | null) => void;
  setSolveStatus: (status: SolveJobStatusDto | null) => void;
  setSolveResult: (result: SolveResultDto | null) => void;
  clearSolveState: () => void;
  selectCandidate: (
    index: number,
    copyTurnsToManual?: boolean,
  ) => void;
  setSimulationResult: (result: SimulateResponse | null) => void;

  buildBattleSetupRequest: () => BattleSetupRequest;
  buildSolveJobRequest: () => SolveJobRequest;
  buildSimulateRequest: () => SimulateRequest;
  resetAll: () => void;
  exportStateJson: () => string;
  importStateJson: (json: string) => ImportResult;
};

const INITIAL_STATE = {
  party: createEmptyParty(),
  synchro: null as SynchroSetupRequest | null,
  elementTranscendence: null as ElementTranscendenceSetupRequest | null,
  calcStats: null,
  stageMode: "score-attack" as PlannerStageMode,
  mode: "NORMAL" as BattleMode,
  scoreAttackId: null,
  ruleIds: [] as number[],
  ruleLabels: [] as string[],
  enemy: cloneValue(DEFAULT_ENEMY),
  maxTurns: 10,
  solveOptions: cloneValue(DEFAULT_SOLVE_OPTIONS),
  pinnedTurns: [] as PinnedTurn[],
  manualTurns: [] as TurnDecisionDto[],
  activeJobId: null,
  solveProgress: null,
  solveStatus: null,
  solveResult: null,
  selectedCandidateIndex: null,
  simulationResult: null,
  floatProbOptions: cloneValue(DEFAULT_FLOAT_PROB_OPTIONS),
  scoreOptions: cloneValue(DEFAULT_SCORE_OPTIONS),
};

function createInitialState(): typeof INITIAL_STATE {
  return {
    ...INITIAL_STATE,
    party: createEmptyParty(),
    ruleIds: [],
    ruleLabels: [],
    enemy: cloneValue(DEFAULT_ENEMY),
    solveOptions: cloneValue(DEFAULT_SOLVE_OPTIONS),
    pinnedTurns: [],
    manualTurns: [],
    floatProbOptions: cloneValue(DEFAULT_FLOAT_PROB_OPTIONS),
    scoreOptions: cloneValue(DEFAULT_SCORE_OPTIONS),
  };
}

export const usePlannerStore = create<PlannerState>()((set, get) => ({
  ...createInitialState(),

  updatePartyMember: (index, patch) =>
    set((state) => {
      const slot = clampSlotIndex(index);
      if (slot === null) {
        return state;
      }
      const party = state.party.map((member, memberIndex) =>
        memberIndex === slot
          ? { ...member, ...patch, index: slot }
          : member,
      );
      return { party };
    }),

  swapPartyMembers: (a, b) =>
    set((state) => {
      const slotA = clampSlotIndex(a);
      const slotB = clampSlotIndex(b);
      if (slotA === null || slotB === null || slotA === slotB) {
        return state;
      }
      const party = [...state.party];
      const memberA = party[slotA];
      const memberB = party[slotB];
      if (!memberA || !memberB) {
        return state;
      }
      party[slotA] = { ...memberB, index: slotA };
      party[slotB] = { ...memberA, index: slotB };
      return { party };
    }),

  resetPartyMember: (index) =>
    set((state) => {
      const slot = clampSlotIndex(index);
      if (slot === null) {
        return state;
      }
      const party = state.party.map((member, memberIndex) =>
        memberIndex === slot ? createEmptyPartyMember(slot) : member,
      );
      return { party };
    }),

  setSynchro: (synchro) =>
    set({
      synchro: synchro === null ? null : cloneValue(synchro),
    }),
  setElementTranscendence: (elementTranscendence) =>
    set({
      elementTranscendence:
        elementTranscendence === null
          ? null
          : cloneValue(elementTranscendence),
    }),
  setCalcStats: (calcStats) => set({ calcStats }),
  setStageMode: (stageMode) => set({ stageMode }),
  setMode: (mode) => set({ mode }),
  setScoreAttackId: (scoreAttackId) => set({ scoreAttackId }),
  setRuleIds: (ruleIds) => set({ ruleIds: [...ruleIds] }),
  setRuleLabels: (ruleLabels) => set({ ruleLabels: [...ruleLabels] }),
  setScoreAttack: (scoreAttackId, ruleIds, ruleLabels) =>
    set((state) => ({
      scoreAttackId,
      ruleIds: ruleIds === undefined ? state.ruleIds : [...ruleIds],
      ruleLabels:
        ruleLabels === undefined ? state.ruleLabels : [...ruleLabels],
    })),
  selectScoreAttackBattle: (params) =>
    set((state) => {
      const nextMode: BattleMode = params.isEx ? "EX" : "NORMAL";
      const shouldClearRules =
        Boolean(params.clearRules) ||
        state.scoreAttackId !== params.scoreAttackId ||
        state.mode !== nextMode;
      const syncDifficulty = !params.isEx && params.difficulty > 0;
      return {
        stageMode: "score-attack",
        scoreAttackId: params.scoreAttackId,
        mode: nextMode,
        enemy: {
          enemyLabel: params.enemyLabel,
          ...(params.enemyId !== undefined ? { enemyId: params.enemyId } : {}),
          ...(params.paramBorder !== undefined
            ? { paramBorder: params.paramBorder }
            : {}),
          ...(params.atkRate !== undefined ? { atkRate: params.atkRate } : {}),
          scoreAttackBattleLabel: params.battleLabel,
          enemySlotIndex: params.enemySlotIndex,
        },
        ...(shouldClearRules ? { ruleIds: [], ruleLabels: [] } : {}),
        solveOptions: syncDifficulty
          ? { ...state.solveOptions, scoreDifficulty: params.difficulty }
          : state.solveOptions,
        scoreOptions: {
          ...state.scoreOptions,
          targets: Math.max(1, params.enemyCount),
          ...(syncDifficulty ? { difficulty: params.difficulty } : {}),
        },
      };
    }),
  setEnemy: (patch) =>
    set((state) => ({
      enemy: { ...state.enemy, ...patch },
    })),
  setMaxTurns: (maxTurns) => set({ maxTurns }),
  setSolveOptions: (patch) =>
    set((state) => ({
      solveOptions: { ...state.solveOptions, ...patch },
    })),
  setFloatProbOptions: (patch) =>
    set((state) => ({
      floatProbOptions: { ...state.floatProbOptions, ...patch },
    })),
  setScoreOptions: (patch) =>
    set((state) => ({
      scoreOptions: { ...state.scoreOptions, ...patch },
    })),

  upsertPinnedTurn: (turn) =>
    set((state) => {
      const incoming = cloneValue(turn);
      // 同一主回合与子回合序号视为同一条钉选，缺省 subTurn 等价于 0
      const matchesIncoming = (item: PinnedTurn) =>
        incoming.turn !== undefined &&
        item.turn === incoming.turn &&
        resolvePinnedSubTurn(item) === resolvePinnedSubTurn(incoming);
      const exists = state.pinnedTurns.some(matchesIncoming);
      const pinnedTurns = exists
        ? state.pinnedTurns.map((item) =>
            matchesIncoming(item) ? incoming : item,
          )
        : [...state.pinnedTurns, incoming];
      pinnedTurns.sort(
        (left, right) =>
          (left.turn ?? 0) - (right.turn ?? 0) ||
          resolvePinnedSubTurn(left) - resolvePinnedSubTurn(right),
      );
      return { pinnedTurns };
    }),

  addPinnedTurn: (turn) =>
    set((state) => ({
      pinnedTurns: [...state.pinnedTurns, cloneValue(turn)],
    })),

  removePinnedTurn: (turnNumber, subTurn = 0) =>
    set((state) => ({
      pinnedTurns: state.pinnedTurns.filter(
        (item) =>
          !(
            item.turn === turnNumber &&
            resolvePinnedSubTurn(item) === subTurn
          ),
      ),
    })),

  clearPinnedTurns: () => set({ pinnedTurns: [] }),

  setManualTurns: (turns) => set({ manualTurns: cloneValue(turns) }),

  updateManualTurn: (index, patch) =>
    set((state) => {
      if (
        !Number.isInteger(index) ||
        index < 0 ||
        index >= state.manualTurns.length
      ) {
        return state;
      }
      const manualTurns = state.manualTurns.map((turn, turnIndex) =>
        turnIndex === index ? { ...turn, ...patch } : turn,
      );
      return { manualTurns };
    }),

  addManualTurn: (turn) =>
    set((state) => ({
      manualTurns: [
        ...state.manualTurns,
        turn === undefined ? cloneValue(DEFAULT_MANUAL_TURN) : cloneValue(turn),
      ],
    })),

  removeManualTurn: (index) =>
    set((state) => {
      if (
        !Number.isInteger(index) ||
        index < 0 ||
        index >= state.manualTurns.length
      ) {
        return state;
      }
      return {
        manualTurns: state.manualTurns.filter(
          (_, turnIndex) => turnIndex !== index,
        ),
      };
    }),

  clearManualTurns: () => set({ manualTurns: [] }),

  setActiveJob: (jobId) =>
    set({
      activeJobId: jobId,
      solveProgress: null,
      solveStatus: null,
      solveResult: null,
      selectedCandidateIndex: null,
      simulationResult: null,
    }),

  setSolveProgress: (progress) =>
    set((state) => ({
      solveProgress: progress,
      activeJobId: progress?.jobId ?? state.activeJobId,
      solveStatus: progress?.status ?? state.solveStatus,
    })),

  setSolveStatus: (status) =>
    set((state) => {
      if (status === null) {
        return { solveStatus: null };
      }
      const result = status.result ?? state.solveResult;
      const candidates = result?.candidates ?? [];
      const currentSelection = state.selectedCandidateIndex;
      const selectedCandidateIndex =
        candidates.length === 0
          ? null
          : currentSelection !== null &&
              currentSelection >= 0 &&
              currentSelection < candidates.length
            ? currentSelection
            : 0;
      return {
        activeJobId: status.jobId ?? state.activeJobId,
        solveStatus: status.status ?? state.solveStatus,
        solveProgress: status.progress ?? state.solveProgress,
        solveResult: result,
        selectedCandidateIndex,
      };
    }),

  setSolveResult: (result) =>
    set({
      solveResult: result,
      selectedCandidateIndex:
        result?.candidates && result.candidates.length > 0 ? 0 : null,
    }),

  clearSolveState: () =>
    set({
      activeJobId: null,
      solveProgress: null,
      solveStatus: null,
      solveResult: null,
      selectedCandidateIndex: null,
      simulationResult: null,
    }),

  selectCandidate: (index, copyTurnsToManual = false) =>
    set((state) => {
      const candidates = state.solveResult?.candidates ?? [];
      if (
        !Number.isInteger(index) ||
        index < 0 ||
        index >= candidates.length
      ) {
        return state;
      }
      const candidate: SolveCandidateDto | undefined = candidates[index];
      if (!candidate) {
        return state;
      }
      const candidateTurns =
        candidate.decisions ??
        (candidate as { turns?: TurnDecisionDto[] }).turns ??
        [];
      return {
        selectedCandidateIndex: index,
        ...(copyTurnsToManual
          ? { manualTurns: cloneValue(candidateTurns) }
          : {}),
      };
    }),

  setSimulationResult: (result) => set({ simulationResult: result }),

  buildBattleSetupRequest: () => {
    const state = get();
    const useScoreAttack = state.stageMode === "score-attack";
    const synchroTeam = state.synchro?.team?.trim();
    const synchroPayload = synchroTeam
      ? {
          team: synchroTeam,
          ...(state.synchro?.initialGauge !== undefined
            ? { initialGauge: state.synchro.initialGauge }
            : {}),
        }
      : undefined;
    const transcendenceElement = state.elementTranscendence?.element?.trim();
    const transcendencePayload = transcendenceElement
      ? {
          element: transcendenceElement,
          ...(state.elementTranscendence?.initialGauge !== undefined
            ? { initialGauge: state.elementTranscendence.initialGauge }
            : {}),
        }
      : undefined;
    return {
      mode: state.mode,
      maxTurns: state.maxTurns,
      party: cloneValue(state.party),
      enemy: cloneValue(state.enemy),
      ...(useScoreAttack && state.scoreAttackId !== null
        ? { scoreAttackId: state.scoreAttackId }
        : {}),
      ruleIds: useScoreAttack ? [...state.ruleIds] : [],
      ruleLabels: useScoreAttack ? [...state.ruleLabels] : [],
      incomingDamageMode: state.solveOptions.incomingDamageMode,
      probabilisticMode: state.solveOptions.probabilisticMode,
      ...(synchroPayload ? { synchro: synchroPayload } : {}),
      ...(transcendencePayload
        ? { elementTranscendence: transcendencePayload }
        : {}),
    };
  },

  buildSolveJobRequest: () => {
    const state = get();
    const options = state.solveOptions;
    return {
      setup: get().buildBattleSetupRequest(),
      targetTurns: options.targetTurns,
      exactTurnCount: options.exactTurnCount,
      objective: options.objective,
      ...(options.mainDpsMemberIndex !== null
        ? { mainDpsMemberIndex: options.mainDpsMemberIndex }
        : {}),
      pinnedTurns: cloneValue(state.pinnedTurns),
      survivalCheckEnabled: options.survivalCheckEnabled,
      beamWidth: options.beamWidth,
      timeBudgetMillis: options.timeBudgetMillis,
      topK: options.topK,
      scoreDifficulty: options.scoreDifficulty,
      scoreModifier: options.scoreModifier,
      incomingDamageMode: options.incomingDamageMode,
      noBreakCheckEnabled: options.noBreakCheckEnabled,
      probabilisticMode: options.probabilisticMode,
    };
  },

  buildSimulateRequest: () => {
    const state = get();
    return {
      setup: get().buildBattleSetupRequest(),
      turns: cloneValue(state.manualTurns),
      scoreOptions: cloneValue(state.scoreOptions),
      floatProbOptions: cloneValue(state.floatProbOptions),
      incomingDamageMode: state.solveOptions.incomingDamageMode,
      probabilisticMode: state.solveOptions.probabilisticMode,
    };
  },

  resetAll: () => set(createInitialState()),

  exportStateJson: () => {
    const state = get();
    const payload = {
      version: PLANNER_STATE_VERSION,
      party: cloneValue(state.party),
      synchro: state.synchro ? cloneValue(state.synchro) : null,
      elementTranscendence: state.elementTranscendence
        ? cloneValue(state.elementTranscendence)
        : null,
      stageMode: state.stageMode,
      mode: state.mode,
      scoreAttackId: state.scoreAttackId,
      ruleIds: [...state.ruleIds],
      ruleLabels: [...state.ruleLabels],
      enemy: cloneValue(state.enemy),
      maxTurns: state.maxTurns,
      solveOptions: cloneValue(state.solveOptions),
      pinnedTurns: cloneValue(state.pinnedTurns),
      manualTurns: cloneValue(state.manualTurns),
      floatProbOptions: cloneValue(state.floatProbOptions),
      scoreOptions: cloneValue(state.scoreOptions),
    };
    return JSON.stringify(payload, null, 2);
  },

  importStateJson: (json) => {
    const parsed = parseImportedState(json);
    if (typeof parsed === "string") {
      return { ok: false, error: parsed };
    }
    set({
      ...parsed,
      calcStats: null,
      activeJobId: null,
      solveProgress: null,
      solveStatus: null,
      solveResult: null,
      selectedCandidateIndex: null,
      simulationResult: null,
    });
    return { ok: true };
  },
}));
