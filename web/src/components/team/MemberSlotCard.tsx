import { Edit3, Trash2, UserRound } from "lucide-react";

import type {
  CatalogIndexResponse,
  MemberStatResponse,
  PartyMemberRequest,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { cn } from "@/lib/utils";

import {
  RESOURCE_STAT_ROWS,
  SIX_STAT_ROWS,
  findStyleItem,
  formatStatValue,
  getMissingManualStatLabels,
  getRoleAbilityShortLabel,
  getStyleDisplayName,
  isMemberConfigured,
} from "./types";

export type MemberSlotCardProps = {
  slotIndex: number;
  member: PartyMemberRequest;
  memberStat?: MemberStatResponse;
  catalog?: CatalogIndexResponse;
  selected: boolean;
  onSelect: (slotIndex: number) => void;
  onClear: (slotIndex: number) => void;
};

export function MemberSlotCard({
  slotIndex,
  member,
  memberStat,
  catalog,
  selected,
  onSelect,
  onClear,
}: MemberSlotCardProps) {
  const styleItem = findStyleItem(catalog?.styles, member.styleId);
  const styleName = getStyleDisplayName(styleItem, member.styleId);
  const isConfigured = isMemberConfigured(member);
  const missingStatLabels = isConfigured
    ? getMissingManualStatLabels(member)
    : [];
  const isFront = slotIndex < 3;
  const rowLabel = isFront ? "前排" : "后排";
  const leftAccentClassName =
    selected || isFront
      ? "border-l-primary dark:border-l-primary"
      : "border-l-slate-400/80 dark:border-l-slate-500";
  const limitBreak = member.limitBreak ?? 0;
  const skillCount = member.skillIds?.length ?? 0;
  const accessoryCount = member.accessoryIds?.length ?? 0;
  const hasSupportSkill =
    typeof member.supportSkillId === "number" && member.supportSkillId > 0;
  const latentCount = member.latentAbilityIds?.length ?? 0;
  const masterCount = member.masterPassiveIds?.length ?? 0;
  const odEarringPercent = member.odEarringPercent ?? 0;
  const breakNecklace = member.breakNecklace === true;
  const initialSpBonus = member.initialSpBonus ?? 0;
  const roleAbility = memberStat?.roleAbility;
  const hasDamageLimiterOrb = memberStat?.hasDamageLimiterOrb === true;
  const characterLabel =
    memberStat?.characterLabel?.trim() || member.characterLabel?.trim();

  return (
    <Card
      role="button"
      tabIndex={0}
      aria-pressed={selected}
      aria-label={`编辑槽位 ${slotIndex + 1}`}
      onClick={() => onSelect(slotIndex)}
      onKeyDown={(event) => {
        if (event.target !== event.currentTarget) {
          return;
        }
        if (event.key === "Enter" || event.key === " ") {
          event.preventDefault();
          onSelect(slotIndex);
        }
      }}
      className={cn(
        "group cursor-pointer overflow-hidden border-l-[3px] transition-all duration-200 hover:border-primary/60 hover:shadow-card focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring dark:hover:border-primary/50",
        selected
          ? "border-primary ring-2 ring-primary/25 shadow-md dark:border-primary dark:ring-primary/35"
          : leftAccentClassName,
        !isConfigured &&
          "border-dashed bg-muted/20 [border-left-style:solid] dark:bg-card/60",
      )}
    >
      <CardHeader
        className={cn(
          "space-y-2 p-4 pb-3",
          isFront
            ? isConfigured
              ? "bg-gradient-to-r from-primary/10 via-primary/[0.04] to-transparent"
              : "bg-gradient-to-r from-primary/[0.045] via-transparent to-transparent"
            : isConfigured
              ? "bg-gradient-to-r from-muted/70 via-muted/30 to-transparent"
              : "bg-gradient-to-r from-muted/45 via-muted/20 to-transparent dark:from-muted/30",
        )}
      >
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Badge variant={isFront ? "default" : "secondary"}>
              {rowLabel}
            </Badge>
            <span className="text-sm font-semibold tabular-nums">
              槽位 {slotIndex + 1}
            </span>
          </div>
          <div className="flex items-center gap-1">
            <Button
              type="button"
              variant="ghost"
              size="icon"
              className="h-8 w-8"
              aria-label={`编辑槽位 ${slotIndex + 1}`}
              title="编辑槽位"
              onClick={(event) => {
                event.stopPropagation();
                onSelect(slotIndex);
              }}
            >
              <Edit3 aria-hidden="true" />
            </Button>
            <Button
              type="button"
              variant="ghost"
              size="icon"
              className="h-8 w-8 text-muted-foreground hover:text-destructive dark:hover:text-red-300"
              aria-label={`清空槽位 ${slotIndex + 1}`}
              title="清空槽位"
              disabled={!isConfigured}
              onClick={(event) => {
                event.stopPropagation();
                onClear(slotIndex);
              }}
            >
              <Trash2 aria-hidden="true" />
            </Button>
          </div>
        </div>

        <div className="space-y-1.5">
          <p
            className={cn(
              "line-clamp-2 text-[15px] font-semibold leading-snug",
              !isConfigured && "text-muted-foreground dark:text-slate-400",
            )}
            title={styleName}
          >
            {styleName}
          </p>
          <div className="flex flex-wrap items-center gap-1">
            {characterLabel && (
              <Badge variant="outline">
                <UserRound className="h-3 w-3" aria-hidden="true" />
                {characterLabel}
              </Badge>
            )}
            <Badge variant="outline" className="tabular-nums">
              LB{limitBreak}
            </Badge>
            <Badge variant="secondary" className="tabular-nums">
              技能 {skillCount}
            </Badge>
            {accessoryCount > 0 && (
              <Badge variant="outline" className="tabular-nums">
                饰品 {accessoryCount}
              </Badge>
            )}
            {(hasSupportSkill || latentCount > 0 || masterCount > 0) && (
              <Badge variant="outline" className="tabular-nums">
                共{hasSupportSkill ? 1 : 0}/潜{latentCount}/精{masterCount}
              </Badge>
            )}
            {initialSpBonus !== 0 && (
              <Badge variant="success" className="tabular-nums">
                SP {initialSpBonus > 0 ? `+${initialSpBonus}` : initialSpBonus}
              </Badge>
            )}
            {odEarringPercent > 0 && (
              <Badge variant="default" className="tabular-nums">
                OD {odEarringPercent}%
              </Badge>
            )}
            {breakNecklace && <Badge variant="outline">破坏项链</Badge>}
            {roleAbility && (
              <Badge
                variant={roleAbility.supportedInSimulator ? "default" : "warning"}
                title={roleAbility.nameZh || roleAbility.nameJa || roleAbility.label}
              >
                {getRoleAbilityShortLabel(
                  roleAbility.label,
                  roleAbility.nameZh ?? roleAbility.nameJa,
                )}
              </Badge>
            )}
            {hasDamageLimiterOrb && (
              <Badge variant="warning" className="tabular-nums">
                1伤宝珠
              </Badge>
            )}
            {missingStatLabels.length > 0 && (
              <Badge
                variant="warning"
                title={`待填写或修正：${missingStatLabels.join("、")}`}
              >
                待填面板
              </Badge>
            )}
          </div>
        </div>
      </CardHeader>

      <CardContent className="p-4 pt-0">
        <div className="rounded-lg border border-border/70 bg-muted/40 p-2.5 dark:border-[var(--border-glass)] dark:bg-slate-950/35">
          <div className="grid grid-cols-2 gap-x-2 gap-y-1">
            {SIX_STAT_ROWS.map((row) => {
              const displayValue = isConfigured ? member[row.key] : undefined;
              const isInvalid =
                typeof displayValue === "number" &&
                (!Number.isFinite(displayValue) || displayValue < 0);

              return (
                <div
                  key={row.key}
                  className={cn(
                    "flex min-w-0 items-center justify-between gap-2 rounded-md px-1.5 py-1 text-xs",
                    isInvalid
                      ? "bg-destructive/10 text-destructive ring-1 ring-destructive/40 dark:text-red-300"
                      : "text-foreground",
                  )}
                >
                  <span
                    className={cn(
                      "truncate",
                      isInvalid
                        ? "text-destructive dark:text-red-300"
                        : "text-muted-foreground",
                    )}
                  >
                    {row.label}
                  </span>
                  <span className="font-mono font-semibold tabular-nums">
                    {formatStatValue(displayValue)}
                  </span>
                </div>
              );
            })}
          </div>

          <div className="mt-2 grid grid-cols-2 gap-2 border-t border-border/70 pt-2 dark:border-[var(--border-glass)]">
            {RESOURCE_STAT_ROWS.map((row) => {
              const displayValue = isConfigured ? member[row.key] : undefined;
              const isInvalid =
                typeof displayValue === "number" &&
                (!Number.isFinite(displayValue) || displayValue < 0);

              return (
                <div
                  key={row.key}
                  className={cn(
                    "flex min-w-0 items-center justify-between gap-2 rounded-md px-2 py-1.5",
                    isInvalid
                      ? "bg-destructive/10 text-destructive ring-1 ring-destructive/40 dark:text-red-300"
                      : "bg-background/50 text-foreground dark:bg-white/[0.03]",
                  )}
                >
                  <span
                    className={cn(
                      "text-[11px] font-medium tracking-wide",
                      isInvalid
                        ? "text-destructive dark:text-red-300"
                        : "text-muted-foreground",
                    )}
                  >
                    {row.label}
                  </span>
                  <span className="font-mono text-[13px] font-semibold tabular-nums">
                    {formatStatValue(displayValue)}
                  </span>
                </div>
              );
            })}
          </div>
        </div>
      </CardContent>
    </Card>
  );
}
