import { Check, Search, X } from "lucide-react";
import { useMemo, useState } from "react";

import type {
  AvailableSkillDto,
  CatalogIndexItem,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";

import {
  getSkillSourceBadgeVariant,
  getSkillSourceLabel,
  parsePositiveIntegerId,
} from "./types";

type SkillDisplayItem = {
  id: number;
  name: string;
  label?: string;
  nameZh?: string;
  nameJa?: string;
  spCost?: number;
  maxLevel?: number;
  hitCount?: number;
  targetType?: string;
  source?: string;
  isUnconfirmed: boolean;
};

type SkillSourceFilter = "ALL" | "CHARACTER" | "ORB";

function isOrbSkill(skill: SkillDisplayItem): boolean {
  return (
    !skill.isUnconfirmed && skill.source?.trim().toUpperCase() === "ORB"
  );
}

export type SkillSelectorProps = {
  availableSkills: AvailableSkillDto[];
  catalogSkills: CatalogIndexItem[];
  selectedSkillIds: number[];
  onChange: (skillIds: number[]) => void;
  disabled?: boolean;
  className?: string;
};

function getSkillName(skill: {
  nameZh?: string;
  nameJa?: string;
  label?: string;
}): string {
  return (
    skill.nameZh?.trim() ||
    skill.nameJa?.trim() ||
    skill.label?.trim() ||
    "未命名技能"
  );
}

export function SkillSelector({
  availableSkills,
  catalogSkills,
  selectedSkillIds,
  onChange,
  disabled = false,
  className,
}: SkillSelectorProps) {
  const [query, setQuery] = useState("");
  const [sourceFilter, setSourceFilter] = useState<SkillSourceFilter>("ALL");

  const uniqueSelectedIds = useMemo(
    () => Array.from(new Set(selectedSkillIds)),
    [selectedSkillIds],
  );

  const skillItems = useMemo<SkillDisplayItem[]>(() => {
    const items: SkillDisplayItem[] = [];
    const seenIds = new Set<number>();

    for (const skill of availableSkills) {
      if (skill.id === undefined || seenIds.has(skill.id)) {
        continue;
      }
      seenIds.add(skill.id);
      items.push({
        id: skill.id,
        name: getSkillName(skill),
        label: skill.label,
        nameZh: skill.nameZh,
        nameJa: skill.nameJa,
        spCost: skill.spCost,
        maxLevel: skill.maxLevel,
        hitCount: skill.hitCount,
        targetType: skill.targetType,
        source: skill.source,
        isUnconfirmed: false,
      });
    }

    for (const skillId of uniqueSelectedIds) {
      if (seenIds.has(skillId)) {
        continue;
      }
      const catalogItem = catalogSkills.find(
        (item) => parsePositiveIntegerId(item.id) === skillId,
      );
      seenIds.add(skillId);
      items.push({
        id: skillId,
        name: catalogItem
          ? getSkillName(catalogItem)
          : `技能 #${skillId}`,
        label: catalogItem?.label,
        nameZh: catalogItem?.nameZh,
        nameJa: catalogItem?.nameJa,
        source: undefined,
        isUnconfirmed: true,
      });
    }

    return items;
  }, [availableSkills, catalogSkills, uniqueSelectedIds]);

  const { characterSkills, orbSkills, orderedAllSkills } = useMemo(() => {
    const character: SkillDisplayItem[] = [];
    const orb: SkillDisplayItem[] = [];
    for (const skill of skillItems) {
      if (isOrbSkill(skill)) {
        orb.push(skill);
      } else {
        character.push(skill);
      }
    }
    return {
      characterSkills: character,
      orbSkills: orb,
      orderedAllSkills: [...character, ...orb],
    };
  }, [skillItems]);

  const filteredItems = useMemo(() => {
    const baseItems =
      sourceFilter === "CHARACTER"
        ? characterSkills
        : sourceFilter === "ORB"
          ? orbSkills
          : orderedAllSkills;
    const keyword = query.trim().toLowerCase();
    if (!keyword) {
      return baseItems;
    }
    return baseItems.filter((skill) => {
      const searchableValues = [
        skill.nameZh,
        skill.nameJa,
        skill.label,
        String(skill.id),
      ];
      return searchableValues.some(
        (field) =>
          typeof field === "string" &&
          field.toLowerCase().includes(keyword),
      );
    });
  }, [characterSkills, orbSkills, orderedAllSkills, query, sourceFilter]);

  const filterOptions: readonly {
    value: SkillSourceFilter;
    label: string;
    count: number;
  }[] = [
    { value: "ALL", label: "全部", count: orderedAllSkills.length },
    { value: "CHARACTER", label: "角色技能", count: characterSkills.length },
    { value: "ORB", label: "宝珠技能", count: orbSkills.length },
  ];

  const toggleSkill = (skillId: number) => {
    if (uniqueSelectedIds.includes(skillId)) {
      onChange(uniqueSelectedIds.filter((id) => id !== skillId));
      return;
    }
    onChange([...uniqueSelectedIds, skillId]);
  };

  return (
    <div className={cn("space-y-2", className)}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Badge variant="secondary" className="tabular-nums">
            已选 {uniqueSelectedIds.length} 项
          </Badge>
          {uniqueSelectedIds.some(
            (id) => !availableSkills.some((skill) => skill.id === id),
          ) && (
            <Badge variant="warning">含待确认技能</Badge>
          )}
        </div>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          disabled={disabled || uniqueSelectedIds.length === 0}
          onClick={() => onChange([])}
        >
          <X aria-hidden="true" />
          清空技能
        </Button>
      </div>

      <div
        className="flex flex-wrap items-center gap-1.5"
        role="group"
        aria-label="技能来源筛选"
      >
        {filterOptions.map((option) => {
          const active = sourceFilter === option.value;
          return (
            <Button
              key={option.value}
              type="button"
              size="sm"
              variant={active ? "default" : "outline"}
              disabled={disabled}
              aria-pressed={active}
              onClick={() => setSourceFilter(option.value)}
              className="h-7 px-2.5 text-xs tabular-nums"
            >
              {option.label} ({option.count})
            </Button>
          );
        })}
      </div>

      <div className="relative">
        <Search
          className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
          aria-hidden="true"
        />
        <Input
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          placeholder="搜索技能名称或 ID"
          className="h-9 pl-9"
          disabled={disabled}
          aria-label="搜索携带技能"
        />
      </div>

      {filteredItems.length === 0 ? (
        <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-6 text-center text-sm text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
          {skillItems.length === 0
            ? "选择风格后，将由后端返回该角色可用技能。"
            : query.trim() === ""
              ? "该来源分类下暂无技能。"
              : "没有找到匹配的技能。"}
        </p>
      ) : (
        <div className="max-h-80 space-y-1 overflow-y-auto rounded-lg border border-border/80 bg-background/60 p-1 dark:border-[var(--border-glass)] dark:bg-slate-950/35">
          {filteredItems.map((skill) => {
            const isSelected = uniqueSelectedIds.includes(skill.id);
            return (
              <button
                key={skill.id}
                type="button"
                role="checkbox"
                aria-checked={isSelected}
                disabled={disabled}
                onClick={() => toggleSkill(skill.id)}
                className={cn(
                  "flex w-full items-start gap-3 rounded-md border px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
                  isSelected
                    ? "border-primary/40 bg-accent/85 text-accent-foreground dark:bg-accent/70"
                    : "border-transparent hover:border-border/80 hover:bg-accent/55 dark:hover:bg-accent/45",
                )}
              >
                <span
                  className={cn(
                    "mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded border",
                    isSelected
                      ? "border-primary bg-primary text-primary-foreground"
                      : "border-input bg-background",
                  )}
                  aria-hidden="true"
                >
                  {isSelected && <Check className="h-3 w-3" />}
                </span>
                <span className="min-w-0 flex-1 space-y-1">
                  <span className="flex flex-wrap items-center gap-1.5">
                    <span className="font-medium">{skill.name}</span>
                    <Badge variant="secondary" className="tabular-nums">
                      ID {skill.id}
                    </Badge>
                    {!skill.isUnconfirmed && skill.source && (
                      <Badge variant={getSkillSourceBadgeVariant(skill.source)}>
                        {getSkillSourceLabel(skill.source)}
                      </Badge>
                    )}
                    {skill.isUnconfirmed && (
                      <Badge variant="warning">待确认 / 已选</Badge>
                    )}
                  </span>
                  <span className="flex flex-wrap gap-x-3 gap-y-0.5 text-xs tabular-nums text-muted-foreground dark:text-slate-300">
                    {skill.nameZh && <span>中文：{skill.nameZh}</span>}
                    {skill.nameJa && <span>日文：{skill.nameJa}</span>}
                    {skill.label && <span>标签：{skill.label}</span>}
                    {skill.spCost !== undefined && (
                      <span>SP {skill.spCost}</span>
                    )}
                    {skill.hitCount !== undefined && (
                      <span>命中 {skill.hitCount}</span>
                    )}
                    {skill.maxLevel !== undefined && (
                      <span>最大等级 {skill.maxLevel}</span>
                    )}
                    {skill.targetType && (
                      <span>目标 {skill.targetType}</span>
                    )}
                  </span>
                </span>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
