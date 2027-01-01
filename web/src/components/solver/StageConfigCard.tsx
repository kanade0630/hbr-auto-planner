import { ChevronDown, ChevronUp, Plus, Search, Shield, Sparkles, Swords, Target, X } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type { ChangeEvent } from "react";

import type {
  BattleMode,
  CatalogIndexItem,
  CatalogScoreAttackDto,
  CatalogScoreAttackRuleDto,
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
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { cn } from "@/lib/utils";
import { usePlannerStore } from "@/stores/plannerStore";
import { formatNumber, getCatalogItemName } from "./solverFormat";
import {
  formatElementName,
  getBattleDisplayName,
  getBossDisplayName,
  getEnemyResistances,
  getEnemyWeaknesses,
  getScoreAttackTitle,
  StagePickerDialog,
} from "./StagePickerDialog";

type NumericInputProps = {
  id?: string;
  value: number | null | undefined;
  onChange: (value: number | undefined) => void;
  integer?: boolean;
  allowEmpty?: boolean;
  min?: number;
  max?: number;
  placeholder?: string;
  className?: string;
  onValidityChange?: (isValid: boolean) => void;
};

function NumericInput({
  id,
  value,
  onChange,
  integer = false,
  allowEmpty = false,
  min,
  max,
  placeholder,
  className,
  onValidityChange,
}: NumericInputProps) {
  const [text, setText] = useState(
    value === null || value === undefined ? "" : String(value),
  );

  useEffect(() => {
    const normalizedValue = value === null || value === undefined ? null : value;
    const parsedText = text.trim() === "" ? null : Number(text);
    if (parsedText !== normalizedValue) {
      setText(normalizedValue === null ? "" : String(normalizedValue));
    }
  }, [value]);

  const isValid = (parsed: number): boolean => {
    if (!Number.isFinite(parsed)) {
      return false;
    }
    if (integer && !Number.isInteger(parsed)) {
      return false;
    }
    if (min !== undefined && parsed < min) {
      return false;
    }
    if (max !== undefined && parsed > max) {
      return false;
    }
    return true;
  };

  const handleChange = (event: ChangeEvent<HTMLInputElement>) => {
    const raw = event.target.value;
    setText(raw);
    if (raw.trim() === "") {
      if (allowEmpty) {
        onChange(undefined);
      }
      onValidityChange?.(allowEmpty);
      return;
    }
    const parsed = Number(raw);
    if (isValid(parsed)) {
      onChange(parsed);
      onValidityChange?.(true);
    } else {
      onValidityChange?.(false);
    }
  };

  const handleBlur = () => {
    const raw = text.trim();
    if (raw === "") {
      if (allowEmpty) {
        onChange(undefined);
        onValidityChange?.(true);
      } else {
        setText(value === null || value === undefined ? "" : String(value));
        onValidityChange?.(true);
      }
      return;
    }
    const parsed = Number(raw);
    if (isValid(parsed)) {
      onChange(parsed);
      onValidityChange?.(true);
    } else {
      setText(value === null || value === undefined ? "" : String(value));
      onValidityChange?.(true);
    }
  };

  return (
    <Input
      id={id}
      type="number"
      inputMode={integer ? "numeric" : "decimal"}
      value={text}
      min={min}
      max={max}
      placeholder={placeholder}
      className={cn("tabular-nums", className)}
      onChange={handleChange}
      onBlur={handleBlur}
    />
  );
}

const BATTLE_MODES: readonly BattleMode[] = ["NORMAL", "EX"];

function isRuleSelected(
  rule: CatalogScoreAttackRuleDto,
  selectedIds: readonly number[],
): boolean {
  const aliases = rule.aliasIds ?? [];
  return selectedIds.some((id) => id === rule.id || aliases.includes(id));
}

function getRuleTitle(rule: CatalogScoreAttackRuleDto): string {
  return (
    rule.nameZh?.trim() ||
    rule.nameJa?.trim() ||
    rule.label?.trim() ||
    (rule.id !== undefined ? `#${rule.id}` : "未命名词条")
  );
}

function getRuleDescription(rule: CatalogScoreAttackRuleDto): string {
  const desc = rule.descriptionZh?.trim() || rule.descriptionJa?.trim() || "";
  return desc && desc !== getRuleTitle(rule) ? desc : "";
}

function formatRuleTarget(target: string | undefined): string {
  if (!target) {
    return "";
  }
  if (target === "Enemy") {
    return "敌方";
  }
  if (target === "Member") {
    return "我方";
  }
  return target;
}

export type StageConfigCardProps = {
  enemies?: CatalogIndexItem[];
  scoreAttacks?: CatalogScoreAttackDto[];
  catalogLoading?: boolean;
  catalogError?: boolean;
  scoreAttacksLoading?: boolean;
  scoreAttacksError?: boolean;
};

export function StageConfigCard({
  enemies,
  scoreAttacks,
  catalogLoading = false,
  catalogError = false,
  scoreAttacksLoading = false,
  scoreAttacksError = false,
}: StageConfigCardProps) {
  const stageMode = usePlannerStore((state) => state.stageMode);
  const mode = usePlannerStore((state) => state.mode);
  const scoreAttackId = usePlannerStore((state) => state.scoreAttackId);
  const ruleIds = usePlannerStore((state) => state.ruleIds);
  const ruleLabels = usePlannerStore((state) => state.ruleLabels);
  const enemy = usePlannerStore((state) => state.enemy);
  const setStageMode = usePlannerStore((state) => state.setStageMode);
  const setMode = usePlannerStore((state) => state.setMode);
  const setScoreAttackId = usePlannerStore((state) => state.setScoreAttackId);
  const setScoreAttack = usePlannerStore((state) => state.setScoreAttack);
  const selectScoreAttackBattle = usePlannerStore(
    (state) => state.selectScoreAttackBattle,
  );
  const setEnemy = usePlannerStore((state) => state.setEnemy);

  const [showAdvanced, setShowAdvanced] = useState(false);
  const [enemySearch, setEnemySearch] = useState("");
  const [customRuleId, setCustomRuleId] = useState("");
  const [customRuleLabel, setCustomRuleLabel] = useState("");
  const [ruleError, setRuleError] = useState<string | null>(null);
  const [dummyDpValid, setDummyDpValid] = useState(true);
  const [dummyHpValid, setDummyHpValid] = useState(true);
  const [paramBorderValid, setParamBorderValid] = useState(true);
  const [atkRateValid, setAtkRateValid] = useState(true);

  const scoreAttackCatalog = useMemo(() => scoreAttacks ?? [], [scoreAttacks]);
  const enemyCatalog = useMemo(() => enemies ?? [], [enemies]);

  const activeScoreAttack = useMemo(
    () =>
      scoreAttackId !== null
        ? scoreAttackCatalog.find((item) => item.id === scoreAttackId)
        : undefined,
    [scoreAttackCatalog, scoreAttackId],
  );

  const activeBattle = useMemo(() => {
    const battles = activeScoreAttack?.battles ?? [];
    if (battles.length === 0) {
      return undefined;
    }
    if (enemy.scoreAttackBattleLabel) {
      const exact = battles.find((b) => b.label === enemy.scoreAttackBattleLabel);
      if (exact) {
        return exact;
      }
    }
    if (enemy.enemyLabel) {
      const byEnemy = battles.find((b) =>
        (b.enemies ?? []).some((e) => e.label === enemy.enemyLabel),
      );
      if (byEnemy) {
        return byEnemy;
      }
    }
    return undefined;
  }, [activeScoreAttack, enemy.enemyLabel, enemy.scoreAttackBattleLabel]);

  const activeBattleEnemies = activeBattle?.enemies ?? [];
  const activeEnemy = useMemo(() => {
    if (activeBattleEnemies.length === 0) {
      return undefined;
    }
    if (enemy.enemySlotIndex !== undefined) {
      const bySlot = activeBattleEnemies.find(
        (e) => e.slotIndex === enemy.enemySlotIndex,
      );
      if (bySlot) {
        return bySlot;
      }
    }
    if (enemy.enemyLabel) {
      const byLabel = activeBattleEnemies.find((e) => e.label === enemy.enemyLabel);
      if (byLabel) {
        return byLabel;
      }
    }
    return activeBattleEnemies[0];
  }, [activeBattleEnemies, enemy.enemyLabel, enemy.enemySlotIndex]);

  const modeRules = useMemo(() => {
    if (!activeScoreAttack?.rules?.length) {
      return [] as CatalogScoreAttackRuleDto[];
    }
    const wantEx = mode === "EX";
    return activeScoreAttack.rules.filter((rule) => Boolean(rule.ex) === wantEx);
  }, [activeScoreAttack, mode]);

  const selectedModeRules = useMemo(
    () => modeRules.filter((rule) => isRuleSelected(rule, ruleIds)),
    [modeRules, ruleIds],
  );

  const knownModeRuleIdSet = useMemo(() => {
    const ids = new Set<number>();
    for (const rule of modeRules) {
      if (rule.id !== undefined) {
        ids.add(rule.id);
      }
      for (const aliasId of rule.aliasIds ?? []) {
        ids.add(aliasId);
      }
    }
    return ids;
  }, [modeRules]);

  const extraCustomRules = useMemo(() => {
    const entries: Array<{ id: number; label: string; index: number }> = [];
    ruleIds.forEach((id, index) => {
      if (!knownModeRuleIdSet.has(id)) {
        entries.push({ id, label: ruleLabels[index] ?? "", index });
      }
    });
    return entries;
  }, [knownModeRuleIdSet, ruleIds, ruleLabels]);

  const normalMaxRules =
    mode === "NORMAL" && (activeScoreAttack?.maxRules ?? 0) > 0
      ? activeScoreAttack!.maxRules!
      : null;

  const filteredEnemies = useMemo(() => {
    const keyword = enemySearch.trim().toLowerCase();
    if (!keyword) {
      return enemyCatalog.slice(0, 8);
    }
    return enemyCatalog
      .filter((item) =>
        [item.nameZh, item.nameJa, item.label, item.id, item.category].some(
          (value) => value?.toLowerCase().includes(keyword),
        ),
      )
      .slice(0, 24);
  }, [enemyCatalog, enemySearch]);

  const selectedIndexEnemy = useMemo(
    () =>
      enemyCatalog.find(
        (item) =>
          (item.label !== undefined && item.label === enemy.enemyLabel) ||
          getCatalogItemName(item) === enemy.enemyLabel ||
          (item.id !== undefined &&
            item.id.trim() !== "" &&
            enemy.enemyId !== undefined &&
            Number(item.id) === enemy.enemyId),
      ),
    [enemy.enemyId, enemy.enemyLabel, enemyCatalog],
  );

  const handleToggleRule = (rule: CatalogScoreAttackRuleDto) => {
    if (rule.id === undefined || !rule.label) {
      return;
    }
    const selected = isRuleSelected(rule, ruleIds);
    if (mode === "EX") {
      // EX 模式下严格互斥单选；再次点击已选项可取消选择
      if (selected) {
        setScoreAttack(scoreAttackId, [], []);
      } else {
        setScoreAttack(scoreAttackId, [rule.id], [rule.label]);
      }
      return;
    }

    const aliases = new Set<number>([rule.id, ...(rule.aliasIds ?? [])]);
    if (selected) {
      const nextIds: number[] = [];
      const nextLabels: string[] = [];
      ruleIds.forEach((id, index) => {
        if (!aliases.has(id)) {
          nextIds.push(id);
          nextLabels.push(ruleLabels[index] ?? "");
        }
      });
      setScoreAttack(scoreAttackId, nextIds, nextLabels);
      return;
    }

    if (normalMaxRules !== null && selectedModeRules.length >= normalMaxRules) {
      return;
    }
    setScoreAttack(
      scoreAttackId,
      [...ruleIds, rule.id],
      [...ruleLabels, rule.label],
    );
  };

  const handleQuickSwitchMode = (nextMode: BattleMode) => {
    if (nextMode === mode) {
      return;
    }
    if (!activeScoreAttack || activeScoreAttack.id === undefined) {
      setMode(nextMode);
      setScoreAttack(scoreAttackId, [], []);
      return;
    }
    const wantEx = nextMode === "EX";
    const targetBattle = (activeScoreAttack.battles ?? []).find(
      (b) => Boolean(b.ex) === wantEx,
    );
    const targetEnemy = targetBattle?.enemies?.[0];
    if (targetBattle?.label && targetEnemy?.label) {
      selectScoreAttackBattle({
        scoreAttackId: activeScoreAttack.id,
        battleLabel: targetBattle.label,
        difficulty: targetBattle.difficulty ?? 0,
        isEx: wantEx,
        enemySlotIndex: targetEnemy.slotIndex ?? 0,
        enemyCount: Math.max(1, targetBattle.enemies?.length ?? 1),
        enemyLabel: targetEnemy.label,
        enemyId: targetEnemy.id,
        paramBorder: targetEnemy.paramBorder,
        atkRate: targetEnemy.atkRate,
        clearRules: true,
      });
      return;
    }
    setMode(nextMode);
    setScoreAttack(scoreAttackId, [], []);
  };

  const handleQuickSwitchEnemySlot = (slotIndex: number) => {
    if (
      !activeScoreAttack ||
      activeScoreAttack.id === undefined ||
      !activeBattle?.label
    ) {
      return;
    }
    const targetEnemy = activeBattleEnemies.find(
      (e) => (e.slotIndex ?? 0) === slotIndex,
    );
    if (!targetEnemy?.label) {
      return;
    }
    selectScoreAttackBattle({
      scoreAttackId: activeScoreAttack.id,
      battleLabel: activeBattle.label,
      difficulty: activeBattle.difficulty ?? 0,
      isEx: Boolean(activeBattle.ex),
      enemySlotIndex: slotIndex,
      enemyCount: Math.max(1, activeBattleEnemies.length),
      enemyLabel: targetEnemy.label,
      enemyId: targetEnemy.id,
      paramBorder: targetEnemy.paramBorder,
      atkRate: targetEnemy.atkRate,
      clearRules: false,
    });
  };

  const handleSelectLegacyEnemy = (item: CatalogIndexItem) => {
    const enemyLabel = item.label?.trim() || getCatalogItemName(item);
    const rawId = item.id?.trim() ?? "";
    const enemyId = /^\d+$/.test(rawId) ? Number(rawId) : undefined;
    setEnemy({
      enemyLabel,
      enemyId,
      scoreAttackBattleLabel: undefined,
      enemySlotIndex: undefined,
    });
    setEnemySearch(getCatalogItemName(item));
  };

  const handleRemoveRuleIndex = (index: number) => {
    const nextIds = ruleIds.filter((_, itemIndex) => itemIndex !== index);
    const nextLabels = ruleLabels.filter(
      (_, itemIndex) => itemIndex !== index,
    );
    setScoreAttack(scoreAttackId, nextIds, nextLabels);
  };

  const handleAddCustomRule = () => {
    const rawId = customRuleId.trim();
    const parsedId = Number(rawId);
    if (!/^\d+$/.test(rawId) || !Number.isInteger(parsedId) || parsedId <= 0) {
      setRuleError("词条 ID 必须为正整数。");
      return;
    }
    const label = customRuleLabel.trim();
    if (label === "") {
      setRuleError("请填写词条标签。");
      return;
    }

    const existingIndex = ruleIds.indexOf(parsedId);
    if (existingIndex >= 0) {
      const nextLabels = [...ruleLabels];
      while (nextLabels.length < ruleIds.length) {
        nextLabels.push("");
      }
      nextLabels[existingIndex] = label;
      setScoreAttack(scoreAttackId, [...ruleIds], nextLabels);
    } else {
      setScoreAttack(
        scoreAttackId,
        [...ruleIds, parsedId],
        [...ruleLabels, label],
      );
    }
    setCustomRuleId("");
    setCustomRuleLabel("");
    setRuleError(null);
  };

  const activeWeaknesses = getEnemyWeaknesses(activeEnemy);
  const activeResistances = getEnemyResistances(activeEnemy);
  const activeAbsorbs = activeEnemy?.absorbElements ?? [];
  const activeShieldElements = activeEnemy?.shieldElements ?? [];

  return (
    <Card className="border-border/70 shadow-card tabular-nums">
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <Swords className="h-4 w-4" aria-hidden="true" />
          关卡配置
        </CardTitle>
        <CardDescription>
          通过弹窗选择高分挑战期数与场次，或切换自定义木桩；词条与真实血量由后端装配。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <div className="grid gap-2 sm:grid-cols-2" role="group" aria-label="关卡模式">
          <Button
            type="button"
            variant={stageMode === "score-attack" ? "default" : "outline"}
            className={cn(
              stageMode === "score-attack" &&
                "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
            )}
            onClick={() => {
              if (stageMode !== "score-attack") {
                setEnemy({
                  enemyLabel: "",
                  enemyId: undefined,
                  scoreAttackBattleLabel: undefined,
                  enemySlotIndex: undefined,
                });
              }
              setStageMode("score-attack");
            }}
          >
            <Target className="h-4 w-4" aria-hidden="true" />
            高分挑战
          </Button>
          <Button
            type="button"
            variant={stageMode === "custom-dummy" ? "default" : "outline"}
            className={cn(
              stageMode === "custom-dummy" &&
                "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
            )}
            onClick={() => {
              if (stageMode !== "custom-dummy") {
                setEnemy({
                  enemyLabel: "",
                  enemyId: undefined,
                  scoreAttackBattleLabel: undefined,
                  enemySlotIndex: undefined,
                });
              }
              setStageMode("custom-dummy");
            }}
          >
            <Swords className="h-4 w-4" aria-hidden="true" />
            自定义木桩
          </Button>
        </div>

        {stageMode === "score-attack" ? (
          <div className="space-y-4">
            <div className="space-y-2">
              <Label>高分挑战关卡</Label>
              <StagePickerDialog
                scoreAttacks={scoreAttackCatalog}
                selectedScoreAttackId={scoreAttackId}
                selectedBattleLabel={enemy.scoreAttackBattleLabel}
                selectedEnemySlotIndex={enemy.enemySlotIndex ?? 0}
                selectedEnemyLabel={enemy.enemyLabel}
                disabled={scoreAttacksLoading}
                onConfirm={(selection) => {
                  selectScoreAttackBattle(selection);
                }}
                onClear={() => {
                  setScoreAttack(null, [], []);
                  setEnemy({
                    enemyLabel: "",
                    enemyId: undefined,
                    paramBorder: undefined,
                    atkRate: undefined,
                    scoreAttackBattleLabel: undefined,
                    enemySlotIndex: undefined,
                  });
                }}
              />
              {scoreAttacksLoading && (
                <p role="status" className="text-xs text-muted-foreground">
                  正在加载高分挑战目录…
                </p>
              )}
              {scoreAttacksError && (
                <p className="text-xs text-muted-foreground">
                  高分挑战目录加载失败或后端离线，可展开下方「高级 / 手动覆盖」直接填写。
                </p>
              )}
            </div>

            {activeScoreAttack && activeEnemy ? (
              <div className="space-y-3 rounded-xl border border-border/70 bg-muted/30 p-4 shadow-sm">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <p className="truncate text-sm font-semibold">
                        {getScoreAttackTitle(activeScoreAttack)} ·{" "}
                        {getBossDisplayName(activeEnemy)}
                      </p>
                      <Badge variant={mode === "EX" ? "default" : "secondary"}>
                        {mode}
                      </Badge>
                      {activeBattle && (
                        <Badge variant="outline">
                          {getBattleDisplayName(activeBattle)}
                        </Badge>
                      )}
                    </div>
                    {activeEnemy.nameJa &&
                      activeEnemy.nameJa !== activeEnemy.nameZh && (
                        <p className="mt-0.5 truncate text-xs text-muted-foreground">
                          {activeEnemy.nameJa}
                        </p>
                      )}
                  </div>
                  {activeScoreAttack.hasEx && (
                    <div className="flex shrink-0 gap-1" role="group" aria-label="快速切换战斗模式">
                      {BATTLE_MODES.map((battleMode) => (
                        <Button
                          key={battleMode}
                          type="button"
                          size="sm"
                          variant={mode === battleMode ? "default" : "outline"}
                          className={cn(
                            "h-7 px-2.5 text-xs",
                            mode === battleMode &&
                              "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                          )}
                          onClick={() => handleQuickSwitchMode(battleMode)}
                        >
                          {battleMode === "EX" ? (
                            <span className="flex items-center gap-1">
                              <Sparkles className="h-3 w-3" aria-hidden="true" />
                              EX
                            </span>
                          ) : (
                            "NORMAL"
                          )}
                        </Button>
                      ))}
                    </div>
                  )}
                </div>

                {activeBattleEnemies.length > 1 && (
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="text-xs text-muted-foreground">模拟目标：</span>
                    {activeBattleEnemies.map((item) => {
                      const slot = item.slotIndex ?? 0;
                      const isCurrent = (activeEnemy.slotIndex ?? 0) === slot;
                      return (
                        <Button
                          key={`${slot}-${item.label}`}
                          type="button"
                          size="sm"
                          variant={isCurrent ? "default" : "outline"}
                          className={cn(
                            "h-7 px-2.5 text-xs",
                            isCurrent &&
                              "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                          )}
                          onClick={() => handleQuickSwitchEnemySlot(slot)}
                        >
                          目标 {slot + 1}：{getBossDisplayName(item)}
                        </Button>
                      );
                    })}
                    <Badge variant="warning" className="tabular-nums">
                      targets = {activeBattleEnemies.length}
                    </Badge>
                  </div>
                )}

                <dl className="grid grid-cols-2 gap-2 text-xs sm:grid-cols-4">
                  <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                    <dt className="text-muted-foreground">DP</dt>
                    <dd className="mt-0.5 font-mono font-semibold">
                      {formatNumber(activeEnemy.dp, 0)}
                      {(activeEnemy.dpBarCount ?? 0) > 1
                        ? ` (${activeEnemy.dpBarCount}条)`
                        : ""}
                    </dd>
                  </div>
                  <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                    <dt className="text-muted-foreground">HP</dt>
                    <dd className="mt-0.5 font-mono font-semibold">
                      {formatNumber(activeEnemy.hp, 0)}
                      {(activeEnemy.hpBarCount ?? 0) > 1
                        ? ` (${activeEnemy.hpBarCount}条)`
                        : ""}
                    </dd>
                  </div>
                  <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                    <dt className="text-muted-foreground">属性边界</dt>
                    <dd className="mt-0.5 font-mono font-semibold">
                      {enemy.paramBorder ?? activeEnemy.paramBorder ?? "—"}
                    </dd>
                  </div>
                  <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                    <dt className="text-muted-foreground">攻击倍率</dt>
                    <dd className="mt-0.5 font-mono font-semibold">
                      {enemy.atkRate !== undefined
                        ? formatNumber(enemy.atkRate, 2)
                        : activeEnemy.atkRate !== undefined
                          ? formatNumber(activeEnemy.atkRate, 2)
                          : "—"}
                    </dd>
                  </div>
                </dl>

                <div className="flex flex-wrap gap-1.5">
                  {activeWeaknesses.map((w) => (
                    <Badge key={w.key} variant="success" className="tabular-nums">
                      弱 {w.label} +{Math.abs(w.value)}%
                    </Badge>
                  ))}
                  {activeResistances.map((r) => (
                    <Badge key={r.key} variant="secondary" className="tabular-nums">
                      耐 {r.label} -{r.value}%
                    </Badge>
                  ))}
                  {activeAbsorbs.map((el) => (
                    <Badge key={el} variant="destructive">
                      吸收 {formatElementName(el)}
                    </Badge>
                  ))}
                  {activeShieldElements.length > 0 && (
                    <Badge variant="warning" className="gap-1 tabular-nums">
                      <Shield className="h-3 w-3" aria-hidden="true" />
                      属性盾：{activeShieldElements.map(formatElementName).join("/")}
                      {activeEnemy.shieldDefUpRate
                        ? ` · 防御+${Math.round(activeEnemy.shieldDefUpRate * 100)}%`
                        : ""}
                    </Badge>
                  )}
                </div>
              </div>
            ) : selectedIndexEnemy || enemy.enemyLabel?.trim() || scoreAttackId !== null ? (
              <div className="space-y-2 rounded-xl border border-border/70 bg-muted/30 p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <p className="text-sm font-semibold">
                    {selectedIndexEnemy
                      ? getCatalogItemName(selectedIndexEnemy)
                      : enemy.enemyLabel?.trim() || `高分挑战 #${scoreAttackId ?? "—"}`}
                  </p>
                  <Badge variant="outline">手动配置</Badge>
                </div>
                <p className="text-xs text-muted-foreground">
                  {scoreAttackId !== null ? `高分挑战 ID ${scoreAttackId}` : "未指定高分挑战 ID"}
                  {enemy.enemyLabel?.trim() ? ` · 标签 ${enemy.enemyLabel.trim()}` : ""}
                  {" · 详细 DP / HP / 耐性由后端载入"}
                </p>
              </div>
            ) : (
              <p className="rounded-lg border border-dashed border-border px-4 py-4 text-xs text-muted-foreground">
                尚未选择关卡。点击上方按钮打开高分挑战弹窗，一键载入期数、难度/EX 与真实 Boss 数值。
              </p>
            )}

            <div className="space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <Label>挑战词条</Label>
                {mode === "EX" ? (
                  <Badge variant="outline" className="tabular-nums">
                    EX 单选 · {selectedModeRules.length > 0 ? "已选 1 / 1" : "未选"}
                  </Badge>
                ) : (
                  <Badge variant="outline" className="tabular-nums">
                    {normalMaxRules !== null
                      ? `已选 ${selectedModeRules.length} / ${normalMaxRules}`
                      : `已选 ${ruleIds.length} 项`}
                  </Badge>
                )}
              </div>

              {modeRules.length > 0 ? (
                <div className="space-y-1.5">
                  {modeRules.map((rule) => {
                    const selected = isRuleSelected(rule, ruleIds);
                    const disabledByCap =
                      mode === "NORMAL" &&
                      !selected &&
                      normalMaxRules !== null &&
                      selectedModeRules.length >= normalMaxRules;
                    const title = getRuleTitle(rule);
                    const description = getRuleDescription(rule);
                    const targetLabel = formatRuleTarget(rule.target);

                    return (
                      <label
                        key={rule.id ?? rule.label}
                        className={cn(
                          "flex items-start gap-3 rounded-lg border px-3 py-2.5 text-sm transition-colors",
                          selected
                            ? "border-primary bg-primary/10 ring-1 ring-primary/20"
                            : "border-border/70 bg-background/50 hover:bg-accent/50",
                          disabledByCap
                            ? "cursor-not-allowed opacity-50 hover:bg-transparent"
                            : "cursor-pointer",
                        )}
                      >
                        <input
                          type={mode === "EX" ? "radio" : "checkbox"}
                          name={mode === "EX" ? "score-attack-ex-rule" : undefined}
                          className="mt-0.5 h-4 w-4 shrink-0 accent-primary"
                          checked={selected}
                          disabled={disabledByCap}
                          aria-label={title}
                          onChange={() => {
                            if (mode !== "EX") {
                              handleToggleRule(rule);
                            }
                          }}
                          onClick={() => {
                            if (mode === "EX") {
                              handleToggleRule(rule);
                            }
                          }}
                        />
                        <span className="min-w-0 flex-1 space-y-0.5">
                          <span className="flex flex-wrap items-center gap-1.5">
                            <span className="font-medium">{title}</span>
                            {rule.grade !== undefined && rule.grade > 0 && (
                              <Badge
                                variant="secondary"
                                className="text-[11px] tabular-nums"
                              >
                                +{rule.grade}
                              </Badge>
                            )}
                            {targetLabel && (
                              <Badge variant="outline" className="text-[11px]">
                                {targetLabel}
                              </Badge>
                            )}
                          </span>
                          {description && (
                            <span className="block whitespace-pre-line text-xs text-muted-foreground">
                              {description}
                            </span>
                          )}
                        </span>
                        <span className="shrink-0 font-mono text-[11px] text-muted-foreground tabular-nums">
                          #{rule.id}
                        </span>
                      </label>
                    );
                  })}
                  {mode === "EX" && selectedModeRules.length > 0 && (
                    <p className="text-xs text-muted-foreground">
                      再次点击已选中的 EX 词条可取消选择。
                    </p>
                  )}
                  {mode === "NORMAL" &&
                    normalMaxRules !== null &&
                    selectedModeRules.length >= normalMaxRules && (
                      <p className="text-xs text-muted-foreground">
                        已达本期词条上限（{normalMaxRules} 条），取消当前勾选后可切换其他词条。
                      </p>
                    )}
                </div>
              ) : activeScoreAttack ? (
                <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                  当前期数在 {mode} 模式下没有预设词条。
                </p>
              ) : (
                <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                  选择高分挑战关卡后，此处会自动加载当前模式的全部可选词条。
                </p>
              )}

              {extraCustomRules.length > 0 && (
                <div className="space-y-1.5 pt-1">
                  <p className="text-xs text-muted-foreground">
                    其他 / 手动添加词条：
                  </p>
                  <div className="flex flex-wrap gap-1.5">
                    {extraCustomRules.map((item) => (
                      <Badge
                        key={`${item.id}-${item.index}`}
                        variant="outline"
                        className="gap-1 pr-1"
                      >
                        <span className="max-w-[200px] truncate">
                          {item.label?.trim() || `#${item.id}`}
                        </span>
                        <button
                          type="button"
                          aria-label={`移除词条 ${item.label?.trim() || item.id}`}
                          className="rounded p-0.5 hover:bg-accent"
                          onClick={() => handleRemoveRuleIndex(item.index)}
                        >
                          <X className="h-3 w-3" aria-hidden="true" />
                        </button>
                      </Badge>
                    ))}
                  </div>
                </div>
              )}
            </div>

            <div className="rounded-lg border border-border/70 bg-background/40">
              <button
                type="button"
                className="flex w-full items-center justify-between px-3 py-2.5 text-left text-xs font-medium text-muted-foreground transition-colors hover:bg-accent/50 hover:text-foreground"
                aria-expanded={showAdvanced}
                onClick={() => setShowAdvanced((prev) => !prev)}
              >
                <span>高级 / 手动覆盖</span>
                {showAdvanced ? (
                  <ChevronUp className="h-4 w-4" aria-hidden="true" />
                ) : (
                  <ChevronDown className="h-4 w-4" aria-hidden="true" />
                )}
              </button>

              {showAdvanced && (
                <div className="space-y-4 border-t border-border p-3">
                  <div className="space-y-2">
                    <Label>战斗模式</Label>
                    <div
                      className="grid grid-cols-2 gap-2"
                      role="group"
                      aria-label="战斗模式"
                    >
                      {BATTLE_MODES.map((battleMode) => (
                        <Button
                          key={battleMode}
                          type="button"
                          size="sm"
                          variant={mode === battleMode ? "default" : "outline"}
                          className={cn(
                            mode === battleMode &&
                              "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                          )}
                          onClick={() => handleQuickSwitchMode(battleMode)}
                        >
                          {battleMode}
                        </Button>
                      ))}
                    </div>
                  </div>

                  <div className="grid gap-3 sm:grid-cols-2">
                    <div className="space-y-1.5">
                      <Label htmlFor="score-attack-id">高分挑战 ID</Label>
                      <NumericInput
                        id="score-attack-id"
                        value={scoreAttackId}
                        integer
                        allowEmpty
                        min={0}
                        placeholder="留空表示不指定"
                        onChange={(value) => setScoreAttackId(value ?? null)}
                      />
                    </div>
                    <div className="space-y-1.5">
                      <Label htmlFor="enemy-label-manual">敌人标签</Label>
                      <Input
                        id="enemy-label-manual"
                        value={enemy.enemyLabel ?? ""}
                        placeholder="可手动覆盖敌人标签"
                        onChange={(event) => {
                          const enemyLabel = event.target.value;
                          const trimmedLabel = enemyLabel.trim();
                          const matched = enemyCatalog.find(
                            (item) =>
                              item.label?.trim() === trimmedLabel ||
                              getCatalogItemName(item) === trimmedLabel,
                          );
                          const rawId = matched?.id?.trim() ?? "";
                          setEnemy({
                            enemyLabel,
                            enemyId: /^\d+$/.test(rawId)
                              ? Number(rawId)
                              : undefined,
                            scoreAttackBattleLabel: undefined,
                            enemySlotIndex: undefined,
                          });
                        }}
                      />
                    </div>
                  </div>

                  <div className="space-y-1.5">
                    <Label htmlFor="stage-enemy-search">按索引搜索敌人（离线兜底）</Label>
                    <div className="relative">
                      <Search
                        className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-muted-foreground"
                        aria-hidden="true"
                      />
                      <Input
                        id="stage-enemy-search"
                        value={enemySearch}
                        placeholder="按中文名、日文名、标签或 ID 搜索"
                        className="pl-9"
                        onChange={(event) => setEnemySearch(event.target.value)}
                      />
                    </div>
                    {catalogLoading ? (
                      <p role="status" className="text-xs text-muted-foreground">
                        正在加载敌人目录…
                      </p>
                    ) : catalogError ? (
                      <p className="text-xs text-muted-foreground">
                        敌人目录加载失败，可直接手动填写标签与 ID。
                      </p>
                    ) : enemyCatalog.length > 0 ? (
                      <div className="max-h-36 space-y-1 overflow-y-auto rounded-md border border-border p-1">
                        {filteredEnemies.map((item) => (
                          <button
                            key={`${item.id ?? "enemy"}-${item.label ?? item.nameZh ?? item.nameJa}`}
                            type="button"
                            className="flex w-full items-center justify-between gap-2 rounded-sm px-2 py-1.5 text-left text-xs transition-colors hover:bg-accent"
                            onClick={() => handleSelectLegacyEnemy(item)}
                          >
                            <span className="min-w-0">
                              <span className="block truncate font-medium">
                                {getCatalogItemName(item)}
                              </span>
                              <span className="block truncate text-muted-foreground">
                                {[item.label, item.id].filter(Boolean).join(" · ")}
                              </span>
                            </span>
                          </button>
                        ))}
                      </div>
                    ) : null}
                  </div>

                  <div className="space-y-1.5">
                    <Label>手动新增词条</Label>
                    <div className="grid gap-2 sm:grid-cols-[minmax(0,120px)_minmax(0,1fr)_auto]">
                      <Input
                        aria-label="词条 ID"
                        inputMode="numeric"
                        value={customRuleId}
                        placeholder="词条 ID"
                        onChange={(event) => {
                          setCustomRuleId(event.target.value);
                          setRuleError(null);
                        }}
                      />
                      <Input
                        aria-label="词条标签"
                        value={customRuleLabel}
                        placeholder="词条标签"
                        onChange={(event) => {
                          setCustomRuleLabel(event.target.value);
                          setRuleError(null);
                        }}
                      />
                      <Button
                        type="button"
                        variant="outline"
                        onClick={handleAddCustomRule}
                      >
                        <Plus className="h-4 w-4" aria-hidden="true" />
                        新增词条
                      </Button>
                    </div>
                    {ruleError && (
                      <p role="alert" className="text-xs text-destructive">
                        {ruleError}
                      </p>
                    )}
                  </div>
                </div>
              )}
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <p className="text-xs text-muted-foreground">
              自定义木桩仅提交基础参数，所有战斗结算仍由后端完成。
            </p>
            {(!dummyDpValid ||
              !dummyHpValid ||
              !paramBorderValid ||
              !atkRateValid) && (
              <p role="alert" className="text-xs text-destructive">
                请修正无效的木桩数值；输入框失焦时会恢复为上次合法值。
              </p>
            )}
            <div className="grid gap-3 sm:grid-cols-2">
              <div className="space-y-2">
                <Label htmlFor="dummy-dp">木桩 DP</Label>
                <NumericInput
                  id="dummy-dp"
                  value={enemy.dummyDp}
                  allowEmpty
                  min={0}
                  placeholder="留空表示不指定"
                  onChange={(value) => setEnemy({ dummyDp: value })}
                  onValidityChange={setDummyDpValid}
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="dummy-hp">木桩 HP</Label>
                <NumericInput
                  id="dummy-hp"
                  value={enemy.dummyHp}
                  allowEmpty
                  min={0}
                  placeholder="留空表示不指定"
                  onChange={(value) => setEnemy({ dummyHp: value })}
                  onValidityChange={setDummyHpValid}
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="param-border">属性边界</Label>
                <NumericInput
                  id="param-border"
                  value={enemy.paramBorder}
                  integer
                  allowEmpty
                  min={0}
                  placeholder="留空表示不指定"
                  onChange={(value) => setEnemy({ paramBorder: value })}
                  onValidityChange={setParamBorderValid}
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="atk-rate">攻击倍率</Label>
                <NumericInput
                  id="atk-rate"
                  value={enemy.atkRate}
                  allowEmpty
                  min={0}
                  placeholder="留空表示不指定"
                  onChange={(value) => setEnemy({ atkRate: value })}
                  onValidityChange={setAtkRateValid}
                />
              </div>
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
