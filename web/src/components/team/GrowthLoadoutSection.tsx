import {
  AlertTriangle,
  Check,
  ChevronDown,
  ChevronUp,
  Search,
  Shield,
  Sparkles,
  X,
} from "lucide-react";
import { useEffect, useMemo, useState } from "react";

import type {
  CatalogAccessoryDto,
  CatalogGrowthResponse,
  CatalogLatentAbilityDto,
  CatalogPassiveOptionDto,
  CatalogRoleAbilityDto,
  CatalogSupportSkillDto,
  MemberStatResponse,
  PartyMemberRequest,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { cn } from "@/lib/utils";

import {
  formatPassiveTimingLabel,
  formatSelectableElementLabel,
  formatStatBonusSummary,
  getLocalizedItemDescription,
  getLocalizedItemName,
  getRoleAbilityShortLabel,
} from "./types";

type AccessoryFilterMode = "ALL" | "SELECTED" | "LIMITER" | "DRIVE" | "SP" | "ORB";

const ACCESSORY_LIST_LIMIT = 80;

export type GrowthLoadoutSectionProps = {
  slotIndex: number;
  member: PartyMemberRequest;
  memberStat?: MemberStatResponse;
  growthCatalog?: CatalogGrowthResponse;
  growthLoading?: boolean;
  growthError?: string | null;
  onUpdate: (patch: Partial<PartyMemberRequest>) => void;
};

function getRoleAbilityMechanicHint(roleAbility: CatalogRoleAbilityDto): string {
  switch (roleAbility.label) {
    case "RoleAbility.MTsukishiro08.1":
      return "神威状态：可在时间轴中主动激活并强化输出能力。";
    case "RoleAbility.HNaruse03.1":
      return "沉浸状态：可在时间轴行动中选择雷/光/暗属性。";
    case "RoleAbility.HNaruse03.2":
      return "鬼神机制：随战斗条件自动生效的常驻/触发型角色能力。";
    case "RoleAbility.STezuka03.1":
    case "RoleAbility.EmaB03.1":
    case "RoleAbility.EmaC03.1":
    case "RoleAbility.EmaD03.1":
      return "总攻击机制：支持标记激活，当前仿真器尚未完全接入。";
    default:
      return "";
  }
}

function formatCategoryLabel(raw?: string): string {
  const trimmed = raw?.trim();
  if (!trimmed) {
    return "未分类";
  }
  return trimmed.replace(/\s*\n+\s*/g, " / ");
}

function isOrbAccessory(item: CatalogAccessoryDto): boolean {
  return (
    (item.orbSkillNames?.length ?? 0) > 0 ||
    (item.category ?? "").includes("オーブボス")
  );
}

/**
 * 养成与机制装配（P3）区块：额外初始 SP、饰品装配、共鸣技能、潜能能力、角色精通被动与角色能力摘要。
 */
export function GrowthLoadoutSection({
  slotIndex,
  member,
  memberStat,
  growthCatalog,
  growthLoading = false,
  growthError = null,
  onUpdate,
}: GrowthLoadoutSectionProps) {
  const initialSpBonus = member.initialSpBonus ?? 0;
  const odEarringEnabled = (member.odEarringPercent ?? 0) > 0;
  const selectedAccessoryIds = useMemo(
    () => Array.from(new Set(member.accessoryIds ?? [])),
    [member.accessoryIds],
  );
  const selectedLatentIds = useMemo(
    () => Array.from(new Set(member.latentAbilityIds ?? [])),
    [member.latentAbilityIds],
  );
  const selectedMasterIds = useMemo(
    () => Array.from(new Set(member.masterPassiveIds ?? [])),
    [member.masterPassiveIds],
  );
  const selectedSupportSkillId = member.supportSkillId;

  const [spDraft, setSpDraft] = useState(String(initialSpBonus));
  const [accessoryQuery, setAccessoryQuery] = useState("");
  const [accessoryFilter, setAccessoryFilter] =
    useState<AccessoryFilterMode>("ALL");
  const [accessoryCategory, setAccessoryCategory] = useState("ALL");
  const [supportQuery, setSupportQuery] = useState("");
  const [latentQuery, setLatentQuery] = useState("");
  const [accessoryExpanded, setAccessoryExpanded] = useState(true);
  const [supportExpanded, setSupportExpanded] = useState(true);
  const [latentExpanded, setLatentExpanded] = useState(true);

  useEffect(() => {
    setSpDraft(String(initialSpBonus));
  }, [initialSpBonus]);

  const spTrimmed = spDraft.trim();
  const parsedSpDraft = spTrimmed === "" ? 0 : Number(spTrimmed);
  const isSpInvalid =
    spTrimmed !== "" &&
    spTrimmed !== "-" &&
    (!Number.isFinite(parsedSpDraft) || !Number.isInteger(parsedSpDraft));

  // 饰品目录与筛选索引
  const accessories = growthCatalog?.accessories ?? [];
  const accessoryById = useMemo(() => {
    const map = new Map<number, CatalogAccessoryDto>();
    for (const item of accessories) {
      if (item.id !== undefined) {
        map.set(item.id, item);
      }
    }
    return map;
  }, [accessories]);

  const accessoryCategories = useMemo(() => {
    const seen = new Set<string>();
    for (const item of accessories) {
      const cat = item.category?.trim();
      if (cat) {
        seen.add(cat);
      }
    }
    return Array.from(seen).sort((left, right) => left.localeCompare(right));
  }, [accessories]);

  const accessoryCounts = useMemo(() => {
    let limiter = 0;
    let drive = 0;
    let sp = 0;
    let orb = 0;
    for (const item of accessories) {
      if (item.hasForceOneDamage) limiter += 1;
      if (item.driveEarring) drive += 1;
      if ((item.statBonuses?.Sp ?? 0) > 0) sp += 1;
      if (isOrbAccessory(item)) orb += 1;
    }
    return {
      all: accessories.length,
      selected: selectedAccessoryIds.length,
      limiter,
      drive,
      sp,
      orb,
    };
  }, [accessories, selectedAccessoryIds.length]);

  const filteredAccessories = useMemo(() => {
    const keyword = accessoryQuery.trim().toLowerCase();
    const selectedSet = new Set(selectedAccessoryIds);

    return accessories.filter((item) => {
      if (item.id === undefined) {
        return false;
      }
      if (accessoryFilter === "SELECTED" && !selectedSet.has(item.id)) {
        return false;
      }
      if (accessoryFilter === "LIMITER" && !item.hasForceOneDamage) {
        return false;
      }
      if (accessoryFilter === "DRIVE" && !item.driveEarring) {
        return false;
      }
      if (accessoryFilter === "SP" && !((item.statBonuses?.Sp ?? 0) > 0)) {
        return false;
      }
      if (accessoryFilter === "ORB" && !isOrbAccessory(item)) {
        return false;
      }
      if (
        accessoryCategory !== "ALL" &&
        (item.category?.trim() ?? "") !== accessoryCategory
      ) {
        return false;
      }
      if (!keyword) {
        return true;
      }
      const haystack = [
        item.nameZh,
        item.nameJa,
        item.label,
        String(item.id),
        item.highestRandomPassiveName,
        ...(item.fixedPassiveNames ?? []),
        ...(item.orbSkillNames ?? []),
      ];
      return haystack.some(
        (field) =>
          typeof field === "string" && field.toLowerCase().includes(keyword),
      );
    });
  }, [
    accessories,
    accessoryCategory,
    accessoryFilter,
    accessoryQuery,
    selectedAccessoryIds,
  ]);

  const visibleAccessories = useMemo(
    () => filteredAccessories.slice(0, ACCESSORY_LIST_LIMIT),
    [filteredAccessories],
  );

  // 共鸣技能列表（高亮风格默认 resonanceLabel）
  const supportSkills = growthCatalog?.supportSkills ?? [];
  const resonanceLabel = memberStat?.resonanceLabel?.trim() ?? "";

  const defaultResonanceSkill = useMemo<CatalogSupportSkillDto | undefined>(() => {
    if (!resonanceLabel) {
      return undefined;
    }
    return supportSkills.find(
      (item) => item.label?.trim() === resonanceLabel,
    );
  }, [resonanceLabel, supportSkills]);

  const filteredSupportSkills = useMemo(() => {
    const keyword = supportQuery.trim().toLowerCase();
    const matched = supportSkills.filter((skill) => {
      if (!keyword) {
        return true;
      }
      const fields = [
        skill.nameZh,
        skill.nameJa,
        skill.label,
        skill.descriptionZh,
        skill.descriptionJa,
        String(skill.id ?? ""),
      ];
      return fields.some(
        (field) =>
          typeof field === "string" && field.toLowerCase().includes(keyword),
      );
    });
    // 默认共鸣技能与当前已选项置顶
    return [...matched].sort((left, right) => {
      const leftDefault =
        resonanceLabel !== "" && left.label?.trim() === resonanceLabel ? 1 : 0;
      const rightDefault =
        resonanceLabel !== "" && right.label?.trim() === resonanceLabel ? 1 : 0;
      if (leftDefault !== rightDefault) {
        return rightDefault - leftDefault;
      }
      const leftSelected = left.id === selectedSupportSkillId ? 1 : 0;
      const rightSelected = right.id === selectedSupportSkillId ? 1 : 0;
      if (leftSelected !== rightSelected) {
        return rightSelected - leftSelected;
      }
      return (left.id ?? 0) - (right.id ?? 0);
    });
  }, [resonanceLabel, selectedSupportSkillId, supportQuery, supportSkills]);

  // 潜能能力列表（优先使用 memberStat.availableLatentAbilities）
  const latentAbilities = useMemo<CatalogLatentAbilityDto[]>(() => {
    if (memberStat?.availableLatentAbilities) {
      return memberStat.availableLatentAbilities;
    }
    return growthCatalog?.latentAbilities ?? [];
  }, [growthCatalog?.latentAbilities, memberStat?.availableLatentAbilities]);

  const { recommendedLatents, generalLatents, latentById } = useMemo(() => {
    const recommended: CatalogLatentAbilityDto[] = [];
    const general: CatalogLatentAbilityDto[] = [];
    const map = new Map<number, CatalogLatentAbilityDto>();
    const keyword = latentQuery.trim().toLowerCase();

    for (const item of latentAbilities) {
      if (item.id !== undefined) {
        map.set(item.id, item);
      }
      if (keyword) {
        const fields = [
          item.nameZh,
          item.nameJa,
          item.label,
          item.descriptionZh,
          item.descriptionJa,
          String(item.id ?? ""),
        ];
        if (
          !fields.some(
            (field) =>
              typeof field === "string" &&
              field.toLowerCase().includes(keyword),
          )
        ) {
          continue;
        }
      }
      if (item.recommended) {
        recommended.push(item);
      } else {
        general.push(item);
      }
    }
    return {
      recommendedLatents: recommended,
      generalLatents: general,
      latentById: map,
    };
  }, [latentAbilities, latentQuery]);

  // 角色精通被动
  const masterPassives = useMemo<CatalogPassiveOptionDto[]>(
    () => memberStat?.availableMasterPassives ?? [],
    [memberStat?.availableMasterPassives],
  );
  const masterPassiveById = useMemo(() => {
    const map = new Map<number, CatalogPassiveOptionDto>();
    for (const item of masterPassives) {
      if (item.id !== undefined) {
        map.set(item.id, item);
      }
    }
    return map;
  }, [masterPassives]);

  const roleAbility = memberStat?.roleAbility;
  const hasDamageLimiterOrb = memberStat?.hasDamageLimiterOrb === true;
  const roleHint = roleAbility ? getRoleAbilityMechanicHint(roleAbility) : "";

  const toggleAccessory = (id: number) => {
    if (selectedAccessoryIds.includes(id)) {
      onUpdate({
        accessoryIds: selectedAccessoryIds.filter((item) => item !== id),
      });
      return;
    }
    onUpdate({ accessoryIds: [...selectedAccessoryIds, id] });
  };

  const toggleLatent = (id: number) => {
    if (selectedLatentIds.includes(id)) {
      onUpdate({
        latentAbilityIds: selectedLatentIds.filter((item) => item !== id),
      });
      return;
    }
    onUpdate({ latentAbilityIds: [...selectedLatentIds, id] });
  };

  const toggleMasterPassive = (id: number) => {
    if (selectedMasterIds.includes(id)) {
      onUpdate({
        masterPassiveIds: selectedMasterIds.filter((item) => item !== id),
      });
      return;
    }
    onUpdate({ masterPassiveIds: [...selectedMasterIds, id] });
  };

  const accessoryFilterOptions: readonly {
    value: AccessoryFilterMode;
    label: string;
    count: number;
  }[] = [
    { value: "ALL", label: "全部", count: accessoryCounts.all },
    { value: "SELECTED", label: "已选", count: accessoryCounts.selected },
    { value: "LIMITER", label: "制约宝玉", count: accessoryCounts.limiter },
    { value: "DRIVE", label: "DRIVE", count: accessoryCounts.drive },
    { value: "SP", label: "SP 加成", count: accessoryCounts.sp },
    { value: "ORB", label: "宝珠", count: accessoryCounts.orb },
  ];

  const renderLatentOption = (item: CatalogLatentAbilityDto) => {
    const id = item.id;
    if (id === undefined) {
      return null;
    }
    const isSelected = selectedLatentIds.includes(id);
    const name = getLocalizedItemName(item, `潜能 #${id}`);
    const desc = getLocalizedItemDescription(item);
    const timingLabel = formatPassiveTimingLabel(item.timing);

    return (
      <button
        key={id}
        type="button"
        role="checkbox"
        aria-checked={isSelected}
        onClick={() => toggleLatent(id)}
        className={cn(
          "flex w-full items-start gap-2.5 rounded-md border px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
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
            <span className="text-sm font-medium">{name}</span>
            <Badge variant="secondary" className="tabular-nums">
              ID {id}
            </Badge>
            {item.recommended && (
              <Badge variant="default">风格推荐</Badge>
            )}
            {timingLabel && (
              <Badge variant="outline">{timingLabel}</Badge>
            )}
            {item.limit !== undefined && item.limit > 0 && (
              <Badge variant="outline" className="tabular-nums">
                限 {item.limit} 次
              </Badge>
            )}
          </span>
          {desc && (
            <span className="block text-xs text-muted-foreground dark:text-slate-300">
              {desc}
            </span>
          )}
        </span>
      </button>
    );
  };

  return (
    <section className="space-y-4 rounded-xl border border-border/80 bg-muted/15 p-4 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
      <div>
        <h4 className="text-sm font-semibold tabular-nums">
          养成与机制装配（P3）
        </h4>
        <p className="text-xs text-muted-foreground">
          配置额外初始 SP、饰品、共鸣技能、潜能能力与角色精通被动；切换风格时会清空共鸣、潜能与精通选择。
        </p>
      </div>

      {/* 角色能力与机制摘要条 */}
      <div className="space-y-2 rounded-xl border border-border/80 bg-card/60 p-3.5 text-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/20">
        <div className="flex flex-wrap items-center gap-2">
          <span className="flex items-center gap-1.5 text-xs font-semibold text-foreground">
            <Sparkles className="h-3.5 w-3.5 text-primary" aria-hidden="true" />
            角色能力与机制摘要：
          </span>
          {roleAbility ? (
            <>
              <Badge variant="default">
                {getRoleAbilityShortLabel(
                  roleAbility.label,
                  roleAbility.nameZh ?? roleAbility.nameJa,
                )}
              </Badge>
              <span className="text-xs font-medium">
                {getLocalizedItemName(roleAbility, roleAbility.label ?? "角色能力")}
              </span>
              {roleAbility.supportedInSimulator ? (
                <Badge variant="success">已接入仿真器</Badge>
              ) : (
                <Badge variant="warning">暂未接入仿真器</Badge>
              )}
              {roleAbility.activatable && (
                <Badge variant="outline">可手动激活</Badge>
              )}
              {(roleAbility.selectableElements?.length ?? 0) > 0 && (
                <div className="flex flex-wrap items-center gap-1">
                  <span className="text-xs text-muted-foreground">可选属性：</span>
                  {roleAbility.selectableElements?.map((el) => (
                    <Badge key={el} variant="secondary">
                      {formatSelectableElementLabel(el)}
                    </Badge>
                  ))}
                </div>
              )}
            </>
          ) : (
            <span className="text-xs text-muted-foreground">
              当前风格暂无特殊角色能力
            </span>
          )}
          {hasDamageLimiterOrb && (
            <Badge variant="warning" className="tabular-nums">
              <Shield className="h-3 w-3" aria-hidden="true" />
              伤害值限制（1 伤）宝珠
            </Badge>
          )}
        </div>
        {roleAbility && (roleHint || getLocalizedItemDescription(roleAbility)) && (
          <p className="text-xs text-muted-foreground dark:text-slate-300">
            {roleHint}
            {roleHint && getLocalizedItemDescription(roleAbility) ? " " : ""}
            {getLocalizedItemDescription(roleAbility)}
          </p>
        )}
      </div>

      {growthError && (
        <div className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/5 px-3 py-2 text-xs text-destructive dark:border-destructive/50 dark:bg-destructive/10 dark:text-red-300">
          <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
          <span>养成目录加载失败：{growthError}</span>
        </div>
      )}

      {growthLoading && (
        <p className="text-xs text-muted-foreground dark:text-slate-300">
          正在加载养成目录数据…
        </p>
      )}

      {/* 额外初始 SP */}
      <div className="grid gap-3 rounded-xl border border-border/80 bg-card/60 p-3.5 dark:border-[var(--border-glass)] dark:bg-slate-950/20 sm:grid-cols-[200px_minmax(0,1fr)] sm:items-center">
        <div className="space-y-1.5">
          <Label htmlFor={`slot-${slotIndex}-initial-sp-bonus`}>
            额外初始 SP
          </Label>
          <Input
            id={`slot-${slotIndex}-initial-sp-bonus`}
            type="number"
            inputMode="numeric"
            step={1}
            value={spDraft}
            aria-invalid={isSpInvalid}
            onChange={(event) => {
              const raw = event.target.value;
              setSpDraft(raw);
              if (raw.trim() === "") {
                onUpdate({ initialSpBonus: 0 });
                return;
              }
              const parsed = Number(raw);
              if (Number.isFinite(parsed) && Number.isInteger(parsed)) {
                onUpdate({ initialSpBonus: parsed });
              }
            }}
            onBlur={() => setSpDraft(String(initialSpBonus))}
            className={cn(
              "h-9 font-mono tabular-nums",
              isSpInvalid && "border-destructive focus-visible:ring-destructive",
            )}
          />
          {isSpInvalid && (
            <p className="text-[11px] text-destructive dark:text-red-300">
              请输入整数
            </p>
          )}
        </div>
        <div className="space-y-1.5">
          <p className="text-xs text-muted-foreground">
            用于在装备与共鸣之外补充初始 SP 修正（如 +2 / +3）；默认为 0。
          </p>
          <div className="flex flex-wrap items-center gap-1.5">
            {[0, 1, 2, 3, 5].map((preset) => (
              <Button
                key={preset}
                type="button"
                size="sm"
                variant={initialSpBonus === preset ? "default" : "outline"}
                className="h-7 px-2.5 font-mono text-xs tabular-nums"
                onClick={() => onUpdate({ initialSpBonus: preset })}
              >
                {preset === 0 ? "0" : `+${preset}`}
              </Button>
            ))}
          </div>
        </div>
      </div>

      {/* 饰品装配 */}
      <div className="space-y-3 rounded-xl border border-border/80 bg-card/60 p-3.5 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant="ghost"
              size="icon"
              className="h-7 w-7 shrink-0"
              aria-expanded={accessoryExpanded}
              aria-controls={`slot-${slotIndex}-accessory-panel`}
              aria-label={accessoryExpanded ? "收起饰品装配" : "展开饰品装配"}
              onClick={() => setAccessoryExpanded((expanded) => !expanded)}
            >
              {accessoryExpanded ? (
                <ChevronUp aria-hidden="true" />
              ) : (
                <ChevronDown aria-hidden="true" />
              )}
            </Button>
            <h5 className="text-sm font-semibold">饰品装配</h5>
            <Badge variant="secondary" className="tabular-nums">
              已选 {selectedAccessoryIds.length} 项
            </Badge>
            {odEarringEnabled && (
              <Badge variant="warning">OD 耳环已启用，DRIVE 被动自动去重</Badge>
            )}
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={selectedAccessoryIds.length === 0}
            onClick={() => onUpdate({ accessoryIds: [] })}
          >
            <X aria-hidden="true" />
            清空饰品
          </Button>
        </div>

        <div
          id={`slot-${slotIndex}-accessory-panel`}
          hidden={!accessoryExpanded}
          className="space-y-3"
        >
          {selectedAccessoryIds.length > 0 && (
            <div className="flex flex-wrap items-center gap-1.5">
              {selectedAccessoryIds.map((id) => {
                const acc = accessoryById.get(id);
                return (
                  <Badge
                    key={id}
                    variant={acc?.driveEarring ? "warning" : "outline"}
                    className="gap-1 pr-1 tabular-nums"
                  >
                    <span>
                      {acc
                        ? getLocalizedItemName(acc, `饰品 #${id}`)
                        : `饰品 #${id}`}
                    </span>
                    {acc?.driveEarring && (
                      <span className="text-[10px] opacity-80">DRIVE</span>
                    )}
                    <button
                      type="button"
                      aria-label={`移除饰品 ${id}`}
                      className="rounded-full p-0.5 transition-colors hover:bg-foreground/10 dark:hover:bg-white/15"
                      onClick={() => toggleAccessory(id)}
                    >
                      <X className="h-3 w-3" />
                    </button>
                  </Badge>
                );
              })}
            </div>
          )}

          <div
            className="flex flex-wrap items-center gap-1.5"
            role="group"
            aria-label="饰品机制筛选"
          >
            {accessoryFilterOptions.map((option) => {
              const active = accessoryFilter === option.value;
              return (
                <Button
                  key={option.value}
                  type="button"
                  size="sm"
                  variant={active ? "default" : "outline"}
                  aria-pressed={active}
                  onClick={() => setAccessoryFilter(option.value)}
                  className="h-7 px-2.5 text-xs tabular-nums"
                >
                  {option.label} ({option.count})
                </Button>
              );
            })}
          </div>

          <div className="grid gap-2 sm:grid-cols-[minmax(0,1fr)_220px]">
            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                aria-hidden="true"
              />
              <Input
                value={accessoryQuery}
                onChange={(event) => setAccessoryQuery(event.target.value)}
                placeholder="搜索饰品名称、ID、被动或宝珠技能"
                className="h-9 pl-9"
                aria-label="搜索饰品"
              />
            </div>
            <Select
              value={accessoryCategory}
              onChange={(event) => setAccessoryCategory(event.target.value)}
              aria-label="按来源分类筛选饰品"
              className="h-9"
            >
              <option value="ALL">全部分类</option>
              {accessoryCategories.map((category) => (
                <option key={category} value={category}>
                  {formatCategoryLabel(category)}
                </option>
              ))}
            </Select>
          </div>

          {visibleAccessories.length === 0 ? (
            <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-5 text-center text-xs text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
              {accessories.length === 0
                ? "暂无饰品目录数据。"
                : "没有找到匹配的饰品。"}
            </p>
          ) : (
            <div className="max-h-72 space-y-1 overflow-y-auto rounded-lg border border-border/80 bg-background/60 p-1 dark:border-[var(--border-glass)] dark:bg-slate-950/35">
              {visibleAccessories.map((item) => {
                const id = item.id!;
                const isSelected = selectedAccessoryIds.includes(id);
                const name = getLocalizedItemName(item, `饰品 #${id}`);
                const spBonus = item.statBonuses?.Sp;
                const statSummary = formatStatBonusSummary(item.statBonuses);
                const passiveSummary = [
                  ...(item.fixedPassiveNames ?? []),
                  ...(item.highestRandomPassiveName
                    ? [`随机最高：${item.highestRandomPassiveName}`]
                    : []),
                ];
                return (
                  <button
                    key={id}
                    type="button"
                    role="checkbox"
                    aria-checked={isSelected}
                    onClick={() => toggleAccessory(id)}
                    className={cn(
                      "flex w-full items-start gap-2.5 rounded-md border px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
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
                        <span className="text-sm font-medium">{name}</span>
                        <Badge variant="secondary" className="tabular-nums">
                          ID {id}
                        </Badge>
                        {item.rarity !== undefined && item.rarity > 0 && (
                          <Badge variant="outline" className="tabular-nums">
                            ★{item.rarity}
                          </Badge>
                        )}
                        {typeof spBonus === "number" && spBonus !== 0 && (
                          <Badge variant="success" className="tabular-nums">
                            SP {spBonus > 0 ? `+${spBonus}` : spBonus}
                          </Badge>
                        )}
                        {item.hasForceOneDamage && (
                          <Badge variant="warning">制约宝玉</Badge>
                        )}
                        {item.driveEarring && (
                          <Badge variant="warning">
                            DRIVE{odEarringEnabled ? "（自动去重）" : ""}
                          </Badge>
                        )}
                      </span>
                      <span className="flex flex-wrap gap-x-3 gap-y-0.5 text-xs tabular-nums text-muted-foreground dark:text-slate-300">
                        {item.category && (
                          <span>
                            分类：{formatCategoryLabel(item.category)}
                          </span>
                        )}
                        {statSummary.length > 0 && (
                          <span>属性：{statSummary.join(" / ")}</span>
                        )}
                        {passiveSummary.length > 0 && (
                          <span>被动：{passiveSummary.join("、")}</span>
                        )}
                        {(item.orbSkillNames?.length ?? 0) > 0 && (
                          <span>
                            宝珠技能：{item.orbSkillNames?.join("、")}
                          </span>
                        )}
                        </span>
                    </span>
                  </button>
                );
              })}
              {filteredAccessories.length > ACCESSORY_LIST_LIMIT && (
                <p className="px-3 py-2 text-center text-[11px] tabular-nums text-muted-foreground dark:text-slate-300">
                  当前匹配 {filteredAccessories.length} 项，仅显示前{" "}
                  {ACCESSORY_LIST_LIMIT} 项，请输入关键词或选择分类进一步筛选。
                </p>
              )}
            </div>
          )}
        </div>
      </div>

      {/* 共鸣技能（单选） */}
      <div className="space-y-3 rounded-xl border border-border/80 bg-card/60 p-3.5 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant="ghost"
              size="icon"
              className="h-7 w-7 shrink-0"
              aria-expanded={supportExpanded}
              aria-controls={`slot-${slotIndex}-support-panel`}
              aria-label={supportExpanded ? "收起共鸣技能" : "展开共鸣技能"}
              onClick={() => setSupportExpanded((expanded) => !expanded)}
            >
              {supportExpanded ? (
                <ChevronUp aria-hidden="true" />
              ) : (
                <ChevronDown aria-hidden="true" />
              )}
            </Button>
            <h5 className="text-sm font-semibold">共鸣技能</h5>
            {selectedSupportSkillId !== undefined ? (
              <Badge variant="default" className="tabular-nums">
                已选 #{selectedSupportSkillId}
              </Badge>
            ) : (
              <Badge variant="secondary">未配置</Badge>
            )}
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={selectedSupportSkillId === undefined}
            onClick={() => onUpdate({ supportSkillId: undefined })}
          >
            <X aria-hidden="true" />
            清空共鸣
          </Button>
        </div>

        <div
          id={`slot-${slotIndex}-support-panel`}
          hidden={!supportExpanded}
          className="space-y-3"
        >
          {resonanceLabel && (
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-primary/40 bg-primary/5 px-3 py-2 text-xs text-foreground dark:bg-primary/10">
              <div className="flex flex-wrap items-center gap-1.5">
                <Badge variant="default">风格默认共鸣</Badge>
                <span className="font-medium">
                  {defaultResonanceSkill
                    ? getLocalizedItemName(defaultResonanceSkill, resonanceLabel)
                    : resonanceLabel}
                </span>
                <span className="font-mono text-[11px] tabular-nums text-muted-foreground dark:text-slate-300">
                  ({resonanceLabel})
                </span>
              </div>
              {defaultResonanceSkill?.id !== undefined &&
                selectedSupportSkillId !== defaultResonanceSkill.id && (
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    className="h-7 px-2.5 text-xs"
                    onClick={() =>
                      onUpdate({ supportSkillId: defaultResonanceSkill.id })
                    }
                  >
                    选用默认共鸣
                  </Button>
                )}
            </div>
          )}

          <div className="relative">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
              aria-hidden="true"
            />
            <Input
              value={supportQuery}
              onChange={(event) => setSupportQuery(event.target.value)}
              placeholder="搜索共鸣技能名称、ID 或效果"
              className="h-9 pl-9"
              aria-label="搜索共鸣技能"
            />
          </div>

          {filteredSupportSkills.length === 0 ? (
            <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-5 text-center text-xs text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
              {supportSkills.length === 0
                ? "暂无共鸣技能目录数据。"
                : "没有找到匹配的共鸣技能。"}
            </p>
          ) : (
            <div className="max-h-60 space-y-1 overflow-y-auto rounded-lg border border-border/80 bg-background/60 p-1 dark:border-[var(--border-glass)] dark:bg-slate-950/35">
              {filteredSupportSkills.map((skill) => {
                const id = skill.id;
                if (id === undefined) {
                  return null;
                }
                const isSelected = selectedSupportSkillId === id;
                const isDefault =
                  resonanceLabel !== "" &&
                  skill.label?.trim() === resonanceLabel;
                const timingLabel = formatPassiveTimingLabel(skill.timing);
                const desc = getLocalizedItemDescription(skill);
                return (
                  <button
                    key={id}
                    type="button"
                    role="radio"
                    aria-checked={isSelected}
                    onClick={() =>
                      onUpdate({
                        supportSkillId: isSelected ? undefined : id,
                      })
                    }
                    className={cn(
                      "flex w-full items-start gap-2.5 rounded-md border px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
                      isSelected
                        ? "border-primary/40 bg-accent/85 text-accent-foreground dark:bg-accent/70"
                        : isDefault
                          ? "border-transparent bg-primary/5 hover:border-primary/40 hover:bg-primary/10 dark:bg-primary/10 dark:hover:bg-primary/15"
                          : "border-transparent hover:border-border/80 hover:bg-accent/55 dark:hover:bg-accent/45",
                    )}
                  >
                    <span
                      className={cn(
                        "mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded-full border",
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
                        <span className="text-sm font-medium">
                          {getLocalizedItemName(skill, `共鸣 #${id}`)}
                        </span>
                        <Badge variant="secondary" className="tabular-nums">
                          ID {id}
                        </Badge>
                        {isDefault && (
                          <Badge variant="default">风格默认</Badge>
                        )}
                        {timingLabel && (
                          <Badge variant="outline">{timingLabel}</Badge>
                        )}
                      </span>
                      {desc && (
                        <span className="block text-xs text-muted-foreground dark:text-slate-300">
                          {desc}
                        </span>
                      )}
                    </span>
                  </button>
                );
              })}
            </div>
          )}
        </div>
      </div>

      {/* 潜能能力（多选） */}
      <div className="space-y-3 rounded-xl border border-border/80 bg-card/60 p-3.5 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Button
              type="button"
              variant="ghost"
              size="icon"
              className="h-7 w-7 shrink-0"
              aria-expanded={latentExpanded}
              aria-controls={`slot-${slotIndex}-latent-panel`}
              aria-label={latentExpanded ? "收起潜能能力" : "展开潜能能力"}
              onClick={() => setLatentExpanded((expanded) => !expanded)}
            >
              {latentExpanded ? (
                <ChevronUp aria-hidden="true" />
              ) : (
                <ChevronDown aria-hidden="true" />
              )}
            </Button>
            <h5 className="text-sm font-semibold">潜能能力</h5>
            <Badge variant="secondary" className="tabular-nums">
              已选 {selectedLatentIds.length} 项
            </Badge>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={selectedLatentIds.length === 0}
            onClick={() => onUpdate({ latentAbilityIds: [] })}
          >
            <X aria-hidden="true" />
            清空潜能
          </Button>
        </div>

        <div
          id={`slot-${slotIndex}-latent-panel`}
          hidden={!latentExpanded}
          className="space-y-3"
        >
          {selectedLatentIds.some((id) => !latentById.has(id)) && (
            <div className="flex flex-wrap items-center gap-1.5">
              {selectedLatentIds
                .filter((id) => !latentById.has(id))
                .map((id) => (
                  <Badge
                    key={id}
                    variant="warning"
                    className="gap-1 pr-1 tabular-nums"
                  >
                    <span>潜能 #{id}（待确认）</span>
                    <button
                      type="button"
                      aria-label={`移除潜能 ${id}`}
                      className="rounded-full p-0.5 transition-colors hover:bg-foreground/10 dark:hover:bg-white/15"
                      onClick={() => toggleLatent(id)}
                    >
                      <X className="h-3 w-3" />
                    </button>
                  </Badge>
                ))}
            </div>
          )}

          <div className="relative">
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
              aria-hidden="true"
            />
            <Input
              value={latentQuery}
              onChange={(event) => setLatentQuery(event.target.value)}
              placeholder="搜索潜能能力名称、ID 或描述"
              className="h-9 pl-9"
              aria-label="搜索潜能能力"
            />
          </div>

          {recommendedLatents.length === 0 && generalLatents.length === 0 ? (
            <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-5 text-center text-xs text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
              {latentAbilities.length === 0
                ? "选择风格后，将展示该风格的推荐潜能与通用潜能。"
                : "没有找到匹配的潜能能力。"}
            </p>
          ) : (
            <div className="max-h-72 space-y-2 overflow-y-auto rounded-lg border border-border/80 bg-background/60 p-1.5 dark:border-[var(--border-glass)] dark:bg-slate-950/35">
              {recommendedLatents.length > 0 && (
                <div className="space-y-1">
                  <p className="px-2 pt-1 text-[11px] font-semibold tabular-nums text-primary">
                    风格推荐潜能（{recommendedLatents.length}）
                  </p>
                  {recommendedLatents.map(renderLatentOption)}
                </div>
              )}
              {generalLatents.length > 0 && (
                <div className="space-y-1">
                  <p className="px-2 pt-1 text-[11px] font-semibold tabular-nums text-muted-foreground dark:text-slate-300">
                    通用潜能（{generalLatents.length}）
                  </p>
                  {generalLatents.map(renderLatentOption)}
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {/* 角色精通被动（多选开关） */}
      <div className="space-y-3 rounded-xl border border-border/80 bg-card/60 p-3.5 dark:border-[var(--border-glass)] dark:bg-slate-950/20">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <h5 className="text-sm font-semibold">角色精通被动</h5>
            <Badge variant="secondary" className="tabular-nums">
              已开 {selectedMasterIds.length} 项
            </Badge>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={selectedMasterIds.length === 0}
            onClick={() => onUpdate({ masterPassiveIds: [] })}
          >
            <X aria-hidden="true" />
            全部关闭
          </Button>
        </div>

        {selectedMasterIds.some((id) => !masterPassiveById.has(id)) && (
          <div className="flex flex-wrap items-center gap-1.5">
            {selectedMasterIds
              .filter((id) => !masterPassiveById.has(id))
              .map((id) => (
                <Badge
                  key={id}
                  variant="warning"
                  className="gap-1 pr-1 tabular-nums"
                >
                  <span>精通 #{id}（待确认）</span>
                  <button
                    type="button"
                    aria-label={`移除精通被动 ${id}`}
                    className="rounded-full p-0.5 transition-colors hover:bg-foreground/10 dark:hover:bg-white/15"
                    onClick={() => toggleMasterPassive(id)}
                  >
                    <X className="h-3 w-3" />
                  </button>
                </Badge>
              ))}
          </div>
        )}

        {masterPassives.length === 0 ? (
          <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-4 text-center text-xs text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
            当前风格暂无可配置的角色精通被动，或尚未完成后端同步。
          </p>
        ) : (
          <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
            {masterPassives.map((passive) => {
              const id = passive.id;
              if (id === undefined) {
                return null;
              }
              const checked = selectedMasterIds.includes(id);
              const name = getLocalizedItemName(passive, `精通 #${id}`);
              const desc = getLocalizedItemDescription(passive);
              return (
                <label
                  key={id}
                  className={cn(
                    "flex cursor-pointer items-start justify-between gap-3 rounded-lg border bg-card/70 px-3 py-2.5 transition-colors",
                    checked
                      ? "border-primary/60 bg-primary/[0.07] dark:border-primary/50 dark:bg-primary/10"
                      : "border-border/80 hover:border-primary/40 hover:bg-accent/40 dark:border-[var(--border-glass)] dark:hover:bg-accent/35",
                  )}
                >
                  <span className="min-w-0 space-y-1">
                    <span className="flex flex-wrap items-center gap-1.5">
                      <span className="text-sm font-medium">{name}</span>
                      <Badge variant="secondary" className="tabular-nums">
                        ID {id}
                      </Badge>
                    </span>
                    {desc && (
                      <span className="block text-xs text-muted-foreground dark:text-slate-300">
                        {desc}
                      </span>
                    )}
                  </span>
                  <Switch
                    checked={checked}
                    onCheckedChange={() => toggleMasterPassive(id)}
                  />
                </label>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
}
