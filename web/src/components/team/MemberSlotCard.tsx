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
  getStyleDisplayName,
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

function getComputedValue(
  rowKey: (typeof STAT_ROWS)[number]["key"],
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
  rowKey: (typeof STAT_ROWS)[number]["key"],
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
  const isConfigured = (member.styleId ?? 0) > 0;
  const rowLabel = slotIndex < 3 ? "前排" : "后排";
  const limitBreak = member.limitBreak ?? 0;
  const level = member.level ?? 100;
  const skillCount = member.skillIds?.length ?? 0;
  const characterLabel = memberStat?.characterLabel?.trim();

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
            <Badge variant="outline">Lv.{level}</Badge>
            <Badge variant="secondary">技能 {skillCount}</Badge>
          </div>
        </div>
      </CardHeader>

      <CardContent className="p-4 pt-0">
        <div className="grid grid-cols-2 gap-2 rounded-lg bg-muted/45 p-3">
          {STAT_ROWS.map((row) => {
            const computedValue = getComputedValue(row.key, memberStat);
            const finalValue = getFinalValue(row.key, memberStat);
            const isOverridden =
              isConfigured && member.overrides?.[row.key] !== undefined;
            const displayValue = isConfigured ? finalValue : undefined;

            return (
              <div
                key={row.key}
                className={cn(
                  "flex items-center justify-between gap-2 rounded-md px-1.5 py-1 text-xs",
                  isOverridden &&
                    "bg-warning/15 text-foreground ring-1 ring-warning/50",
                )}
              >
                <span className="flex items-center gap-1 text-muted-foreground">
                  {row.label}
                  {isOverridden && (
                    <Badge
                      variant="warning"
                      className="px-1.5 py-0 text-[10px]"
                      title={`后端计算值：${formatStatValue(computedValue)}`}
                    >
                      覆盖
                    </Badge>
                  )}
                </span>
                <span
                  className={cn(
                    "font-mono font-semibold",
                    isOverridden && "text-warning-foreground",
                  )}
                  title={
                    isOverridden
                      ? `后端计算值：${formatStatValue(computedValue)}`
                      : undefined
                  }
                >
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
