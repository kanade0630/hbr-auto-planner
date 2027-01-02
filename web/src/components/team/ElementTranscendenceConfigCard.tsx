import { Sparkles } from "lucide-react";
import { useEffect, useState } from "react";

import type { ElementTranscendenceSetupRequest } from "@/api/client";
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
import { cn } from "@/lib/utils";

export type ElementTranscendenceConfigCardProps = {
  elementTranscendence: ElementTranscendenceSetupRequest | null;
  onChange: (value: ElementTranscendenceSetupRequest | null) => void;
};

const ELEMENT_OPTIONS = [
  { value: "Fire", label: "火（Fire）" },
  { value: "Ice", label: "冰（Ice）" },
  { value: "Thunder", label: "雷（Thunder）" },
  { value: "Light", label: "光（Light）" },
  { value: "Dark", label: "暗（Dark）" },
] as const;

const GAUGE_PRESETS = [0, 30, 60, 90, 100] as const;

/**
 * 元素超越量表（Element Transcendence）配置卡片：
 * 留空时由后端根据队伍被动自动探测；选择具体元素后可显式指定初始量表（0~100）。
 */
export function ElementTranscendenceConfigCard({
  elementTranscendence,
  onChange,
}: ElementTranscendenceConfigCardProps) {
  const activeElement = elementTranscendence?.element?.trim() ?? "";
  const activeGauge = elementTranscendence?.initialGauge ?? 0;
  const [gaugeDraft, setGaugeDraft] = useState(String(activeGauge));

  useEffect(() => {
    setGaugeDraft(String(activeGauge));
  }, [activeGauge]);

  const activeLabel =
    ELEMENT_OPTIONS.find((item) => item.value === activeElement)?.label ??
    activeElement;

  const handleElementChange = (nextElement: string) => {
    const trimmed = nextElement.trim();
    if (!trimmed) {
      onChange(null);
      return;
    }
    onChange({
      element: trimmed,
      initialGauge: activeGauge,
    });
  };

  const applyGauge = (nextGauge: number) => {
    if (!activeElement) {
      return;
    }
    const clamped = Math.min(100, Math.max(0, nextGauge));
    onChange({
      element: activeElement,
      initialGauge: clamped,
    });
  };

  return (
    <Card
      className={cn(
        "overflow-hidden border-l-[3px] transition-colors",
        activeElement
          ? "border-l-amber-500 dark:border-l-amber-400"
          : "border-l-slate-300 dark:border-l-slate-700",
      )}
    >
      <CardHeader className="gap-2 border-b border-border/80 pb-4 dark:border-[var(--border-glass)] sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1.5">
          <CardTitle className="flex items-center gap-2.5 text-base">
            <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-amber-500/10 text-amber-600 ring-1 ring-amber-500/20 dark:text-amber-300">
              <Sparkles className="h-4 w-4" aria-hidden="true" />
            </span>
            元素超越量表（Element Transcendence）
          </CardTitle>
          <CardDescription>
            留空时由后端按队伍被动自动探测并计算初始量表（对应属性人数 × 15%）；也可显式指定属性与初始进度（0~100）。
          </CardDescription>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {activeElement ? (
            <>
              <Badge variant="default" className="tabular-nums">
                显式 · {activeLabel}
              </Badge>
              <Badge
                variant="outline"
                className="tabular-nums dark:border-[var(--border-glass)]"
              >
                初始 {activeGauge}%
              </Badge>
            </>
          ) : (
            <Badge variant="secondary">自动探测</Badge>
          )}
        </div>
      </CardHeader>

      <CardContent className="grid gap-4 pt-4 md:grid-cols-[minmax(0,260px)_minmax(0,1fr)] md:items-end">
        <div className="space-y-1.5">
          <Label htmlFor="transcendence-element-select">超越量表属性</Label>
          <Select
            id="transcendence-element-select"
            value={activeElement}
            onChange={(event) => handleElementChange(event.target.value)}
          >
            <option value="">自动探测（不显式覆盖）</option>
            {ELEMENT_OPTIONS.map((item) => (
              <option key={item.value} value={item.value}>
                {item.label}
              </option>
            ))}
          </Select>
        </div>

        <div className="space-y-1.5">
          <Label htmlFor="transcendence-initial-gauge">初始进度（0~100）</Label>
          <div className="flex flex-wrap items-center gap-2">
            <Input
              id="transcendence-initial-gauge"
              type="number"
              inputMode="decimal"
              min={0}
              max={100}
              step="any"
              disabled={!activeElement}
              value={gaugeDraft}
              onChange={(event) => {
                const raw = event.target.value;
                setGaugeDraft(raw);
                const parsed = Number(raw);
                if (
                  raw.trim() !== "" &&
                  Number.isFinite(parsed) &&
                  parsed >= 0 &&
                  parsed <= 100
                ) {
                  applyGauge(parsed);
                }
              }}
              onBlur={() => {
                const parsed = Number(gaugeDraft);
                if (gaugeDraft.trim() === "" || !Number.isFinite(parsed)) {
                  setGaugeDraft(String(activeGauge));
                  return;
                }
                const clamped = Math.min(100, Math.max(0, parsed));
                applyGauge(clamped);
                setGaugeDraft(String(clamped));
              }}
              className="h-9 w-28 font-mono tabular-nums disabled:bg-muted/50 disabled:text-muted-foreground disabled:opacity-100 dark:disabled:bg-slate-950/30 dark:disabled:text-slate-300"
            />
            <span className="text-xs text-muted-foreground">%</span>
            <div
              className="flex flex-wrap items-center gap-1"
              role="group"
              aria-label="初始超越量表快捷值"
            >
              {GAUGE_PRESETS.map((preset) => (
                <Button
                  key={preset}
                  type="button"
                  size="sm"
                  variant={
                    activeElement && activeGauge === preset
                      ? "default"
                      : "outline"
                  }
                  disabled={!activeElement}
                  onClick={() => applyGauge(preset)}
                  className="h-8 px-2.5 font-mono text-xs tabular-nums disabled:border-border/70 disabled:bg-muted/30 disabled:text-muted-foreground disabled:opacity-100 dark:disabled:border-[var(--border-glass)] dark:disabled:bg-slate-950/25 dark:disabled:text-slate-400"
                >
                  {preset}%
                </Button>
              ))}
            </div>
          </div>
        </div>
      </CardContent>
    </Card>
  );
}
