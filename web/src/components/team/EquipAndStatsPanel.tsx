import { Eraser, RotateCcw, Sparkles } from "lucide-react";
import { useEffect, useState } from "react";

import type {
  CatalogIndexResponse,
  MemberStatResponse,
  PartyMemberRequest,
  StatOverridesDto,
  StatVectorDto,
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

import { SkillSelector } from "./SkillSelector";
import { StyleCombobox } from "./StyleCombobox";
import {
  STAT_ROWS,
  STAT_VECTOR_ROWS,
  formatIdList,
  formatStatValue,
  parseIdListInput,
  type StatRowKey,
  type StatVectorKey,
} from "./types";

export type EquipAndStatsPanelProps = {
  slotIndex: number;
  member: PartyMemberRequest;
  memberStat?: MemberStatResponse;
  catalog?: CatalogIndexResponse;
  isCalculating: boolean;
  onStyleChange: (styleId: number | undefined) => void;
  onUpdate: (patch: Partial<PartyMemberRequest>) => void;
  onUpdateOverride: (key: StatRowKey, value: number | undefined) => void;
  onClearOverrides: () => void;
  onClearSlot: () => void;
  onClose?: () => void;
};

type IdListFieldProps = {
  label: string;
  description: string;
  ids: number[] | undefined;
  disabled?: boolean;
  onChange: (ids: number[]) => void;
};

function IdListField({
  label,
  description,
  ids,
  disabled = false,
  onChange,
}: IdListFieldProps) {
  const normalizedIds = ids ?? [];
  const externalText = formatIdList(normalizedIds);
  const [draft, setDraft] = useState(externalText);

  useEffect(() => {
    setDraft(externalText);
  }, [externalText]);

  const parsed = parseIdListInput(draft);
  const hasInvalidTokens = parsed.invalidTokens.length > 0;

  const handleBlur = () => {
    if (hasInvalidTokens) {
      return;
    }
    if (parsed.ids.length !== normalizedIds.length ||
        parsed.ids.some((id, index) => id !== normalizedIds[index])) {
      onChange(parsed.ids);
    }
    setDraft(formatIdList(parsed.ids));
  };

  const removeId = (id: number) => {
    const nextIds = normalizedIds.filter((item) => item !== id);
    setDraft(formatIdList(nextIds));
    onChange(nextIds);
  };

  return (
    <div className="space-y-2">
      <div className="space-y-1">
        <Label>{label}</Label>
        <p className="text-xs text-muted-foreground">{description}</p>
      </div>
      <Input
        value={draft}
        disabled={disabled}
        onChange={(event) => setDraft(event.target.value)}
        onBlur={handleBlur}
        onKeyDown={(event) => {
          if (event.key === "Enter") {
            event.preventDefault();
            handleBlur();
          }
        }}
        placeholder="输入整数 ID，以逗号或空格分隔"
        aria-invalid={hasInvalidTokens}
      />
      {hasInvalidTokens && (
        <p className="text-xs text-destructive">
          以下内容不是正整数 ID：{parsed.invalidTokens.join("、")}
        </p>
      )}
      {normalizedIds.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {normalizedIds.map((id) => (
            <Badge key={id} variant="secondary" className="gap-1">
              #{id}
              <button
                type="button"
                className="rounded-sm hover:text-destructive focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
                aria-label={`移除 ${id}`}
                disabled={disabled}
                onClick={() => removeId(id)}
              >
                ×
              </button>
            </Badge>
          ))}
        </div>
      )}
    </div>
  );
}

type BonusInputGridProps = {
  label: string;
  description: string;
  value: StatVectorDto | undefined;
  onChange: (value: StatVectorDto | undefined) => void;
};

function isCompleteNumericText(rawValue: string): boolean {
  const trimmed = rawValue.trim();
  if (!trimmed || trimmed.endsWith(".")) {
    return false;
  }
  return Number.isFinite(Number(trimmed));
}

function toBonusDraft(
  value: StatVectorDto | undefined,
): Record<StatVectorKey, string> {
  const draft = {} as Record<StatVectorKey, string>;
  for (const row of STAT_VECTOR_ROWS) {
    draft[row.key] =
      value?.[row.key] !== undefined ? String(value[row.key]) : "";
  }
  return draft;
}

function BonusInputGrid({
  label,
  description,
  value,
  onChange,
}: BonusInputGridProps) {
  const [drafts, setDrafts] = useState<Record<StatVectorKey, string>>(() =>
    toBonusDraft(value),
  );

  useEffect(() => {
    setDrafts(toBonusDraft(value));
  }, [value]);

  const handleChange = (key: StatVectorKey, rawValue: string) => {
    setDrafts((current) => ({ ...current, [key]: rawValue }));
    const next = { ...value };
    if (rawValue.trim() === "") {
      delete next[key];
    } else {
      if (!isCompleteNumericText(rawValue)) {
        return;
      }
      const parsed = Number(rawValue);
      if (!Number.isFinite(parsed)) {
        return;
      }
      next[key] = parsed;
    }
    const hasValue = STAT_VECTOR_ROWS.some(
      (row) => next[row.key] !== undefined,
    );
    onChange(hasValue ? next : undefined);
  };

  return (
    <div className="space-y-3 rounded-lg border border-border p-4">
      <div className="space-y-1">
        <p className="text-sm font-medium">{label}</p>
        <p className="text-xs text-muted-foreground">{description}</p>
      </div>
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        {STAT_VECTOR_ROWS.map((row) => (
          <div key={row.key} className="space-y-1.5">
            <Label htmlFor={`${label}-${row.key}`} className="text-xs">
              {row.label}
            </Label>
            <Input
              id={`${label}-${row.key}`}
              type="number"
              inputMode="decimal"
              step="any"
              value={drafts[row.key]}
              onChange={(event) => handleChange(row.key, event.target.value)}
              onBlur={() =>
                setDrafts((current) => ({
                  ...current,
                  [row.key]:
                    value?.[row.key] !== undefined
                      ? String(value[row.key])
                      : "",
                }))
              }
              aria-invalid={
                drafts[row.key].trim() !== "" &&
                !Number.isFinite(Number(drafts[row.key]))
              }
              placeholder="0"
              className="h-8 font-mono"
            />
          </div>
        ))}
      </div>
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
  onChange,
}: NumericInputProps) {
  const [draft, setDraft] = useState(
    value !== undefined ? String(value) : "",
  );

  useEffect(() => {
    setDraft(value !== undefined ? String(value) : "");
  }, [value]);

  return (
    <div className="space-y-1.5">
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
          if (!Number.isFinite(parsed) || (integer && !Number.isInteger(parsed))) {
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
        onBlur={() =>
          setDraft(value !== undefined ? String(value) : "")
        }
      />
    </div>
  );
}

function getOverrideValue(
  rowKey: StatRowKey,
  overrides: StatOverridesDto | undefined,
): number | undefined {
  return overrides?.[rowKey];
}

function getComputedValue(
  rowKey: StatRowKey,
  memberStat: MemberStatResponse | undefined,
): number | undefined {
  switch (rowKey) {
    case "dp":
      return memberStat?.computedDp;
    case "hp":
      return memberStat?.computedHp;
    default:
      return memberStat?.computedStats?.[rowKey];
  }
}

function getFinalValue(
  rowKey: StatRowKey,
  memberStat: MemberStatResponse | undefined,
): number | undefined {
  switch (rowKey) {
    case "dp":
      return memberStat?.finalDp;
    case "hp":
      return memberStat?.finalHp;
    default:
      return memberStat?.finalStats?.[rowKey];
  }
}

type OverrideInputProps = {
  label: string;
  value: number | undefined;
  onChange: (value: number | undefined) => void;
};

function OverrideInput({ label, value, onChange }: OverrideInputProps) {
  const [draft, setDraft] = useState(
    value !== undefined ? String(value) : "",
  );

  useEffect(() => {
    setDraft(value !== undefined ? String(value) : "");
  }, [value]);

  return (
    <Input
      type="number"
      inputMode="decimal"
      step="any"
      aria-label={`${label}手动覆盖`}
      value={draft}
      placeholder="自动"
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
      onBlur={() => setDraft(value !== undefined ? String(value) : "")}
      className="h-8 w-28 font-mono"
    />
  );
}

export function EquipAndStatsPanel({
  slotIndex,
  member,
  memberStat,
  catalog,
  isCalculating,
  onStyleChange,
  onUpdate,
  onUpdateOverride,
  onClearOverrides,
  onClearSlot,
  onClose,
}: EquipAndStatsPanelProps) {
  const overrides = member.overrides;
  const hasAnyOverride = STAT_ROWS.some(
    (row) => overrides?.[row.key] !== undefined,
  );
  const limitBreak = member.limitBreak ?? 0;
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

  return (
    <Card id="team-workbench-editor">
      <CardHeader className="gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div className="space-y-1.5">
          <CardTitle className="flex items-center gap-2">
            <Sparkles className="h-4 w-4 text-primary" aria-hidden="true" />
            槽位 {slotIndex + 1} · 配装与白值
          </CardTitle>
          <CardDescription>
            所有属性计算由后端完成，此处只编辑请求参数并展示返回结果。
          </CardDescription>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {isCalculating && (
            <Badge variant="secondary">正在计算…</Badge>
          )}
          {onClose && (
            <Button type="button" variant="outline" size="sm" onClick={onClose}>
              收起
            </Button>
          )}
        </div>
      </CardHeader>

      <CardContent className="space-y-6">
        <section className="space-y-2">
          <div className="flex items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold">风格选择</h4>
              <p className="text-xs text-muted-foreground">
                切换风格会清空角色残留标识和已选技能。
              </p>
            </div>
            <Button
              type="button"
              variant="ghost"
              size="sm"
              className="text-muted-foreground hover:text-destructive"
              disabled={(member.styleId ?? 0) <= 0}
              onClick={onClearSlot}
            >
              <RotateCcw aria-hidden="true" />
              清空槽位
            </Button>
          </div>
          <StyleCombobox
            styles={catalog?.styles ?? []}
            value={member.styleId}
            onChange={onStyleChange}
          />
        </section>

        <section className="space-y-3">
          <div>
            <h4 className="text-sm font-semibold">基础养成</h4>
            <p className="text-xs text-muted-foreground">
              等级、突破与技能等级等参数直接传给后端计算。
            </p>
          </div>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <NumericInput
              id={`slot-${slotIndex}-level`}
              label="等级"
              value={member.level ?? 100}
              min={1}
              max={200}
              onChange={(value) => onUpdate({ level: value })}
            />
            <div className="space-y-1.5">
              <Label htmlFor={`slot-${slotIndex}-limit-break`}>突破等级</Label>
              <Select
                id={`slot-${slotIndex}-limit-break`}
                value={limitBreak}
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
            <NumericInput
              id={`slot-${slotIndex}-hit-count`}
              label="命中次数"
              value={member.hitCount ?? 0}
              min={0}
              onChange={(value) => {
                if (value !== undefined) {
                  onUpdate({ hitCount: value });
                }
              }}
            />
          </div>
          <div className="flex items-center justify-between gap-3 rounded-lg border border-border px-4 py-3">
            <div>
              <Label htmlFor={`slot-${slotIndex}-full-tree`}>使用完整能力树</Label>
              <p className="mt-1 text-xs text-muted-foreground">
                关闭后由后端按未点满能力树计算。
              </p>
            </div>
            <Switch
              id={`slot-${slotIndex}-full-tree`}
              checked={member.useFullAbilityTree ?? true}
              onCheckedChange={(checked) =>
                onUpdate({ useFullAbilityTree: checked })
              }
            />
          </div>
        </section>

        <section className="space-y-3">
          <div>
            <h4 className="text-sm font-semibold">装备与饰品</h4>
            <p className="text-xs text-muted-foreground">
              可留空或输入以逗号、空格分隔的正整数 ID。
            </p>
          </div>
          <div className="grid gap-4 md:grid-cols-2">
            <div className="space-y-1.5">
              <Label htmlFor={`slot-${slotIndex}-booster`}>强化装置 ID</Label>
              <Input
                id={`slot-${slotIndex}-booster`}
                type="number"
                inputMode="numeric"
                min={1}
                step={1}
                value={member.boosterId ?? ""}
                placeholder="留空表示不使用"
                onChange={(event) => {
                  const rawValue = event.target.value.trim();
                  if (rawValue === "") {
                    onUpdate({ boosterId: undefined });
                    return;
                  }
                  const parsed = Number(rawValue);
                  if (Number.isSafeInteger(parsed) && parsed > 0) {
                    onUpdate({ boosterId: parsed });
                  }
                }}
              />
            </div>
            <IdListField
              key={`accessory-${slotIndex}`}
              label="饰品 ID"
              description="例如：101, 102 202"
              ids={member.accessoryIds}
              onChange={(ids) => onUpdate({ accessoryIds: ids })}
            />
            <IdListField
              key={`chip-${slotIndex}`}
              label="芯片 ID"
              description="输入多个芯片 ID，自动去重并保持顺序。"
              ids={member.chipIds}
              onChange={(ids) => onUpdate({ chipIds: ids })}
            />
            <div className="grid grid-cols-1 gap-2 rounded-lg border border-border p-3 sm:grid-cols-3">
              <label className="flex items-center justify-between gap-2 text-sm">
                <span>戒指</span>
                <Switch
                  checked={member.ring ?? false}
                  onCheckedChange={(checked) => onUpdate({ ring: checked })}
                />
              </label>
              <label className="flex items-center justify-between gap-2 text-sm">
                <span>银项链</span>
                <Switch
                  checked={member.silverNecklace ?? false}
                  onCheckedChange={(checked) =>
                    onUpdate({ silverNecklace: checked })
                  }
                />
              </label>
              <label className="flex items-center justify-between gap-2 text-sm">
                <span>HP 耳环</span>
                <Switch
                  checked={member.hpEarring ?? false}
                  onCheckedChange={(checked) =>
                    onUpdate({ hpEarring: checked })
                  }
                />
              </label>
            </div>
          </div>
        </section>

        <section className="space-y-3">
          <div>
            <h4 className="text-sm font-semibold">六维加成</h4>
            <p className="text-xs text-muted-foreground">
              仅传递手动输入值，前端不会进行任何叠加计算。
            </p>
          </div>
          <BonusInputGrid
            label="强化加成"
            description="填写强化提供的六维加成。"
            value={member.reinforcementBonus}
            onChange={(value) => onUpdate({ reinforcementBonus: value })}
          />
          <BonusInputGrid
            label="转生加成"
            description="填写转生提供的六维加成。"
            value={member.reincarnationBonus}
            onChange={(value) => onUpdate({ reincarnationBonus: value })}
          />
        </section>

        <section className="space-y-3">
          <div>
            <h4 className="text-sm font-semibold">携带技能</h4>
            <p className="text-xs text-muted-foreground">
              可用技能来自后端返回，目录索引仅用于兜底展示名称。
            </p>
          </div>
          <SkillSelector
            availableSkills={memberStat?.availableSkills ?? []}
            catalogSkills={catalog?.skills ?? []}
            selectedSkillIds={member.skillIds ?? []}
            onChange={(skillIds) => onUpdate({ skillIds })}
          />
        </section>

        <section className="space-y-3">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h4 className="text-sm font-semibold">白值对照与手动覆盖</h4>
              <p className="text-xs text-muted-foreground">
                对比后端计算值与最终生效值；留空覆盖输入即恢复计算值。
              </p>
            </div>
            <Button
              type="button"
              variant="outline"
              size="sm"
              disabled={!hasAnyOverride}
              onClick={onClearOverrides}
            >
              <Eraser aria-hidden="true" />
              一键清除全部覆盖
            </Button>
          </div>

          <div className="overflow-x-auto rounded-lg border border-border">
            <table className="w-full min-w-[680px] text-sm">
              <thead className="bg-muted/50 text-xs text-muted-foreground">
                <tr>
                  <th className="px-3 py-2 text-left font-medium">属性</th>
                  <th className="px-3 py-2 text-right font-medium">后端计算值</th>
                  <th className="px-3 py-2 text-right font-medium">最终生效值</th>
                  <th className="px-3 py-2 text-left font-medium">手动覆盖</th>
                  <th className="px-3 py-2 text-left font-medium">状态</th>
                </tr>
              </thead>
              <tbody>
                {STAT_ROWS.map((row) => {
                  const computedValue = getComputedValue(row.key, memberStat);
                  const finalValue = getFinalValue(row.key, memberStat);
                  const overrideValue = getOverrideValue(row.key, overrides);
                  const isOverridden = overrideValue !== undefined;

                  return (
                    <tr
                      key={row.key}
                      className={cn(
                        "border-t border-border",
                        isOverridden && "bg-warning/10",
                      )}
                    >
                      <td className="px-3 py-2 font-medium">{row.label}</td>
                      <td className="px-3 py-2 text-right font-mono text-muted-foreground">
                        {formatStatValue(computedValue)}
                      </td>
                      <td
                        className={cn(
                          "px-3 py-2 text-right font-mono font-semibold",
                          isOverridden && "text-warning-foreground",
                        )}
                      >
                        {formatStatValue(finalValue)}
                      </td>
                      <td className="px-3 py-2">
                        <OverrideInput
                          label={row.label}
                          value={overrideValue}
                          onChange={(value) =>
                            onUpdateOverride(row.key, value)
                          }
                        />
                      </td>
                      <td className="px-3 py-2">
                        <div className="flex items-center gap-2">
                          {isOverridden ? (
                            <Badge variant="warning">覆盖</Badge>
                          ) : (
                            <Badge variant="secondary">自动</Badge>
                          )}
                          <Button
                            type="button"
                            variant="ghost"
                            size="sm"
                            className="h-7 px-2"
                            disabled={!isOverridden}
                            onClick={() => onUpdateOverride(row.key, undefined)}
                          >
                            清除覆盖
                          </Button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          {visibleBiasEntries.length > 0 && (
            <div className="flex flex-wrap items-center gap-2 rounded-lg border border-dashed border-border px-3 py-2 text-xs text-muted-foreground">
              <span className="font-medium text-foreground">后端偏向：</span>
              {visibleBiasEntries.map(([label, value]) => (
                <Badge key={label} variant="outline">
                  {label} {formatStatValue(value)}
                </Badge>
              ))}
            </div>
          )}
        </section>
      </CardContent>
    </Card>
  );
}
