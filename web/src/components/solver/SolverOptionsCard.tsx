import { Gauge, SlidersHorizontal } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import type { ChangeEvent } from "react";

import {
  useCatalogIndexQuery,
  useCatalogTeamsQuery,
  type OptimizationObjective,
} from "@/api/client";
import {
  findStyleItem,
  getStyleName,
  splitCharacterDisplayName,
} from "@/components/team/types";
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
import { usePlannerStore } from "@/stores/plannerStore";
import { OBJECTIVE_OPTIONS } from "./solverFormat";

type Preset = {
  id: string;
  label: string;
  description: string;
  beamWidth: number;
  timeBudgetMillis: number;
};

const PRESETS: readonly Preset[] = [
  {
    id: "fast",
    label: "快速",
    description: "3 秒",
    beamWidth: 32,
    timeBudgetMillis: 3000,
  },
  {
    id: "standard",
    label: "标准",
    description: "5 秒",
    beamWidth: 48,
    timeBudgetMillis: 5000,
  },
  {
    id: "deep",
    label: "深搜",
    description: "15 秒",
    beamWidth: 96,
    timeBudgetMillis: 15000,
  },
  {
    id: "extreme",
    label: "极限",
    description: "30 秒",
    beamWidth: 160,
    timeBudgetMillis: 30000,
  },
];

type NumericFieldProps = {
  id: string;
  value: number;
  onCommit: (value: number) => void;
  min: number;
  max?: number;
  integer?: boolean;
  step?: number;
};

function NumericField({
  id,
  value,
  onCommit,
  min,
  max,
  integer = true,
  step,
}: NumericFieldProps) {
  const [text, setText] = useState(String(value));

  useEffect(() => {
    const parsed = text.trim() === "" ? Number.NaN : Number(text);
    if (parsed !== value) {
      setText(String(value));
    }
  }, [value]);

  const isWithinRange = (parsed: number): boolean =>
    Number.isFinite(parsed) &&
    (!integer || Number.isInteger(parsed)) &&
    parsed >= min &&
    (max === undefined || parsed <= max);

  const handleChange = (event: ChangeEvent<HTMLInputElement>) => {
    const raw = event.target.value;
    setText(raw);
    if (raw.trim() === "") {
      return;
    }
    const parsed = Number(raw);
    if (isWithinRange(parsed)) {
      onCommit(parsed);
    }
  };

  const handleBlur = () => {
    const parsed = Number(text);
    if (text.trim() !== "" && isWithinRange(parsed)) {
      onCommit(parsed);
      setText(String(parsed));
    } else {
      setText(String(value));
    }
  };

  return (
    <Input
      id={id}
      type="number"
      inputMode={integer ? "numeric" : "decimal"}
      min={min}
      max={max}
      step={step ?? (integer ? 1 : "any")}
      value={text}
      onChange={handleChange}
      onBlur={handleBlur}
    />
  );
}

export function SolverOptionsCard() {
  const catalogIndexQuery = useCatalogIndexQuery();
  const catalogTeamsQuery = useCatalogTeamsQuery();
  const party = usePlannerStore((state) => state.party);
  const maxTurns = usePlannerStore((state) => state.maxTurns);
  const solveOptions = usePlannerStore((state) => state.solveOptions);
  const setMaxTurns = usePlannerStore((state) => state.setMaxTurns);
  const setSolveOptions = usePlannerStore((state) => state.setSolveOptions);

  const { styleInfoById, characterNameByLabel } = useMemo(() => {
    const stylesMap = new Map<number, { styleName: string; characterName: string }>();
    const charactersMap = new Map<string, string>();

    for (const team of catalogTeamsQuery.data?.teams ?? []) {
      for (const character of team.characters ?? []) {
        const charName = splitCharacterDisplayName(
          character.nameZh,
          character.nameJa,
          character.characterLabel,
        ).primary;
        if (character.characterLabel?.trim()) {
          charactersMap.set(character.characterLabel.trim(), charName);
        }
        for (const style of character.styles ?? []) {
          if (style.id !== undefined && style.id > 0) {
            const styleName =
              style.nameZh?.trim() ||
              style.nameJa?.trim() ||
              style.label?.trim() ||
              "";
            stylesMap.set(style.id, { styleName, characterName: charName });
          }
        }
      }
    }

    return { styleInfoById: stylesMap, characterNameByLabel: charactersMap };
  }, [catalogTeamsQuery.data]);

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <SlidersHorizontal className="h-4 w-4" aria-hidden="true" />
          求解参数
        </CardTitle>
        <CardDescription>
          设定目标回合、优化目标与搜索预算，求解与评分均由后端执行。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-5">
        <div className="grid gap-4 sm:grid-cols-2">
          <div className="space-y-2">
            <Label htmlFor="solve-target-turns">目标回合 T</Label>
            <NumericField
              id="solve-target-turns"
              value={solveOptions.targetTurns}
              min={1}
              max={30}
              onCommit={(targetTurns) => setSolveOptions({ targetTurns })}
            />
            <p className="text-xs text-muted-foreground">正整数，范围 1–30。</p>
          </div>

          <div className="space-y-2">
            <Label htmlFor="solve-max-turns">战斗最大回合</Label>
            <NumericField
              id="solve-max-turns"
              value={maxTurns}
              min={1}
              onCommit={setMaxTurns}
            />
            <p className="text-xs text-muted-foreground">正整数，限制战斗长度。</p>
          </div>
        </div>

        <div className="flex items-center justify-between gap-4 rounded-lg border border-border px-4 py-3">
          <div className="space-y-0.5">
            <Label htmlFor="solve-exact-turns">严格目标回合数</Label>
            <p className="text-xs text-muted-foreground">
              要求候选方案恰好使用 T 个回合。
            </p>
          </div>
          <Switch
            id="solve-exact-turns"
            checked={solveOptions.exactTurnCount}
            onCheckedChange={(exactTurnCount) =>
              setSolveOptions({ exactTurnCount })
            }
          />
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <div className="space-y-2">
            <Label htmlFor="solve-objective">优化目标</Label>
            <Select
              id="solve-objective"
              value={solveOptions.objective}
              onChange={(event) =>
                setSolveOptions({
                  objective: event.target.value as OptimizationObjective,
                })
              }
            >
              {OBJECTIVE_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label} · {option.description}
                </option>
              ))}
            </Select>
          </div>

          <div className="space-y-2">
            <Label htmlFor="solve-main-dps">主输出成员</Label>
            <Select
              id="solve-main-dps"
              value={
                solveOptions.mainDpsMemberIndex === null
                  ? "none"
                  : String(solveOptions.mainDpsMemberIndex)
              }
              onChange={(event) => {
                const value = event.target.value;
                setSolveOptions({
                  mainDpsMemberIndex: value === "none" ? null : Number(value),
                });
              }}
            >
              <option value="none">不指定</option>
              {Array.from({ length: 6 }, (_, index) => {
                const member = party[index];
                const styleId = member?.styleId;
                const rawLabel = member?.characterLabel?.trim() ?? "";
                let displayName = "未配置";
                if (styleId !== undefined && styleId > 0) {
                  const info = styleInfoById.get(styleId);
                  const styleName =
                    info?.styleName ||
                    getStyleName(
                      findStyleItem(catalogIndexQuery.data?.styles, styleId),
                    ) ||
                    `风格 #${styleId}`;
                  const charName =
                    info?.characterName ||
                    (rawLabel
                      ? (characterNameByLabel.get(rawLabel) ?? rawLabel)
                      : "");
                  displayName = charName
                    ? `${styleName}（${charName}）`
                    : styleName;
                } else if (rawLabel) {
                  displayName = characterNameByLabel.get(rawLabel) ?? rawLabel;
                }
                return (
                  <option key={index} value={String(index)}>
                    槽位 {index + 1} · {displayName}
                  </option>
                );
              })}
            </Select>
          </div>
        </div>

        <div className="flex items-center justify-between gap-4 rounded-lg border border-border px-4 py-3">
          <div className="space-y-0.5">
            <Label htmlFor="solve-survival-check">生存校验</Label>
            <p className="text-xs text-muted-foreground">
              由后端在求解时校验队伍生存条件。
            </p>
          </div>
          <Switch
            id="solve-survival-check"
            checked={solveOptions.survivalCheckEnabled}
            onCheckedChange={(survivalCheckEnabled) =>
              setSolveOptions({ survivalCheckEnabled })
            }
          />
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <div className="space-y-2">
            <Label htmlFor="solve-score-difficulty">打分难度</Label>
            <NumericField
              id="solve-score-difficulty"
              value={solveOptions.scoreDifficulty}
              min={0}
              onCommit={(scoreDifficulty) =>
                setSolveOptions({ scoreDifficulty })
              }
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="solve-score-modifier">得分倍率</Label>
            <NumericField
              id="solve-score-modifier"
              value={solveOptions.scoreModifier}
              min={0}
              integer={false}
              step={0.1}
              onCommit={(scoreModifier) => setSolveOptions({ scoreModifier })}
            />
          </div>
        </div>

        <div className="space-y-3 rounded-lg border border-border bg-muted/20 p-4">
          <div className="flex items-center justify-between gap-2">
            <div>
              <Label>搜索预算预设</Label>
              <p className="mt-1 text-xs text-muted-foreground">
                一键设置 Beam 宽度与时间预算。
              </p>
            </div>
            <Gauge className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
          </div>
          <div className="grid gap-2 sm:grid-cols-2">
            {PRESETS.map((preset) => {
              const isActive =
                solveOptions.beamWidth === preset.beamWidth &&
                solveOptions.timeBudgetMillis === preset.timeBudgetMillis;
              return (
                <Button
                  key={preset.id}
                  type="button"
                  variant={isActive ? "default" : "outline"}
                  className={cn(
                    "h-auto justify-between px-3 py-2",
                    isActive && "ring-2 ring-primary/30",
                  )}
                  aria-pressed={isActive}
                  onClick={() =>
                    setSolveOptions({
                      beamWidth: preset.beamWidth,
                      timeBudgetMillis: preset.timeBudgetMillis,
                    })
                  }
                >
                  <span className="text-left">
                    <span className="block font-medium">{preset.label}</span>
                    <span className="block text-[11px] opacity-75">
                      Beam {preset.beamWidth} · {preset.description}
                    </span>
                  </span>
                  {isActive && (
                    <span className="rounded-md bg-secondary px-1.5 py-0.5 text-[11px] font-medium text-secondary-foreground">
                      当前
                    </span>
                  )}
                </Button>
              );
            })}
          </div>
        </div>

        <div className="grid gap-4 sm:grid-cols-3">
          <div className="space-y-2">
            <Label htmlFor="solve-top-k">返回候选数 Top-K</Label>
            <NumericField
              id="solve-top-k"
              value={solveOptions.topK}
              min={1}
              onCommit={(topK) => setSolveOptions({ topK })}
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="solve-beam-width">Beam 宽度</Label>
            <NumericField
              id="solve-beam-width"
              value={solveOptions.beamWidth}
              min={1}
              onCommit={(beamWidth) => setSolveOptions({ beamWidth })}
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="solve-time-budget">时间预算（ms）</Label>
            <NumericField
              id="solve-time-budget"
              value={solveOptions.timeBudgetMillis}
              min={1}
              onCommit={(timeBudgetMillis) =>
                setSolveOptions({ timeBudgetMillis })
              }
            />
          </div>
        </div>
      </CardContent>
    </Card>
  );
}
