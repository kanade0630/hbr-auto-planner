import { Plus, Search, Swords, Target } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type { ChangeEvent } from "react";

import type { BattleMode, CatalogIndexItem } from "@/api/client";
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

type EnemyCatalogItem = CatalogIndexItem & {
  hp?: unknown;
  dp?: unknown;
  bars?: unknown;
  resistances?: unknown;
};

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
      className={className}
      onChange={handleChange}
      onBlur={handleBlur}
    />
  );
}

function formatExtraValue(value: unknown): string | null {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value === "number") {
    return Number.isFinite(value) ? formatNumber(value, 2) : null;
  }
  if (typeof value === "string") {
    return value.trim() || null;
  }
  if (typeof value === "boolean") {
    return value ? "是" : "否";
  }
  if (Array.isArray(value)) {
    const items = value
      .map((entry) => formatExtraValue(entry))
      .filter((entry): entry is string => entry !== null);
    return items.length > 0 ? items.join(" / ") : null;
  }
  if (typeof value === "object") {
    const entries = Object.entries(value as Record<string, unknown>)
      .map(([key, entryValue]) => {
        const formatted = formatExtraValue(entryValue);
        return formatted === null ? null : `${key}: ${formatted}`;
      })
      .filter((entry): entry is string => entry !== null);
    return entries.length > 0 ? entries.join(" · ") : null;
  }
  return null;
}

const BATTLE_MODES: readonly BattleMode[] = ["NORMAL", "EX"];

export type StageConfigCardProps = {
  enemies?: CatalogIndexItem[];
  catalogLoading?: boolean;
  catalogError?: boolean;
};

export function StageConfigCard({
  enemies,
  catalogLoading = false,
  catalogError = false,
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
  const setEnemy = usePlannerStore((state) => state.setEnemy);

  const [enemySearch, setEnemySearch] = useState("");
  const [customRuleId, setCustomRuleId] = useState("");
  const [customRuleLabel, setCustomRuleLabel] = useState("");
  const [ruleError, setRuleError] = useState<string | null>(null);
  const [dummyDpValid, setDummyDpValid] = useState(true);
  const [dummyHpValid, setDummyHpValid] = useState(true);
  const [paramBorderValid, setParamBorderValid] = useState(true);
  const [atkRateValid, setAtkRateValid] = useState(true);

  const enemyCatalog = useMemo(
    () => (enemies ?? []) as EnemyCatalogItem[],
    [enemies],
  );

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

  const selectedEnemy = useMemo(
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

  const isEnemySelected = (item: EnemyCatalogItem): boolean => {
    if (item.label !== undefined && item.label === enemy.enemyLabel) {
      return true;
    }
    if (getCatalogItemName(item) === enemy.enemyLabel) {
      return true;
    }
    const itemId = item.id?.trim() ?? "";
    if (!/^\d+$/.test(itemId)) {
      return false;
    }
    if (enemy.enemyId !== undefined) {
      return Number(itemId) === enemy.enemyId;
    }
    return enemy.enemyLabel?.trim() === getCatalogItemName(item);
  };

  useEffect(() => {
    if (stageMode !== "score-attack" || !selectedEnemy) {
      return;
    }
    const rawId = selectedEnemy.id?.trim() ?? "";
    if (!/^\d+$/.test(rawId) && enemy.enemyId !== undefined) {
      setEnemy({ enemyId: undefined });
    }
  }, [enemy.enemyId, selectedEnemy, setEnemy, stageMode]);

  const handleSelectEnemy = (item: EnemyCatalogItem) => {
    const enemyLabel = item.label?.trim() || getCatalogItemName(item);
    const rawId = item.id?.trim() ?? "";
    const enemyId = /^\d+$/.test(rawId) ? Number(rawId) : undefined;
    setEnemy({
      enemyLabel,
      enemyId,
    });
    setEnemySearch(getCatalogItemName(item));
  };

  const handleRemoveRule = (index: number) => {
    const nextIds = ruleIds.filter((_, itemIndex) => itemIndex !== index);
    const nextLabels = ruleLabels.filter(
      (_, itemIndex) => itemIndex !== index,
    );
    setScoreAttack(scoreAttackId, nextIds, nextLabels);
  };

  const handleAddRule = () => {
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

  const extraEntries = selectedEnemy
    ? [
        { label: "HP", value: formatExtraValue(selectedEnemy.hp) },
        { label: "DP", value: formatExtraValue(selectedEnemy.dp) },
        { label: "条数", value: formatExtraValue(selectedEnemy.bars) },
        {
          label: "耐性",
          value: formatExtraValue(selectedEnemy.resistances),
        },
      ]
    : [];
  const hasMissingDetail =
    extraEntries.length === 0 ||
    extraEntries.some((entry) => entry.value === null);

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <Swords className="h-4 w-4" aria-hidden="true" />
          关卡配置
        </CardTitle>
        <CardDescription>
          选择高分挑战关卡或自定义木桩；详细敌人数值由后端载入。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <div className="grid gap-2 sm:grid-cols-2" role="group" aria-label="关卡模式">
          <Button
            type="button"
            variant={stageMode === "score-attack" ? "default" : "outline"}
            onClick={() => {
              if (stageMode !== "score-attack") {
                setEnemy({ enemyLabel: "", enemyId: undefined });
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
            onClick={() => {
              if (stageMode !== "custom-dummy") {
                setEnemy({ enemyLabel: "", enemyId: undefined });
              }
              setStageMode("custom-dummy");
            }}
          >
            <Swords className="h-4 w-4" aria-hidden="true" />
            自定义木桩
          </Button>
        </div>

        {stageMode === "score-attack" ? (
          <div className="space-y-5">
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
                    variant={mode === battleMode ? "default" : "outline"}
                    onClick={() => setMode(battleMode)}
                  >
                    {battleMode}
                  </Button>
                ))}
              </div>
            </div>

            <div className="space-y-2">
              <Label htmlFor="stage-enemy-search">搜索敌人</Label>
              <div className="relative">
                <Search
                  className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-muted-foreground"
                  aria-hidden="true"
                />
                <Input
                  id="stage-enemy-search"
                  value={enemySearch}
                  placeholder="按中文名、日文名、标签、ID 或分类搜索"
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
                  敌人目录加载失败或后端离线，仍可直接手动填写关卡信息。
                </p>
              ) : null}
              {enemyCatalog.length > 0 ? (
                <div className="max-h-48 space-y-1 overflow-y-auto rounded-md border border-border p-1">
                  {filteredEnemies.length > 0 ? (
                    filteredEnemies.map((item) => {
                      const isSelected = isEnemySelected(item);
                      return (
                        <button
                          key={`${item.id ?? "enemy"}-${item.label ?? item.nameZh ?? item.nameJa}`}
                          type="button"
                          className={cn(
                            "flex w-full items-center justify-between gap-2 rounded-sm px-2 py-1.5 text-left text-xs transition-colors hover:bg-accent",
                            isSelected && "bg-accent text-accent-foreground",
                          )}
                          onClick={() => handleSelectEnemy(item)}
                        >
                          <span className="min-w-0">
                            <span className="block truncate font-medium">
                              {getCatalogItemName(item)}
                            </span>
                            <span className="block truncate text-muted-foreground">
                              {[item.label, item.id, item.category]
                                .filter(Boolean)
                                .join(" · ") || "无附加信息"}
                            </span>
                          </span>
                          {isSelected && (
                            <span className="shrink-0 rounded-md bg-secondary px-1.5 py-0.5 text-[11px] font-medium text-secondary-foreground">
                              已选
                            </span>
                          )}
                        </button>
                      );
                    })
                  ) : (
                    <p className="px-2 py-3 text-xs text-muted-foreground">
                      未找到匹配敌人，可直接手动填写关卡信息。
                    </p>
                  )}
                </div>
              ) : !catalogLoading && !catalogError ? (
                <p className="text-xs text-muted-foreground">
                  目录暂无敌人数据，可直接手动填写关卡信息。
                </p>
              ) : null}
            </div>

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="space-y-2">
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
              <div className="space-y-2">
                <Label htmlFor="enemy-label-manual">敌人标签</Label>
                <Input
                  id="enemy-label-manual"
                  value={enemy.enemyLabel ?? ""}
                  placeholder="可从上方目录选择，也可手动填写"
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
                      enemyId: /^\d+$/.test(rawId) ? Number(rawId) : undefined,
                    });
                  }}
                />
              </div>
            </div>

            <div className="rounded-lg border border-border bg-muted/30 p-4">
              {selectedEnemy ? (
                <div className="space-y-3">
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div>
                      <p className="text-sm font-semibold">
                        {getCatalogItemName(selectedEnemy)}
                      </p>
                      <p className="mt-1 text-xs text-muted-foreground">
                        已从目录选择
                      </p>
                    </div>
                    <Badge variant="success">已选择</Badge>
                  </div>
                  <dl className="grid gap-2 text-xs sm:grid-cols-2">
                    <div className="rounded-md bg-background/70 px-3 py-2">
                      <dt className="text-muted-foreground">名称</dt>
                      <dd className="mt-1 break-all font-medium">
                        {getCatalogItemName(selectedEnemy)}
                      </dd>
                    </div>
                    <div className="rounded-md bg-background/70 px-3 py-2">
                      <dt className="text-muted-foreground">标签</dt>
                      <dd className="mt-1 break-all font-mono">
                        {selectedEnemy.label?.trim() || "—"}
                      </dd>
                    </div>
                    <div className="rounded-md bg-background/70 px-3 py-2">
                      <dt className="text-muted-foreground">ID</dt>
                      <dd className="mt-1 break-all font-mono">
                        {selectedEnemy.id?.trim() || "—"}
                      </dd>
                    </div>
                    <div className="rounded-md bg-background/70 px-3 py-2">
                      <dt className="text-muted-foreground">分类</dt>
                      <dd className="mt-1 break-all">
                        {selectedEnemy.category?.trim() || "—"}
                      </dd>
                    </div>
                  </dl>
                  {extraEntries.some((entry) => entry.value !== null) && (
                    <dl className="grid gap-2 text-xs sm:grid-cols-2">
                      {extraEntries.map((entry) => (
                        <div
                          key={entry.label}
                          className="flex items-center justify-between gap-2 rounded-md border border-border/70 px-3 py-2"
                        >
                          <dt className="text-muted-foreground">{entry.label}</dt>
                          <dd className="text-right font-mono">
                            {entry.value ?? "—"}
                          </dd>
                        </div>
                      ))}
                    </dl>
                  )}
                  {hasMissingDetail && (
                    <p className="text-xs text-muted-foreground">
                      详细 DP / HP / 耐性由后端载入
                    </p>
                  )}
                </div>
              ) : enemy.enemyLabel?.trim() || enemy.enemyId !== undefined ? (
                <div className="space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="text-sm font-semibold">
                      {enemy.enemyLabel?.trim() || "手动敌人"}
                    </p>
                    <Badge variant="outline">手动输入</Badge>
                  </div>
                  <dl className="grid gap-2 text-xs sm:grid-cols-2">
                    <div>
                      <dt className="text-muted-foreground">标签</dt>
                      <dd className="mt-1 font-mono">
                        {enemy.enemyLabel?.trim() || "—"}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">ID</dt>
                      <dd className="mt-1 font-mono">
                        {enemy.enemyId ?? "—"}
                      </dd>
                    </div>
                    <div>
                      <dt className="text-muted-foreground">分类</dt>
                      <dd className="mt-1">—</dd>
                    </div>
                  </dl>
                  <p className="text-xs text-muted-foreground">
                    详细 DP / HP / 耐性由后端载入
                  </p>
                </div>
              ) : (
                <p className="text-xs text-muted-foreground">
                  尚未选择敌人。请从目录搜索选择，或直接手动填写敌人标签与关卡 ID。
                </p>
              )}
            </div>

            <div className="space-y-3">
              <div className="flex items-center justify-between gap-2">
                <Label>挑战词条</Label>
                <Badge variant="outline">已选 {ruleIds.length} 项</Badge>
              </div>
              {ruleIds.length > 0 ? (
                <div className="space-y-2">
                  {ruleIds.map((ruleId, index) => (
                    <label
                      key={`${ruleId}-${index}`}
                      className="flex cursor-pointer items-center gap-3 rounded-md border border-border px-3 py-2 text-sm"
                    >
                      <input
                        type="checkbox"
                        className="h-4 w-4 accent-primary"
                        checked
                        aria-label={`取消词条 ${ruleLabels[index]?.trim() || ruleId}`}
                        onChange={() => handleRemoveRule(index)}
                      />
                      <span className="min-w-0 flex-1 truncate">
                        {ruleLabels[index]?.trim() || "未命名词条"}
                      </span>
                      <span className="font-mono text-xs text-muted-foreground">
                        #{ruleId}
                      </span>
                    </label>
                  ))}
                </div>
              ) : (
                <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                  暂未选择词条，可在下方新增自定义词条。
                </p>
              )}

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
                <Button type="button" variant="outline" onClick={handleAddRule}>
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
