import { ChevronDown, Search, Shield, Sparkles, Swords, Target, X } from "lucide-react";
import { useEffect, useId, useMemo, useState } from "react";

import type {
  CatalogScoreAttackBattleDto,
  CatalogScoreAttackDto,
  CatalogScoreAttackEnemyDto,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select } from "@/components/ui/select";
import { cn } from "@/lib/utils";
import { formatNumber } from "./solverFormat";

const ELEMENT_LABELS: Record<string, string> = {
  fire: "火",
  ice: "冰",
  thunder: "雷",
  light: "光",
  dark: "暗",
  slash: "斩",
  stab: "突",
  strike: "打",
  nonelement: "无属性",
};

export function formatElementName(raw: string | undefined): string {
  if (!raw) {
    return "";
  }
  const key = raw.trim().toLowerCase();
  return ELEMENT_LABELS[key] ?? raw;
}

export function getScoreAttackTitle(attack: CatalogScoreAttackDto): string {
  return (
    attack.nameZh?.trim() ||
    attack.nameJa?.trim() ||
    attack.label?.trim() ||
    (attack.id !== undefined ? `#${attack.id}` : "未命名高分挑战")
  );
}

export function getBattleDisplayName(
  battle: CatalogScoreAttackBattleDto,
): string {
  if (battle.ex) {
    return "EX 战";
  }
  const diffName = battle.difficultyNameZh?.trim() || battle.difficultyNameJa?.trim();
  const level = battle.difficulty !== undefined ? `难度 ${battle.difficulty}` : "未知难度";
  return diffName ? `${level} · ${diffName}` : level;
}

export function getBossDisplayName(
  enemy: CatalogScoreAttackEnemyDto | undefined,
): string {
  if (!enemy) {
    return "未知敌人";
  }
  return enemy.nameZh?.trim() || enemy.nameJa?.trim() || enemy.label?.trim() || "未知敌人";
}

export function getEnemyWeaknesses(
  enemy: CatalogScoreAttackEnemyDto | undefined,
): Array<{ key: string; label: string; value: number }> {
  if (!enemy?.rawResistances) {
    return [];
  }
  return Object.entries(enemy.rawResistances)
    .filter(([, value]) => typeof value === "number" && value < 0)
    .map(([key, value]) => ({
      key,
      label: formatElementName(key),
      value,
    }));
}

export function getEnemyResistances(
  enemy: CatalogScoreAttackEnemyDto | undefined,
): Array<{ key: string; label: string; value: number }> {
  if (!enemy?.rawResistances) {
    return [];
  }
  return Object.entries(enemy.rawResistances)
    .filter(([, value]) => typeof value === "number" && value > 0)
    .map(([key, value]) => ({
      key,
      label: formatElementName(key),
      value,
    }));
}

export type StagePickerSelection = {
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
};

export type StagePickerDialogProps = {
  scoreAttacks: CatalogScoreAttackDto[];
  selectedScoreAttackId: number | null;
  selectedBattleLabel?: string;
  selectedEnemySlotIndex?: number;
  selectedEnemyLabel?: string;
  disabled?: boolean;
  onConfirm: (selection: StagePickerSelection) => void;
  onClear?: () => void;
};

export function StagePickerDialog({
  scoreAttacks,
  selectedScoreAttackId,
  selectedBattleLabel,
  selectedEnemySlotIndex = 0,
  selectedEnemyLabel,
  disabled = false,
  onConfirm,
  onClear,
}: StagePickerDialogProps) {
  const searchInputId = useId();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [filterExOnly, setFilterExOnly] = useState(false);
  const [draftAttackId, setDraftAttackId] = useState<number | null>(null);
  const [draftBattleLabel, setDraftBattleLabel] = useState<string>("");
  const [draftSlotIndex, setDraftSlotIndex] = useState<number>(0);

  const exCount = useMemo(
    () => scoreAttacks.filter((item) => item.hasEx).length,
    [scoreAttacks],
  );

  const currentAttack = useMemo(
    () =>
      selectedScoreAttackId !== null
        ? scoreAttacks.find((item) => item.id === selectedScoreAttackId)
        : undefined,
    [scoreAttacks, selectedScoreAttackId],
  );

  const currentBattle = useMemo(() => {
    if (!currentAttack?.battles?.length) {
      return undefined;
    }
    if (selectedBattleLabel) {
      const exact = currentAttack.battles.find(
        (b) => b.label === selectedBattleLabel,
      );
      if (exact) {
        return exact;
      }
    }
    if (selectedEnemyLabel) {
      const byEnemy = currentAttack.battles.find((b) =>
        (b.enemies ?? []).some((e) => e.label === selectedEnemyLabel),
      );
      if (byEnemy) {
        return byEnemy;
      }
    }
    return undefined;
  }, [currentAttack, selectedBattleLabel, selectedEnemyLabel]);

  const currentEnemy = useMemo(() => {
    if (!currentBattle?.enemies?.length) {
      return undefined;
    }
    return (
      currentBattle.enemies.find((e) => e.slotIndex === selectedEnemySlotIndex) ??
      currentBattle.enemies[0]
    );
  }, [currentBattle, selectedEnemySlotIndex]);

  const filteredAttacks = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    return scoreAttacks.filter((attack) => {
      if (filterExOnly && !attack.hasEx) {
        return false;
      }
      if (!keyword) {
        return true;
      }
      const weakTokens = (attack.previewWeaknesses ?? []).flatMap((w) => [
        w.toLowerCase(),
        formatElementName(w).toLowerCase(),
      ]);
      const fields = [
        attack.nameZh,
        attack.nameJa,
        attack.label,
        attack.id !== undefined ? String(attack.id) : "",
        attack.primaryBossNameZh,
        attack.primaryBossNameJa,
        ...weakTokens,
      ];
      return fields.some(
        (field) =>
          typeof field === "string" && field.toLowerCase().includes(keyword),
      );
    });
  }, [filterExOnly, query, scoreAttacks]);

  const draftAttack = useMemo(() => {
    if (draftAttackId !== null) {
      const exact = scoreAttacks.find((item) => item.id === draftAttackId);
      if (exact) {
        return exact;
      }
    }
    return filteredAttacks[0] ?? scoreAttacks[0];
  }, [draftAttackId, filteredAttacks, scoreAttacks]);

  const draftBattles = draftAttack?.battles ?? [];
  const exBattles = useMemo(
    () => draftBattles.filter((battle) => Boolean(battle.ex)),
    [draftBattles],
  );
  const normalBattles = useMemo(
    () => draftBattles.filter((battle) => !battle.ex),
    [draftBattles],
  );
  const quickNormalBattles = normalBattles.slice(0, 6);

  const draftBattle = useMemo(() => {
    if (!draftBattles.length) {
      return undefined;
    }
    if (draftBattleLabel) {
      const matched = draftBattles.find((b) => b.label === draftBattleLabel);
      if (matched) {
        return matched;
      }
    }
    return exBattles[0] ?? normalBattles[0] ?? draftBattles[0];
  }, [draftBattleLabel, draftBattles, exBattles, normalBattles]);

  const draftEnemies = draftBattle?.enemies ?? [];
  const draftEnemy = useMemo(() => {
    if (!draftEnemies.length) {
      return undefined;
    }
    return (
      draftEnemies.find((e) => e.slotIndex === draftSlotIndex) ??
      draftEnemies[0]
    );
  }, [draftEnemies, draftSlotIndex]);

  useEffect(() => {
    if (!open || draftAttack || !scoreAttacks.length) {
      return;
    }
    const first = scoreAttacks[0]!;
    setDraftAttackId(first.id ?? null);
    setDraftBattleLabel(first.battles?.[0]?.label ?? "");
    setDraftSlotIndex(0);
  }, [draftAttack, open, scoreAttacks]);

  const handleOpenChange = (nextOpen: boolean) => {
    if (nextOpen) {
      setQuery("");
      setFilterExOnly(false);
      const initialAttack = currentAttack ?? scoreAttacks[0];
      if (initialAttack) {
        const initialBattle =
          (currentAttack && currentBattle) || initialAttack.battles?.[0];
        setDraftAttackId(initialAttack.id ?? null);
        setDraftBattleLabel(initialBattle?.label ?? "");
        setDraftSlotIndex(
          currentAttack && currentBattle ? selectedEnemySlotIndex : 0,
        );
      } else {
        setDraftAttackId(null);
        setDraftBattleLabel("");
        setDraftSlotIndex(0);
      }
      setOpen(true);
      return;
    }
    setOpen(false);
  };

  const handleSelectAttack = (attack: CatalogScoreAttackDto) => {
    setDraftAttackId(attack.id ?? null);
    const defaultBattle = attack.battles?.[0];
    setDraftBattleLabel(defaultBattle?.label ?? "");
    setDraftSlotIndex(0);
  };

  const handleConfirm = () => {
    if (
      !draftAttack ||
      draftAttack.id === undefined ||
      !draftBattle ||
      !draftBattle.label ||
      !draftEnemy ||
      !draftEnemy.label
    ) {
      return;
    }
    onConfirm({
      scoreAttackId: draftAttack.id,
      battleLabel: draftBattle.label,
      difficulty: draftBattle.difficulty ?? 0,
      isEx: Boolean(draftBattle.ex),
      enemySlotIndex: draftEnemy.slotIndex ?? 0,
      enemyCount: Math.max(1, draftEnemies.length),
      enemyLabel: draftEnemy.label,
      enemyId: draftEnemy.id,
      paramBorder: draftEnemy.paramBorder,
      atkRate: draftEnemy.atkRate,
    });
    setOpen(false);
  };

  const triggerTitle = currentAttack
    ? [
        getScoreAttackTitle(currentAttack),
        currentBattle ? getBattleDisplayName(currentBattle) : null,
      ]
        .filter(Boolean)
        .join(" · ")
    : "选择高分挑战关卡";

  const triggerSubtitle = currentAttack
    ? [
        currentEnemy
          ? getBossDisplayName(currentEnemy)
          : currentAttack.primaryBossNameZh || currentAttack.primaryBossNameJa,
        currentBattle && (currentBattle.enemies?.length ?? 0) > 1
          ? `目标 ${(currentEnemy?.slotIndex ?? 0) + 1}/${currentBattle.enemies!.length}`
          : null,
        `ID ${currentAttack.id ?? "—"}`,
      ]
        .filter(Boolean)
        .join(" · ")
    : "";

  const weaknesses = getEnemyWeaknesses(draftEnemy);
  const resistances = getEnemyResistances(draftEnemy);
  const shieldElements = draftEnemy?.shieldElements ?? [];
  const absorbElements = draftEnemy?.absorbElements ?? [];

  return (
    <div className="flex gap-2 tabular-nums">
      <Button
        type="button"
        variant="outline"
        className="h-auto min-h-11 flex-1 justify-between px-3 py-2 text-left"
        aria-haspopup="dialog"
        aria-expanded={open}
        disabled={disabled || scoreAttacks.length === 0}
        onClick={() => handleOpenChange(true)}
      >
        <span className="min-w-0">
          <span
            className={cn(
              "flex items-center gap-2 truncate font-medium",
              !currentAttack && "text-muted-foreground",
            )}
          >
            <Target className="h-4 w-4 shrink-0 text-primary" aria-hidden="true" />
            <span className="truncate">{triggerTitle}</span>
            {currentBattle?.ex && (
              <Badge variant="default" className="shrink-0">
                EX
              </Badge>
            )}
          </span>
          {triggerSubtitle && (
            <span className="mt-0.5 block truncate pl-6 text-xs font-normal text-muted-foreground">
              {triggerSubtitle}
            </span>
          )}
        </span>
        <ChevronDown className="h-4 w-4 shrink-0 text-muted-foreground" />
      </Button>
      {currentAttack && onClear && (
        <Button
          type="button"
          variant="ghost"
          size="icon"
          aria-label="清空关卡选择"
          title="清空关卡选择"
          disabled={disabled}
          onClick={onClear}
        >
          <X aria-hidden="true" />
        </Button>
      )}

      <Dialog open={open} onOpenChange={handleOpenChange}>
        <DialogContent className="max-w-5xl tabular-nums">
          <DialogHeader>
            <DialogTitle>选择高分挑战关卡</DialogTitle>
            <DialogDescription>
              左侧选择期数，右侧切换 EX 战或普通难度并预览 Boss 真实数值、弱点与护盾信息。
            </DialogDescription>
          </DialogHeader>

          <div className="mt-4 space-y-4">
            <div className="flex flex-col gap-2 sm:flex-row sm:items-center">
              <div className="relative flex-1">
                <Search
                  className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                  aria-hidden="true"
                />
                <Label htmlFor={searchInputId} className="sr-only">
                  搜索高分挑战期数、Boss 或弱点
                </Label>
                <Input
                  id={searchInputId}
                  data-dialog-autofocus="true"
                  value={query}
                  onChange={(event) => setQuery(event.target.value)}
                  placeholder="搜索期数（如 108）、Boss 名称、弱点属性（如 光 / dark）或 ID"
                  className="pl-9 pr-9"
                  autoComplete="off"
                />
                {query.length > 0 && (
                  <button
                    type="button"
                    aria-label="清空搜索词"
                    onClick={() => setQuery("")}
                    className="absolute right-2.5 top-1/2 inline-flex h-6 w-6 -translate-y-1/2 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-accent hover:text-accent-foreground"
                  >
                    <X className="h-3.5 w-3.5" aria-hidden="true" />
                  </button>
                )}
              </div>
              <div className="flex shrink-0 items-center gap-1.5" role="group" aria-label="筛选 EX 期数">
                <Button
                  type="button"
                  size="sm"
                  variant={!filterExOnly ? "default" : "outline"}
                  className={cn(
                    !filterExOnly &&
                      "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                  )}
                  onClick={() => setFilterExOnly(false)}
                >
                  全部 ({scoreAttacks.length})
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant={filterExOnly ? "default" : "outline"}
                  className={cn(
                    filterExOnly &&
                      "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                  )}
                  onClick={() => setFilterExOnly(true)}
                >
                  <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                  仅含 EX ({exCount})
                </Button>
              </div>
            </div>

            <div className="grid gap-4 md:grid-cols-[minmax(0,2fr)_minmax(0,3fr)]">
              <div
                role="listbox"
                aria-label="高分挑战期数列表"
                className="max-h-[54vh] space-y-1.5 overflow-y-auto rounded-xl border border-border/70 bg-muted/20 p-2 shadow-inner"
              >
                {filteredAttacks.length === 0 ? (
                  <p className="px-3 py-10 text-center text-sm text-muted-foreground">
                    没有找到匹配的高分挑战期数。
                  </p>
                ) : (
                  filteredAttacks.map((attack) => {
                    const isDraftSelected = draftAttack?.id === attack.id;
                    const isStoreSelected = selectedScoreAttackId === attack.id;
                    const bossName =
                      attack.primaryBossNameZh?.trim() ||
                      attack.primaryBossNameJa?.trim() ||
                      "—";
                    const previewWeak = attack.previewWeaknesses ?? [];
                    const visibleWeak = previewWeak.slice(0, 4);
                    const overflowWeak = Math.max(0, previewWeak.length - visibleWeak.length);

                    return (
                      <button
                        key={attack.id ?? attack.label}
                        type="button"
                        role="option"
                        aria-selected={isDraftSelected}
                        onClick={() => handleSelectAttack(attack)}
                        className={cn(
                          "flex w-full flex-col gap-1.5 rounded-lg border px-3 py-2.5 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background",
                          isDraftSelected
                            ? "border-primary bg-primary/10 shadow-sm ring-2 ring-primary/20"
                            : "border-border/70 bg-background/60 hover:border-primary/35 hover:bg-accent/60",
                        )}
                      >
                        <div className="flex items-start justify-between gap-2">
                          <span className="min-w-0 truncate text-sm font-semibold">
                            {getScoreAttackTitle(attack)}
                          </span>
                          <span className="flex shrink-0 items-center gap-1">
                            {isStoreSelected && (
                              <Badge variant="success">当前</Badge>
                            )}
                            {attack.hasEx && (
                              <Badge variant="default">EX</Badge>
                            )}
                          </span>
                        </div>
                        <p className="truncate text-xs text-muted-foreground">
                          {bossName}
                        </p>
                        {visibleWeak.length > 0 && (
                          <div className="flex flex-wrap items-center gap-1">
                            {visibleWeak.map((el) => (
                              <Badge
                                key={el}
                                variant="secondary"
                                className="px-1.5 py-0 text-[10px]"
                              >
                                弱·{formatElementName(el)}
                              </Badge>
                            ))}
                            {overflowWeak > 0 && (
                              <Badge
                                variant="outline"
                                className="px-1.5 py-0 text-[10px]"
                              >
                                +{overflowWeak}
                              </Badge>
                            )}
                          </div>
                        )}
                      </button>
                    );
                  })
                )}
              </div>

              <div className="max-h-[54vh] space-y-4 overflow-y-auto rounded-xl border border-border/70 bg-background/60 p-4">
                {draftAttack ? (
                  <>
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div className="min-w-0">
                        <h3 className="truncate text-base font-semibold">
                          {getScoreAttackTitle(draftAttack)}
                        </h3>
                        <p className="mt-0.5 font-mono text-xs text-muted-foreground">
                          ID {draftAttack.id ?? "—"} · {draftBattles.length} 个场次
                        </p>
                      </div>
                      <div className="flex flex-wrap items-center gap-1.5">
                        {draftAttack.hasEx && (
                          <Badge variant="default">含 EX 战</Badge>
                        )}
                        {(draftAttack.maxRules ?? 0) > 0 && (
                          <Badge variant="outline">
                            常规限选 {draftAttack.maxRules} 条
                          </Badge>
                        )}
                      </div>
                    </div>

                    {exBattles.length > 0 && (
                      <div className="space-y-2">
                        <Label>EX 高难模式</Label>
                        <div className="grid gap-2 sm:grid-cols-2">
                          {exBattles.map((battle) => {
                            const selected = draftBattle?.label === battle.label;
                            return (
                              <Button
                                key={battle.label}
                                type="button"
                                variant={selected ? "default" : "outline"}
                                className={cn(
                                  "justify-between",
                                  selected &&
                                    "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                                )}
                                onClick={() => {
                                  setDraftBattleLabel(battle.label ?? "");
                                  setDraftSlotIndex(0);
                                }}
                              >
                                <span className="flex items-center gap-1.5">
                                  <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                                  {getBattleDisplayName(battle)}
                                </span>
                                <span className="text-[11px] opacity-80">5阶OD</span>
                              </Button>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {normalBattles.length > 0 && (
                      <div className="space-y-2">
                        <Label>普通难度</Label>
                        <div className="flex flex-wrap gap-1.5">
                          {quickNormalBattles.map((battle) => {
                            const selected = draftBattle?.label === battle.label;
                            return (
                              <Button
                                key={battle.label}
                                type="button"
                                size="sm"
                                variant={selected ? "default" : "outline"}
                                className={cn(
                                  selected &&
                                    "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                                )}
                                onClick={() => {
                                  setDraftBattleLabel(battle.label ?? "");
                                  setDraftSlotIndex(0);
                                }}
                              >
                                难度 {battle.difficulty ?? "—"}
                              </Button>
                            );
                          })}
                        </div>
                        {normalBattles.length > quickNormalBattles.length && (
                          <Select
                            aria-label="选择全部普通难度"
                            className="tabular-nums"
                            value={
                              draftBattle && !draftBattle.ex
                                ? (draftBattle.label ?? "")
                                : ""
                            }
                            onChange={(event) => {
                              if (event.target.value) {
                                setDraftBattleLabel(event.target.value);
                                setDraftSlotIndex(0);
                              }
                            }}
                          >
                            <option value="" disabled>
                              跳转到其他难度（共 {normalBattles.length} 档）…
                            </option>
                            {normalBattles.map((battle) => (
                              <option key={battle.label} value={battle.label ?? ""}>
                                {getBattleDisplayName(battle)}
                              </option>
                            ))}
                          </Select>
                        )}
                      </div>
                    )}

                    {draftEnemies.length > 1 && (
                      <div className="space-y-2">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <Label>模拟目标（多敌场次）</Label>
                          <Badge variant="warning">
                            已同步打分 targets = {draftEnemies.length}
                          </Badge>
                        </div>
                        <div className="grid gap-2 sm:grid-cols-2">
                          {draftEnemies.map((enemy) => {
                            const slot = enemy.slotIndex ?? 0;
                            const selected = (draftEnemy?.slotIndex ?? 0) === slot;
                            return (
                              <Button
                                key={`${slot}-${enemy.label}`}
                                type="button"
                                size="sm"
                                variant={selected ? "default" : "outline"}
                                className={cn(
                                  "justify-start truncate",
                                  selected &&
                                    "ring-2 ring-primary/30 ring-offset-2 ring-offset-background",
                                )}
                                onClick={() => setDraftSlotIndex(slot)}
                              >
                                <Swords className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                                <span className="truncate">
                                  目标 {slot + 1}：{getBossDisplayName(enemy)}
                                </span>
                              </Button>
                            );
                          })}
                        </div>
                        <p className="text-xs text-muted-foreground">
                          当前模拟器为单目标，确认后会以选中目标的真实 DP / HP / 弱点进行计算，并自动将打分目标数设为 {draftEnemies.length}。
                        </p>
                      </div>
                    )}

                    {draftEnemy && (
                      <div className="space-y-3 rounded-xl border border-border/70 bg-muted/30 p-3.5 shadow-sm">
                        <div className="flex flex-wrap items-start justify-between gap-2">
                          <div className="min-w-0">
                            <p className="truncate text-sm font-semibold">
                              {getBossDisplayName(draftEnemy)}
                            </p>
                            {draftEnemy.nameJa &&
                              draftEnemy.nameJa !== draftEnemy.nameZh && (
                                <p className="truncate text-xs text-muted-foreground">
                                  {draftEnemy.nameJa}
                                </p>
                              )}
                          </div>
                          <Badge
                            variant="outline"
                            className="font-mono text-[11px] tabular-nums"
                          >
                            #{draftEnemy.id ?? "—"}
                          </Badge>
                        </div>

                        <dl className="grid grid-cols-2 gap-2 text-xs sm:grid-cols-4">
                          <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                            <dt className="text-muted-foreground">DP</dt>
                            <dd className="mt-0.5 font-mono font-semibold">
                              {formatNumber(draftEnemy.dp, 0)}
                              {(draftEnemy.dpBarCount ?? 0) > 1
                                ? ` (${draftEnemy.dpBarCount}条)`
                                : ""}
                            </dd>
                          </div>
                          <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                            <dt className="text-muted-foreground">HP</dt>
                            <dd className="mt-0.5 font-mono font-semibold">
                              {formatNumber(draftEnemy.hp, 0)}
                              {(draftEnemy.hpBarCount ?? 0) > 1
                                ? ` (${draftEnemy.hpBarCount}条)`
                                : ""}
                            </dd>
                          </div>
                          <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                            <dt className="text-muted-foreground">属性边界</dt>
                            <dd className="mt-0.5 font-mono font-semibold">
                              {draftEnemy.paramBorder ?? "—"}
                            </dd>
                          </div>
                          <div className="rounded-md border border-border/60 bg-background/70 px-2.5 py-2 tabular-nums">
                            <dt className="text-muted-foreground">攻击倍率</dt>
                            <dd className="mt-0.5 font-mono font-semibold">
                              {draftEnemy.atkRate !== undefined
                                ? formatNumber(draftEnemy.atkRate, 2)
                                : "—"}
                            </dd>
                          </div>
                        </dl>

                        {(draftBattle?.turnLimit ?? 0) > 0 && (
                          <p className="text-xs text-muted-foreground">
                            场次回合上限：{draftBattle?.turnLimit} 回合
                          </p>
                        )}

                        <div className="flex flex-wrap gap-1.5">
                          {weaknesses.map((w) => (
                            <Badge
                              key={w.key}
                              variant="success"
                              className="tabular-nums"
                            >
                              弱 {w.label} +{Math.abs(w.value)}%
                            </Badge>
                          ))}
                          {resistances.map((r) => (
                            <Badge
                              key={r.key}
                              variant="secondary"
                              className="tabular-nums"
                            >
                              耐 {r.label} -{r.value}%
                            </Badge>
                          ))}
                          {absorbElements.map((el) => (
                            <Badge key={el} variant="destructive">
                              吸收 {formatElementName(el)}
                            </Badge>
                          ))}
                          {shieldElements.length > 0 && (
                            <Badge
                              variant="warning"
                              className="gap-1 tabular-nums"
                            >
                              <Shield className="h-3 w-3" aria-hidden="true" />
                              属性盾：{shieldElements.map(formatElementName).join("/")}
                              {draftEnemy.shieldDefUpRate
                                ? ` · 防御+${Math.round(draftEnemy.shieldDefUpRate * 100)}%`
                                : ""}
                            </Badge>
                          )}
                          {weaknesses.length === 0 &&
                            resistances.length === 0 &&
                            absorbElements.length === 0 &&
                            shieldElements.length === 0 && (
                              <span className="text-xs text-muted-foreground">
                                无特殊弱点、耐性或属性盾
                              </span>
                            )}
                        </div>
                      </div>
                    )}
                  </>
                ) : (
                  <p className="py-12 text-center text-sm text-muted-foreground">
                    暂无可选高分挑战数据。
                  </p>
                )}
              </div>
            </div>
          </div>

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => setOpen(false)}
            >
              取消
            </Button>
            <Button
              type="button"
              disabled={!draftAttack || !draftBattle || !draftEnemy}
              onClick={handleConfirm}
            >
              确认选择关卡
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
