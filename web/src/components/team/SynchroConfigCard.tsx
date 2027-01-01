import { Link2 } from "lucide-react";
import { useEffect, useState } from "react";

import type {
  CatalogTeamGroupDto,
  SynchroSetupRequest,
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
import { cn } from "@/lib/utils";

export type SynchroConfigCardProps = {
  teams?: CatalogTeamGroupDto[];
  synchro: SynchroSetupRequest | null;
  onChange: (synchro: SynchroSetupRequest | null) => void;
};

const GAUGE_PRESETS = [0, 100, 300, 500, 1000] as const;

/**
 * 部队同步（Synchro）配置卡片：选择目标部队或关闭，并设置初始同步率（0~1000）。
 */
export function SynchroConfigCard({
  teams,
  synchro,
  onChange,
}: SynchroConfigCardProps) {
  const activeTeam = synchro?.team?.trim() ?? "";
  const activeGauge = synchro?.initialGauge ?? 0;
  const [gaugeDraft, setGaugeDraft] = useState(String(activeGauge));

  useEffect(() => {
    setGaugeDraft(String(activeGauge));
  }, [activeGauge]);

  const teamOptions = (teams ?? [])
    .map((group) => group.team?.trim())
    .filter((team): team is string => Boolean(team));

  // 若预设中的部队名不在当前目录列表中，仍保留该选项避免回显丢失
  const hasCustomTeam =
    activeTeam !== "" && !teamOptions.includes(activeTeam);

  const handleTeamChange = (nextTeam: string) => {
    const trimmed = nextTeam.trim();
    if (!trimmed) {
      onChange(null);
      return;
    }
    onChange({
      team: trimmed,
      initialGauge: activeGauge,
    });
  };

  const applyGauge = (nextGauge: number) => {
    if (!activeTeam) {
      return;
    }
    const clamped = Math.min(1000, Math.max(0, nextGauge));
    onChange({
      team: activeTeam,
      initialGauge: clamped,
    });
  };

  return (
    <Card
      className={cn(
        "overflow-hidden border-l-[3px] transition-colors",
        activeTeam
          ? "border-l-primary dark:border-l-primary"
          : "border-l-slate-300 dark:border-l-slate-700",
      )}
    >
      <CardHeader className="gap-2 border-b border-border/80 pb-4 dark:border-[var(--border-glass)] sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1.5">
          <CardTitle className="flex items-center gap-2.5 text-base">
            <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-primary/10 text-primary ring-1 ring-primary/20">
              <Link2 className="h-4 w-4" aria-hidden="true" />
            </span>
            部队同步（Synchro）
          </CardTitle>
          <CardDescription>
            从部队目录中选择同步部队并设置初始同步率（0~1000）；关闭后求解与复演请求将不附带 synchro 字段。
          </CardDescription>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {activeTeam ? (
            <>
              <Badge variant="default" className="tabular-nums">
                已启用 · {activeTeam}
              </Badge>
              <Badge
                variant="outline"
                className="tabular-nums dark:border-[var(--border-glass)]"
              >
                初始 {activeGauge}%
              </Badge>
            </>
          ) : (
            <Badge variant="secondary">未启用</Badge>
          )}
        </div>
      </CardHeader>

      <CardContent className="grid gap-4 pt-4 md:grid-cols-[minmax(0,260px)_minmax(0,1fr)] md:items-end">
        <div className="space-y-1.5">
          <Label htmlFor="synchro-team-select">同步部队</Label>
          <Select
            id="synchro-team-select"
            value={activeTeam}
            onChange={(event) => handleTeamChange(event.target.value)}
          >
            <option value="">关闭（不使用部队同步）</option>
            {hasCustomTeam && (
              <option value={activeTeam}>{activeTeam}（自定义/历史预设）</option>
            )}
            {teamOptions.map((team) => (
              <option key={team} value={team}>
                {team}
              </option>
            ))}
          </Select>
        </div>

        <div className="space-y-1.5">
          <Label htmlFor="synchro-initial-gauge">初始同步率（0~1000）</Label>
          <div className="flex flex-wrap items-center gap-2">
            <Input
              id="synchro-initial-gauge"
              type="number"
              inputMode="decimal"
              min={0}
              max={1000}
              step="any"
              disabled={!activeTeam}
              value={gaugeDraft}
              onChange={(event) => {
                const raw = event.target.value;
                setGaugeDraft(raw);
                const parsed = Number(raw);
                if (
                  raw.trim() !== "" &&
                  Number.isFinite(parsed) &&
                  parsed >= 0 &&
                  parsed <= 1000
                ) {
                  applyGauge(parsed);
                }
              }}
              onBlur={() => {
                const parsed = Number(gaugeDraft);
                if (
                  gaugeDraft.trim() === "" ||
                  !Number.isFinite(parsed)
                ) {
                  setGaugeDraft(String(activeGauge));
                  return;
                }
                const clamped = Math.min(1000, Math.max(0, parsed));
                applyGauge(clamped);
                setGaugeDraft(String(clamped));
              }}
              className="h-9 w-28 font-mono tabular-nums disabled:bg-muted/50 disabled:text-muted-foreground disabled:opacity-100 dark:disabled:bg-slate-950/30 dark:disabled:text-slate-300"
            />
            <span className="text-xs text-muted-foreground">%</span>
            <div
              className="flex flex-wrap items-center gap-1"
              role="group"
              aria-label="初始同步率快捷值"
            >
              {GAUGE_PRESETS.map((preset) => (
                <Button
                  key={preset}
                  type="button"
                  size="sm"
                  variant={
                    activeTeam && activeGauge === preset ? "default" : "outline"
                  }
                  disabled={!activeTeam}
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
