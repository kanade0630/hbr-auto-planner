import { AlertTriangle, RotateCcw, Sparkles } from "lucide-react";
import { useEffect, useState } from "react";

import type {
  CatalogGrowthResponse,
  CatalogIndexResponse,
  CatalogTeamGroupDto,
  MemberStatResponse,
  PartyMemberRequest,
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
import { Select } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { cn } from "@/lib/utils";

import { GrowthLoadoutSection } from "./GrowthLoadoutSection";
import { SkillSelector } from "./SkillSelector";
import { StyleCombobox } from "./StyleCombobox";
import {
  RESOURCE_STAT_ROWS,
  SIX_STAT_ROWS,
  STAT_ROWS,
  formatStatValue,
  getMissingManualStatLabels,
  isMemberConfigured,
  type ManualStatKey,
} from "./types";

export type EquipAndStatsPanelProps = {
  slotIndex: number;
  member: PartyMemberRequest;
  memberStat?: MemberStatResponse;
  catalog?: CatalogIndexResponse;
  growthCatalog?: CatalogGrowthResponse;
  growthLoading?: boolean;
  growthError?: string | null;
  teams?: CatalogTeamGroupDto[];
  isCalculating: boolean;
  onStyleChange: (styleId: number | undefined) => void;
  onUpdate: (patch: Partial<PartyMemberRequest>) => void;
  onClearSlot: () => void;
  onClose?: () => void;
};

function isCompleteNumericText(rawValue: string): boolean {
  const trimmed = rawValue.trim();
  if (!trimmed || trimmed === "-" || trimmed.endsWith(".")) {
    return false;
  }
  return Number.isFinite(Number(trimmed));
}

type ManualStatInputProps = {
  id: string;
  label: string;
  value: number | undefined;
  onChange: (value: number | undefined) => void;
};

function ManualStatInput({
  id,
  label,
  value,
  onChange,
}: ManualStatInputProps) {
  const [draft, setDraft] = useState(
    value !== undefined ? String(value) : "",
  );

  useEffect(() => {
    setDraft(value !== undefined ? String(value) : "");
  }, [value]);

  const trimmed = draft.trim();
  const parsedDraft = trimmed === "" ? undefined : Number(trimmed);
  const isNegative =
    (typeof parsedDraft === "number" &&
      Number.isFinite(parsedDraft) &&
      parsedDraft < 0) ||
    (typeof value === "number" && Number.isFinite(value) && value < 0);
  const isInvalidSyntax =
    trimmed !== "" &&
    trimmed !== "-" &&
    !Number.isFinite(parsedDraft);
  const hasError = isNegative || isInvalidSyntax;

  return (
    <div className="space-y-1.5">
      <Label htmlFor={id} className="text-xs">
        {label}
      </Label>
      <Input
        id={id}
        type="number"
        inputMode="decimal"
        min={0}
        step="any"
        value={draft}
        placeholder="必填"
        aria-invalid={hasError}
        onChange={(event) => {
          const rawValue = event.target.value;
          setDraft(rawValue);
          if (rawValue.trim() === "") {
            onChange(undefined);
            return;
          }
          if (!isCompleteNumericText(rawValue)) {
            return;
          }
          onChange(Number(rawValue));
        }}
        onBlur={() =>
          setDraft(value !== undefined ? String(value) : "")
        }
        className={cn(
          "h-9 font-mono tabular-nums",
          hasError && "border-destructive focus-visible:ring-destructive",
        )}
      />
      {isNegative && (
        <p className="text-[11px] text-destructive dark:text-red-300">
          不能为负数
        </p>
      )}
      {isInvalidSyntax && (
        <p className="text-[11px] text-destructive dark:text-red-300">
          请输入有效数字
        </p>
      )}
    </div>
  );
}

type NumericInputProps = {
  id: string;
  label: string;
  value: number | undefined;
  min?: number;
  max?: number;
  step?: number;
  integer?: boolean;
  disabled?: boolean;
  className?: string;
  onChange: (value: number | undefined) => void;
};

function NumericInput({
  id,
  label,
  value,
  min,
  max,
  step = 1,
  integer = true,
  disabled = false,
  className,
  onChange,
}: NumericInputProps) {
  const [draft, setDraft] = useState(
    value !== undefined ? String(value) : "",
  );

  useEffect(() => {
    setDraft(value !== undefined ? String(value) : "");
  }, [value]);

  return (
    <div className={cn("space-y-1.5", className)}>
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        type="number"
        inputMode={integer ? "numeric" : "decimal"}
        min={min}
        max={max}
        step={step}
        disabled={disabled}
        value={draft}
        onChange={(event) => {
          const rawValue = event.target.value;
          setDraft(rawValue);
          if (rawValue.trim() === "") {
            if (min === undefined && max === undefined) {
              onChange(undefined);
            }
            return;
          }
          const parsed = Number(rawValue);
          if (
            !Number.isFinite(parsed) ||
            (integer && !Number.isInteger(parsed))
          ) {
            return;
          }
          if (min !== undefined && parsed < min) {
            return;
          }
          if (max !== undefined && parsed > max) {
            return;
          }
          onChange(parsed);
        }}
        onBlur={() => setDraft(value !== undefined ? String(value) : "")}
        className="font-mono tabular-nums"
      />
    </div>
  );
}

const OD_EARRING_PRESETS = [0, 10, 12, 15] as const;

export function EquipAndStatsPanel({
  slotIndex,
  member,
  memberStat,
  catalog,
  growthCatalog,
  growthLoading = false,
  growthError = null,
  teams,
  isCalculating,
  onStyleChange,
  onUpdate,
  onClearSlot,
  onClose,
}: EquipAndStatsPanelProps) {
  const isConfigured = isMemberConfigured(member);
  const missingStatLabels = isConfigured
    ? getMissingManualStatLabels(member)
    : [];
  const hasAnyStat = STAT_ROWS.some((row) => member[row.key] !== undefined);
  const limitBreak = member.limitBreak ?? 0;
  const hpEarringEnabled = member.hpEarring ?? false;
  const odEarringPercent = member.odEarringPercent ?? 0;
  const [odDraft, setOdDraft] = useState(String(odEarringPercent));

  useEffect(() => {
    setOdDraft(String(odEarringPercent));
  }, [odEarringPercent]);

  const odTrimmed = odDraft.trim();
  const parsedOdDraft = odTrimmed === "" ? 0 : Number(odTrimmed);
  const isOdInvalid =
    (odTrimmed !== "" &&
      odTrimmed !== "-" &&
      (!Number.isFinite(parsedOdDraft) || parsedOdDraft < 0)) ||
    (odTrimmed === "-" ? true : false) ||
    odEarringPercent < 0;

  const biases = memberStat?.biases;
  const biasEntries = [
    ["HP 偏向", biases?.hpBias],
    ["DP 偏向", biases?.dpBias],
    ["知偏向", biases?.intBias],
    ["运偏向", biases?.luckBias],
    ["体偏向", biases?.vitBias],
    ["精偏向", biases?.sprBias],
  ] as const;
  const visibleBiasEntries = biasEntries.filter(
    (entry): entry is (typeof biasEntries)[number] & { 1: number } =>
      typeof entry[1] === "number" && Number.isFinite(entry[1]),
  );

  const handleManualStatChange = (
    key: ManualStatKey,
    value: number | undefined,
  ) => {
    onUpdate({ [key]: value } as Partial<PartyMemberRequest>);
  };

  const handleHpEarringChange = (checked: boolean) => {
    if (checked) {
      const currentHitCount = member.hitCount ?? 0;
      onUpdate({
        hpEarring: true,
        hitCount: currentHitCount >= 1 ? currentHitCount : 1,
      });
      return;
    }
    onUpdate({ hpEarring: false, hitCount: 0 });
  };

  return (
    <Card id="team-workbench-editor" className="overflow-hidden shadow-panel">
      <CardHeader className="gap-3 border-b border-border/80 pb-4 dark:border-[var(--border-glass)] sm:flex-row sm:items-start sm:justify-between">
        <div className="space-y-2">
          <CardTitle className="flex items-center gap-2.5 tabular-nums">
            <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-primary/10 text-primary ring-1 ring-primary/20">
              <Sparkles className="h-4 w-4" aria-hidden="true" />
            </span>
            槽位 {slotIndex + 1} · 风格与最终面板
          </CardTitle>
          <CardDescription>
            选择风格后，手动填写不含局内 BUFF（如士气等）的最终六维与 DP/HP。
          </CardDescription>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {isCalculating && (
            <Badge variant="secondary" className="tabular-nums">
              同步中…
            </Badge>
          )}
          {onClose && (
            <Button type="button" variant="outline" size="sm" onClick={onClose}>
              收起
            </Button>
          )}
        </div>
      </CardHeader>

      <CardContent className="space-y-4 p-5 pt-4">
        <section className="space-y-3 rounded-xl border border-border/80 bg-muted/15 p-4 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold">风格与基础机制</h4>
              <p className="text-xs text-muted-foreground">
                切换风格会清空角色标识、已选技能、共鸣/潜能/精通与已填最终面板。
              </p>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="text-muted-foreground hover:text-destructive dark:hover:text-red-300"
              disabled={!isConfigured && !hasAnyStat}
              onClick={onClearSlot}
            >
              <RotateCcw aria-hidden="true" />
              清空槽位
            </Button>
          </div>
          <div className="grid gap-3 md:grid-cols-[minmax(0,1fr)_140px_140px] md:items-end">
            <div className="space-y-1.5">
              <Label>选择风格</Label>
              <StyleCombobox
                styles={catalog?.styles ?? []}
                teams={teams}
                value={member.styleId}
                onChange={onStyleChange}
              />
            </div>
            <div className="space-y-1.5">
              <Label htmlFor={`slot-${slotIndex}-limit-break`}>突破等级</Label>
              <Select
                id={`slot-${slotIndex}-limit-break`}
                value={limitBreak}
                className="tabular-nums"
                onChange={(event) =>
                  onUpdate({ limitBreak: Number(event.target.value) })
                }
              >
                {[0, 1, 2, 3, 4].map((value) => (
                  <option key={value} value={value}>
                    LB{value}
                  </option>
                ))}
              </Select>
            </div>
            <NumericInput
              id={`slot-${slotIndex}-skill-level`}
              label="技能等级"
              value={member.skillLevel ?? 10}
              min={1}
              max={20}
              onChange={(value) => onUpdate({ skillLevel: value })}
            />
          </div>
        </section>

        <section className="space-y-3 rounded-xl border border-border/80 bg-muted/15 p-4 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
          <div>
            <h4 className="text-sm font-semibold">最终面板（不含局内 BUFF）</h4>
            <p className="text-xs text-muted-foreground">
              直接录入角色界面最终六维与 DP/HP，不含士气等局内增益；全部 8 项须为大于等于 0 的数字。
            </p>
          </div>

          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
            {SIX_STAT_ROWS.map((row) => (
              <ManualStatInput
                key={row.key}
                id={`slot-${slotIndex}-stat-${row.key}`}
                label={row.label}
                value={member[row.key]}
                onChange={(value) => handleManualStatChange(row.key, value)}
              />
            ))}
          </div>

          <div className="grid grid-cols-2 gap-3">
            {RESOURCE_STAT_ROWS.map((row) => (
              <ManualStatInput
                key={row.key}
                id={`slot-${slotIndex}-stat-${row.key}`}
                label={row.label}
                value={member[row.key]}
                onChange={(value) => handleManualStatChange(row.key, value)}
              />
            ))}
          </div>

          {isConfigured && missingStatLabels.length > 0 && (
            <div className="flex items-start gap-2 rounded-lg border border-warning/60 bg-warning/15 px-3 py-2.5 text-xs text-amber-900 dark:border-warning/50 dark:bg-warning/10 dark:text-amber-200">
              <AlertTriangle
                className="mt-0.5 h-3.5 w-3.5 shrink-0"
                aria-hidden="true"
              />
              <span>
                待填写或修正以下面板项：{missingStatLabels.join("、")}
              </span>
            </div>
          )}

          {visibleBiasEntries.length > 0 && (
            <div className="flex flex-wrap items-center gap-2 rounded-lg border border-dashed border-border px-3 py-2 text-xs text-muted-foreground">
              <span className="font-medium text-foreground">角色偏向：</span>
              {visibleBiasEntries.map(([label, value]) => (
                <Badge
                  key={label}
                  variant="outline"
                  className="font-mono tabular-nums dark:border-[var(--border-glass)]"
                >
                  {label} {formatStatValue(value)}
                </Badge>
              ))}
            </div>
          )}
        </section>

        <section className="space-y-3 rounded-xl border border-border/80 bg-muted/15 p-4 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
          <div>
            <h4 className="text-sm font-semibold">伤害加成饰品</h4>
            <p className="text-xs text-muted-foreground">
              仅保留影响伤害机制的饰品开关；开启 HP 耳环后请填写命中次数。
            </p>
          </div>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <label
              className={cn(
                "flex items-center justify-between gap-2 rounded-lg border border-border bg-card px-3 py-2.5 text-sm transition-colors hover:border-primary/40 dark:border-[var(--border-glass)] dark:bg-card/80",
                (member.ring ?? false) &&
                  "border-primary/50 bg-primary/[0.04] dark:border-primary/50 dark:bg-primary/[0.08]",
              )}
            >
              <span>戒指</span>
              <Switch
                checked={member.ring ?? false}
                onCheckedChange={(checked) => onUpdate({ ring: checked })}
              />
            </label>
            <label
              className={cn(
                "flex items-center justify-between gap-2 rounded-lg border border-border bg-card px-3 py-2.5 text-sm transition-colors hover:border-primary/40 dark:border-[var(--border-glass)] dark:bg-card/80",
                (member.silverNecklace ?? false) &&
                  "border-primary/50 bg-primary/[0.04] dark:border-primary/50 dark:bg-primary/[0.08]",
              )}
            >
              <span>银项链</span>
              <Switch
                checked={member.silverNecklace ?? false}
                onCheckedChange={(checked) =>
                  onUpdate({ silverNecklace: checked })
                }
              />
            </label>
            <label
              className={cn(
                "flex items-center justify-between gap-2 rounded-lg border border-border bg-card px-3 py-2.5 text-sm transition-colors hover:border-primary/40 dark:border-[var(--border-glass)] dark:bg-card/80",
                (member.breakNecklace ?? false) &&
                  "border-primary/50 bg-primary/[0.04] dark:border-primary/50 dark:bg-primary/[0.08]",
              )}
            >
              <span>破坏项链（+10% 破坏率）</span>
              <Switch
                checked={member.breakNecklace ?? false}
                onCheckedChange={(checked) =>
                  onUpdate({ breakNecklace: checked })
                }
              />
            </label>
            <div
              className={cn(
                "flex flex-wrap items-center justify-between gap-3 rounded-lg border border-border bg-card px-3 py-2 transition-colors hover:border-primary/40 dark:border-[var(--border-glass)] dark:bg-card/80",
                hpEarringEnabled &&
                  "border-primary/50 bg-primary/[0.04] dark:border-primary/50 dark:bg-primary/[0.08]",
              )}
            >
              <label className="flex items-center gap-2 text-sm">
                <Switch
                  checked={hpEarringEnabled}
                  onCheckedChange={handleHpEarringChange}
                />
                <span>HP 耳环</span>
              </label>
              {hpEarringEnabled && (
                <div className="flex items-center gap-2">
                  <Label
                    htmlFor={`slot-${slotIndex}-hit-count`}
                    className="whitespace-nowrap text-xs text-muted-foreground"
                  >
                    命中次数
                  </Label>
                  <Input
                    id={`slot-${slotIndex}-hit-count`}
                    type="number"
                    inputMode="numeric"
                    min={1}
                    step={1}
                    value={member.hitCount ?? 1}
                    onChange={(event) => {
                      const parsed = Number(event.target.value);
                      if (Number.isInteger(parsed) && parsed >= 1) {
                        onUpdate({ hitCount: parsed });
                      }
                    }}
                    className="h-8 w-20 font-mono tabular-nums"
                  />
                </div>
              )}
            </div>
          </div>

          <div className="space-y-2 rounded-lg border border-border/80 bg-card/70 p-3 dark:border-[var(--border-glass)] dark:bg-slate-950/30">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <Label
                  htmlFor={`slot-${slotIndex}-od-earring`}
                  className="text-sm font-medium"
                >
                  OD 耳环（%）
                </Label>
                {odEarringPercent > 0 && (
                  <Badge variant="default" className="tabular-nums">
                    +{odEarringPercent}%
                  </Badge>
                )}
              </div>
              <div
                className="flex flex-wrap items-center gap-1"
                role="group"
                aria-label="OD 耳环快捷百分比"
              >
                {OD_EARRING_PRESETS.map((preset) => (
                  <Button
                    key={preset}
                    type="button"
                    size="sm"
                    variant={
                      odEarringPercent === preset ? "default" : "outline"
                    }
                    className="h-7 px-2.5 font-mono text-xs tabular-nums"
                    onClick={() => onUpdate({ odEarringPercent: preset })}
                  >
                    {preset}%
                  </Button>
                ))}
                <Input
                  id={`slot-${slotIndex}-od-earring`}
                  type="number"
                  inputMode="decimal"
                  min={0}
                  step="any"
                  value={odDraft}
                  aria-invalid={isOdInvalid}
                  onChange={(event) => {
                    const raw = event.target.value;
                    setOdDraft(raw);
                    if (raw.trim() === "") {
                      onUpdate({ odEarringPercent: 0 });
                      return;
                    }
                    if (!isCompleteNumericText(raw)) {
                      return;
                    }
                    onUpdate({ odEarringPercent: Number(raw) });
                  }}
                  onBlur={() => setOdDraft(String(odEarringPercent))}
                  className={cn(
                    "h-7 w-20 font-mono text-xs tabular-nums",
                    isOdInvalid &&
                      "border-destructive focus-visible:ring-destructive",
                  )}
                />
              </div>
            </div>
            {isOdInvalid && (
              <p className="text-[11px] text-destructive dark:text-red-300">
                OD 耳环百分比须为大于等于 0 的有限数字
              </p>
            )}
            <p className="text-xs text-muted-foreground">
              开启 OD 耳环（&gt; 0%）时，将自动对已装配饰品中的 DRIVE 耳环被动去重，避免重复叠加 OD 获取加成。
            </p>
          </div>

          <div className="space-y-2 rounded-lg border border-border/80 bg-card/70 p-3 dark:border-[var(--border-glass)] dark:bg-slate-950/30">
            <div className="text-sm font-medium">宝珠强化等级（0–5）</div>
            <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
              {(
                [
                  ["skillDamageOrb", "技能伤害"],
                  ["debuffOrb", "减益"],
                  ["attackBuffOrb", "升攻"],
                  ["healOrb", "回复"],
                  ["critRateOrb", "暴击率"],
                  ["defenseOrb", "防御"],
                ] as const
              ).map(([field, label]) => (
                <div key={field} className="flex items-center justify-between gap-2">
                  <Label
                    htmlFor={`slot-${slotIndex}-${field}`}
                    className="text-xs text-muted-foreground"
                  >
                    {label}
                  </Label>
                  <Input
                    id={`slot-${slotIndex}-${field}`}
                    type="number"
                    min={0}
                    max={5}
                    step={1}
                    value={member[field] ?? 0}
                    onChange={(event) => {
                      const raw = Number(event.target.value);
                      const clamped = Number.isFinite(raw)
                        ? Math.max(0, Math.min(5, Math.trunc(raw)))
                        : 0;
                      onUpdate({ [field]: clamped });
                    }}
                    className="h-7 w-14 font-mono text-xs tabular-nums"
                  />
                </div>
              ))}
            </div>
          </div>
        </section>

        <GrowthLoadoutSection
          slotIndex={slotIndex}
          member={member}
          memberStat={memberStat}
          growthCatalog={growthCatalog}
          growthLoading={growthLoading}
          growthError={growthError}
          onUpdate={onUpdate}
        />

        <section className="space-y-3 rounded-xl border border-border/80 bg-muted/15 p-4 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
          <div>
            <h4 className="text-sm font-semibold">携带技能</h4>
            <p className="text-xs text-muted-foreground">
              可用技能来自后端返回，可按角色技能与宝珠技能快速筛选。
            </p>
          </div>
          <SkillSelector
            availableSkills={memberStat?.availableSkills ?? []}
            catalogSkills={catalog?.skills ?? []}
            selectedSkillIds={member.skillIds ?? []}
            onChange={(skillIds) => onUpdate({ skillIds })}
          />
        </section>
      </CardContent>
    </Card>
  );
}
