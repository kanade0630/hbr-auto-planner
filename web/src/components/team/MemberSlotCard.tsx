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
  STAT_ROWS,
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
  const rowLabel = slotIndex < 3 ? "前排" : "后排";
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
        "cursor-pointer transition-all hover:border-primary/60 hover:shadow-md focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
        selected && "border-primary ring-2 ring-primary/20",
      )}
    >
      <CardHeader className="space-y-2 p-4 pb-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Badge variant={slotIndex < 3 ? "default" : "secondary"}>
              {rowLabel}
            </Badge>
            <span className="text-sm font-semibold">槽位 {slotIndex + 1}</span>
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
              className="h-8 w-8 text-muted-foreground hover:text-destructive"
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
              "line-clamp-2 font-semibold leading-snug",
              !isConfigured && "text-muted-foreground",
            )}
            title={styleName}
          >
            {styleName}
          </p>
          <div className="flex flex-wrap items-center gap-1.5">
            {characterLabel && (
              <Badge variant="outline">
                <UserRound className="h-3 w-3" aria-hidden="true" />
                {characterLabel}
              </Badge>
            )}
            <Badge variant="outline">LB{limitBreak}</Badge>
            <Badge variant="secondary">技能 {skillCount}</Badge>
            {accessoryCount > 0 && (
              <Badge variant="outline">饰品 {accessoryCount}</Badge>
            )}
            {(hasSupportSkill || latentCount > 0 || masterCount > 0) && (
              <Badge variant="outline">
                共{hasSupportSkill ? 1 : 0}/潜{latentCount}/精{masterCount}
              </Badge>
            )}
            {initialSpBonus !== 0 && (
              <Badge variant="success">
                SP {initialSpBonus > 0 ? `+${initialSpBonus}` : initialSpBonus}
              </Badge>
            )}
            {odEarringPercent > 0 && (
              <Badge variant="default">OD {odEarringPercent}%</Badge>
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
            {hasDamageLimiterOrb && <Badge variant="warning">1伤宝珠</Badge>}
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
        <div className="grid grid-cols-2 gap-2 rounded-lg bg-muted/45 p-3">
          {STAT_ROWS.map((row) => {
            const displayValue = isConfigured ? member[row.key] : undefined;
            const isInvalid =
              typeof displayValue === "number" &&
              (!Number.isFinite(displayValue) || displayValue < 0);

            return (
              <div
                key={row.key}
                className={cn(
                  "flex items-center justify-between gap-2 rounded-md px-1.5 py-1 text-xs",
                  isInvalid &&
                    "bg-destructive/10 text-destructive ring-1 ring-destructive/40",
                )}
              >
                <span className="text-muted-foreground">{row.label}</span>
                <span className="font-mono font-semibold">
                  {formatStatValue(displayValue)}
                </span>
              </div>
            );
          })}
        </div>
      </CardContent>
    </Card>
  );
}
