import { ChevronDown, Search, X } from "lucide-react";
import { useEffect, useId, useMemo, useState } from "react";

import type {
  CatalogCharacterGroupDto,
  CatalogIndexItem,
  CatalogStyleItemDto,
  CatalogTeamGroupDto,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from "@/components/ui/tabs";
import { cn } from "@/lib/utils";

import {
  findStyleItem,
  formatElementLabel,
  formatRoleLabel,
  formatWeaponTypeLabel,
  getStyleDisplayName,
  getStyleName,
  getTierBadgeClassName,
  parsePositiveIntegerId,
  splitCharacterDisplayName,
} from "./types";

const MAX_VISIBLE_SEARCH_STYLES = 60;
const MAX_VISIBLE_FALLBACK_STYLES = 80;

type TeamStyleMatch = {
  team: string;
  character: CatalogCharacterGroupDto;
  characterPrimary: string;
  style: CatalogStyleItemDto;
};

type SearchCharacterEntry = {
  team: string;
  character: CatalogCharacterGroupDto;
  primary: string;
  secondary?: string;
  hasSelected: boolean;
  styleCount: number;
};

type SearchStyleEntry = {
  team: string;
  characterPrimary: string;
  style: CatalogStyleItemDto;
};

type ActiveCharacterState = {
  team: string;
  character: CatalogCharacterGroupDto;
};

function getCatalogStyleDisplayName(style: CatalogStyleItemDto): string {
  const nameZh = style.nameZh?.trim();
  if (nameZh) {
    return nameZh;
  }
  const nameJa = style.nameJa?.trim();
  if (nameJa) {
    return nameJa;
  }
  const label = style.label?.trim();
  if (label) {
    return label;
  }
  return style.id !== undefined ? `#${style.id}` : "未命名风格";
}

function getCharacterKey(team: string, character: CatalogCharacterGroupDto, index: number): string {
  return `${team}-${character.id ?? character.characterLabel ?? index}`;
}

export type StyleComboboxProps = {
  styles: CatalogIndexItem[];
  teams?: CatalogTeamGroupDto[];
  value: number | undefined;
  onChange: (styleId: number | undefined) => void;
  disabled?: boolean;
  className?: string;
};

export function StyleCombobox({
  styles,
  teams,
  value,
  onChange,
  disabled = false,
  className,
}: StyleComboboxProps) {
  const searchInputId = useId();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [activeTeam, setActiveTeam] = useState("");
  const [activeCharacter, setActiveCharacter] =
    useState<ActiveCharacterState | null>(null);

  const effectiveValue =
    value !== undefined && value > 0 ? value : undefined;

  const availableTeams = useMemo(
    () =>
      (teams ?? []).filter(
        (group): group is CatalogTeamGroupDto & { team: string } =>
          typeof group.team === "string" && group.team.trim() !== "",
      ),
    [teams],
  );
  const hasTeams = availableTeams.length > 0;

  // 在部队分组中定位当前已选风格，用于触发按钮副标题和自动定位部队/角色
  const selectedTeamMatch = useMemo<TeamStyleMatch | undefined>(() => {
    if (effectiveValue === undefined || !hasTeams) {
      return undefined;
    }
    for (const teamGroup of availableTeams) {
      for (const character of teamGroup.characters ?? []) {
        const matchedStyle = (character.styles ?? []).find(
          (style) => style.id === effectiveValue,
        );
        if (matchedStyle) {
          const name = splitCharacterDisplayName(
            character.nameZh,
            character.nameJa,
            character.characterLabel,
          );
          return {
            team: matchedStyle.team?.trim() || character.team?.trim() || teamGroup.team,
            character,
            characterPrimary: name.primary,
            style: matchedStyle,
          };
        }
      }
    }
    return undefined;
  }, [availableTeams, effectiveValue, hasTeams]);

  const selectedIndexItem = useMemo(
    () => findStyleItem(styles, effectiveValue),
    [styles, effectiveValue],
  );

  // 打开期间若 teams 数据异步加载完成，确保当前部队标签有效
  useEffect(() => {
    if (!open || !hasTeams) {
      return;
    }
    const exists = availableTeams.some((group) => group.team === activeTeam);
    if (!exists) {
      setActiveTeam(selectedTeamMatch?.team ?? availableTeams[0]!.team);
    }
  }, [activeTeam, availableTeams, hasTeams, open, selectedTeamMatch]);

  const selectedName = selectedTeamMatch
    ? getCatalogStyleDisplayName(selectedTeamMatch.style)
    : getStyleDisplayName(selectedIndexItem, effectiveValue);

  const selectedSubtitle = useMemo(() => {
    if (effectiveValue === undefined) {
      return "";
    }
    if (selectedTeamMatch) {
      return [
        selectedTeamMatch.team,
        selectedTeamMatch.characterPrimary,
        selectedTeamMatch.style.tier?.trim(),
        `ID ${effectiveValue}`,
      ]
        .filter(Boolean)
        .join(" · ");
    }
    return [
      `ID ${effectiveValue}`,
      selectedIndexItem?.category?.trim(),
    ]
      .filter(Boolean)
      .join(" · ");
  }, [effectiveValue, selectedIndexItem, selectedTeamMatch]);

  const trimmedKeyword = query.trim().toLowerCase();

  // 跨部队搜索：同时过滤角色和风格
  const searchResults = useMemo(() => {
    if (!trimmedKeyword || !hasTeams) {
      return {
        characters: [] as SearchCharacterEntry[],
        styles: [] as SearchStyleEntry[],
      };
    }

    const characters: SearchCharacterEntry[] = [];
    const matchedStyles: SearchStyleEntry[] = [];

    for (const teamGroup of availableTeams) {
      for (const character of teamGroup.characters ?? []) {
        const displayName = splitCharacterDisplayName(
          character.nameZh,
          character.nameJa,
          character.characterLabel,
        );
        const charTeam = character.team?.trim() || teamGroup.team;
        const charStyles = character.styles ?? [];
        const hasSelected =
          effectiveValue !== undefined &&
          charStyles.some((style) => style.id === effectiveValue);

        const characterFields = [
          character.nameZh,
          character.nameJa,
          character.characterLabel,
          charTeam,
          teamGroup.team,
          displayName.primary,
          displayName.secondary,
        ];
        const characterMatches = characterFields.some(
          (field) =>
            typeof field === "string" &&
            field.toLowerCase().includes(trimmedKeyword),
        );
        if (characterMatches) {
          characters.push({
            team: charTeam,
            character,
            primary: displayName.primary,
            secondary: displayName.secondary,
            hasSelected,
            styleCount: charStyles.length,
          });
        }

        for (const style of charStyles) {
          const elementTokens = (style.elements ?? []).flatMap((el) => [
            el,
            formatElementLabel(el),
          ]);
          const styleFields = [
            style.nameZh,
            style.nameJa,
            style.label,
            style.id !== undefined ? String(style.id) : undefined,
            style.tier,
            style.role,
            formatRoleLabel(style.role),
            style.weaponType,
            formatWeaponTypeLabel(style.weaponType),
            style.team,
            charTeam,
            character.nameZh,
            character.nameJa,
            character.characterLabel,
            displayName.primary,
            displayName.secondary,
            ...elementTokens,
          ];
          const styleMatches = styleFields.some(
            (field) =>
              typeof field === "string" &&
              field.toLowerCase().includes(trimmedKeyword),
          );
          if (styleMatches) {
            matchedStyles.push({
              team: style.team?.trim() || charTeam,
              characterPrimary: displayName.primary,
              style,
            });
          }
        }
      }
    }

    return { characters, styles: matchedStyles };
  }, [availableTeams, effectiveValue, hasTeams, trimmedKeyword]);

  // teams 尚未加载或为空时的扁平列表兜底
  const fallbackFilteredStyles = useMemo(() => {
    if (hasTeams) {
      return [];
    }
    if (!trimmedKeyword) {
      return styles;
    }
    return styles.filter((item) => {
      const searchableValues = [
        item.nameZh,
        item.nameJa,
        item.label,
        item.id,
        item.category,
      ];
      return searchableValues.some(
        (field) =>
          typeof field === "string" &&
          field.toLowerCase().includes(trimmedKeyword),
      );
    });
  }, [hasTeams, styles, trimmedKeyword]);

  const visibleFallbackStyles = fallbackFilteredStyles.slice(
    0,
    MAX_VISIBLE_FALLBACK_STYLES,
  );
  const hiddenFallbackCount = Math.max(
    0,
    fallbackFilteredStyles.length - visibleFallbackStyles.length,
  );

  const visibleSearchStyles = searchResults.styles.slice(
    0,
    MAX_VISIBLE_SEARCH_STYLES,
  );
  const hiddenSearchStyleCount = Math.max(
    0,
    searchResults.styles.length - visibleSearchStyles.length,
  );

  const handleOpenChange = (nextOpen: boolean) => {
    if (nextOpen) {
      setQuery("");
      setActiveCharacter(null);
      setActiveTeam(selectedTeamMatch?.team ?? availableTeams[0]?.team ?? "");
      setOpen(true);
      return;
    }
    setOpen(false);
    setActiveCharacter(null);
    setQuery("");
  };

  const handleSelect = (styleId: number | undefined) => {
    onChange(styleId);
    setActiveCharacter(null);
    setQuery("");
    setOpen(false);
  };

  const currentTeamTab = availableTeams.some((group) => group.team === activeTeam)
    ? activeTeam
    : (selectedTeamMatch?.team ?? availableTeams[0]?.team ?? "");

  const activeCharacterName = activeCharacter
    ? splitCharacterDisplayName(
        activeCharacter.character.nameZh,
        activeCharacter.character.nameJa,
        activeCharacter.character.characterLabel,
      )
    : undefined;
  const activeCharacterStyles = activeCharacter?.character.styles ?? [];

  return (
    <div className={cn("space-y-2", className)}>
      <div className="flex gap-2">
        <Button
          type="button"
          variant="outline"
          className="h-auto min-h-10 flex-1 justify-between border-border/90 bg-card px-3 py-2 text-left hover:border-primary/50 focus-visible:border-primary dark:border-[var(--border-glass)] dark:bg-card/80 dark:hover:border-primary/50"
          aria-haspopup="dialog"
          aria-expanded={open}
          disabled={disabled}
          onClick={() => handleOpenChange(true)}
        >
          <span className="min-w-0">
            <span
              className={cn(
                "block truncate",
                effectiveValue === undefined
                  ? "text-muted-foreground dark:text-slate-300"
                  : "font-medium text-foreground",
              )}
            >
              {selectedName}
            </span>
            {effectiveValue !== undefined && selectedSubtitle && (
              <span className="mt-0.5 block truncate text-xs font-normal tabular-nums text-muted-foreground dark:text-slate-300">
                {selectedSubtitle}
              </span>
            )}
          </span>
          <ChevronDown className="h-4 w-4 shrink-0 text-muted-foreground" />
        </Button>
        {effectiveValue !== undefined && (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            aria-label="清空风格选择"
            title="清空风格选择"
            disabled={disabled}
            onClick={() => onChange(undefined)}
          >
            <X aria-hidden="true" />
          </Button>
        )}
      </div>

      {/* 第一层：按部队分页选择角色，或跨部队快速搜索 */}
      <Dialog open={open} onOpenChange={handleOpenChange}>
        <DialogContent className="max-w-3xl border-border/90 dark:border-[var(--border-glass)]">
          <DialogHeader>
            <DialogTitle>选择风格</DialogTitle>
            <DialogDescription>
              先选择部队与角色，再从二级列表中选择具体风格；也可直接搜索角色、风格、部队或 ID。
            </DialogDescription>
          </DialogHeader>

          <div className="mt-4 space-y-4">
            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                aria-hidden="true"
              />
              <Label htmlFor={searchInputId} className="sr-only">
                搜索角色或风格
              </Label>
              <Input
                id={searchInputId}
                data-dialog-autofocus="true"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="搜索角色名、风格名、部队或 ID"
                className="h-9 pl-9 pr-9"
                autoComplete="off"
              />
              {query.length > 0 && (
                <button
                  type="button"
                  aria-label="清空搜索词"
                  onClick={() => setQuery("")}
                  className="absolute right-2.5 top-1/2 inline-flex h-6 w-6 -translate-y-1/2 items-center justify-center rounded text-muted-foreground transition-colors hover:bg-accent hover:text-accent-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <X className="h-3.5 w-3.5" aria-hidden="true" />
                </button>
              )}
            </div>

            {hasTeams ? (
              trimmedKeyword ? (
                <div className="max-h-[56vh] space-y-4 overflow-y-auto rounded-lg border border-border/70 bg-background/40 p-1.5 dark:border-[var(--border-glass)] dark:bg-slate-950/25">
                  {searchResults.characters.length === 0 &&
                  searchResults.styles.length === 0 ? (
                    <div className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-10 text-center dark:border-[var(--border-glass)] dark:bg-slate-950/25">
                      <p className="text-sm font-medium">
                        没有找到匹配的角色或风格
                      </p>
                      <p className="mt-1 text-xs text-muted-foreground">
                        请尝试更换中文名、日文名、部队名称、定位元素或风格 ID。
                      </p>
                    </div>
                  ) : (
                    <>
                      {searchResults.characters.length > 0 && (
                        <section className="space-y-2">
                          <div className="flex items-center justify-between text-xs text-muted-foreground">
                            <span className="font-medium text-foreground">
                              匹配角色
                            </span>
                            <span className="tabular-nums">
                              {searchResults.characters.length} 名
                            </span>
                          </div>
                          <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
                            {searchResults.characters.map((entry, index) => (
                              <button
                                key={getCharacterKey(entry.team, entry.character, index)}
                                type="button"
                                onClick={() =>
                                  setActiveCharacter({
                                    team: entry.team,
                                    character: entry.character,
                                  })
                                }
                                className={cn(
                                  "flex flex-col gap-1.5 rounded-lg border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
                                  entry.hasSelected
                                    ? "border-primary bg-primary/[0.06] ring-1 ring-primary/25 hover:bg-primary/[0.08] dark:bg-primary/[0.12]"
                                    : "border-border/80 bg-card/80 hover:border-primary/40 hover:bg-accent/50 dark:border-[var(--border-glass)] dark:bg-card/70 dark:hover:bg-accent/45",
                                )}
                              >
                                <div className="flex items-start justify-between gap-2">
                                  <span className="min-w-0 truncate text-sm font-semibold">
                                    {entry.primary}
                                  </span>
                                  {entry.hasSelected && (
                                    <Badge variant="default" className="shrink-0">
                                      已选
                                    </Badge>
                                  )}
                                </div>
                                {entry.secondary && (
                                  <span className="truncate text-xs text-muted-foreground">
                                    {entry.secondary}
                                  </span>
                                )}
                                <div className="mt-0.5 flex flex-wrap items-center gap-1.5">
                                  <Badge variant="outline">{entry.team}</Badge>
                                  <Badge
                                    variant="secondary"
                                    className="tabular-nums"
                                  >
                                    {entry.styleCount} 个风格
                                  </Badge>
                                </div>
                              </button>
                            ))}
                          </div>
                        </section>
                      )}

                      {searchResults.styles.length > 0 && (
                        <section className="space-y-2">
                          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                            <span className="font-medium text-foreground">
                              匹配风格
                            </span>
                            <span className="tabular-nums">
                              共 {searchResults.styles.length} 条
                              {hiddenSearchStyleCount > 0
                                ? `，当前显示前 ${MAX_VISIBLE_SEARCH_STYLES} 条，请输入更精确关键词`
                                : ""}
                            </span>
                          </div>
                          <div
                            role="listbox"
                            aria-label="跨部队风格搜索结果"
                            className="space-y-1.5"
                          >
                            {visibleSearchStyles.map((entry, index) => {
                              const style = entry.style;
                              const styleId = style.id;
                              const isSelected =
                                styleId !== undefined &&
                                styleId === effectiveValue;
                              const displayName = getCatalogStyleDisplayName(style);
                              const roleLabel = formatRoleLabel(style.role);
                              const weaponLabel = formatWeaponTypeLabel(
                                style.weaponType,
                              );
                              const elements = (style.elements ?? [])
                                .map((el) => formatElementLabel(el))
                                .filter(Boolean);

                              return (
                                <button
                                  key={`${styleId ?? "style"}-${index}`}
                                  type="button"
                                  role="option"
                                  aria-selected={isSelected}
                                  disabled={styleId === undefined || styleId <= 0}
                                  onClick={() => handleSelect(styleId)}
                                  className={cn(
                                    "flex w-full flex-col gap-1.5 rounded-lg border px-3 py-2.5 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
                                    isSelected
                                      ? "border-primary bg-primary/[0.06] ring-1 ring-primary/25 hover:bg-primary/[0.08] dark:bg-primary/[0.12]"
                                      : "border-border/80 bg-card/80 hover:border-primary/40 hover:bg-accent/50 dark:border-[var(--border-glass)] dark:bg-card/70 dark:hover:bg-accent/45",
                                  )}
                                >
                                  <span className="flex flex-wrap items-center gap-1.5">
                                    <span className="font-medium">
                                      {displayName}
                                    </span>
                                    {isSelected && (
                                      <Badge variant="default">当前</Badge>
                                    )}
                                    {style.tier && (
                                      <Badge
                                        variant="outline"
                                        className={getTierBadgeClassName(style.tier)}
                                      >
                                        {style.tier}
                                      </Badge>
                                    )}
                                    {roleLabel && (
                                      <Badge variant="secondary">
                                        {roleLabel}
                                      </Badge>
                                    )}
                                    {weaponLabel && (
                                      <Badge variant="outline">
                                        {weaponLabel}
                                      </Badge>
                                    )}
                                    {elements.map((el) => (
                                      <Badge key={el} variant="outline">
                                        {el}
                                      </Badge>
                                    ))}
                                  </span>
                                  <span className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-xs text-muted-foreground">
                                    <span>{entry.team}</span>
                                    <span>{entry.characterPrimary}</span>
                                    <span className="tabular-nums">
                                      ID {styleId ?? "—"}
                                    </span>
                                  </span>
                                </button>
                              );
                            })}
                          </div>
                        </section>
                      )}
                    </>
                  )}
                </div>
              ) : (
                <Tabs value={currentTeamTab} onValueChange={setActiveTeam}>
                  <TabsList className="h-auto w-full flex-wrap justify-start gap-1">
                    {availableTeams.map((teamGroup) => {
                      const hasSelectedInTeam =
                        selectedTeamMatch?.team === teamGroup.team;
                      return (
                        <TabsTrigger
                          key={teamGroup.team}
                          value={teamGroup.team}
                          className="gap-1.5"
                        >
                          <span>{teamGroup.team}</span>
                          {hasSelectedInTeam && (
                            <span
                              className="h-1.5 w-1.5 rounded-full bg-primary"
                              aria-label="包含当前已选风格"
                            />
                          )}
                        </TabsTrigger>
                      );
                    })}
                  </TabsList>

                  {availableTeams.map((teamGroup) => {
                    const characters = teamGroup.characters ?? [];
                    return (
                      <TabsContent
                        key={teamGroup.team}
                        value={teamGroup.team}
                        className="mt-3 max-h-[50vh] overflow-y-auto rounded-lg border border-border/70 bg-background/40 p-1.5 dark:border-[var(--border-glass)] dark:bg-slate-950/25"
                      >
                        {characters.length === 0 ? (
                          <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-8 text-center text-sm text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
                            该部队暂无可选角色。
                          </p>
                        ) : (
                          <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-3">
                            {characters.map((character, index) => {
                              const name = splitCharacterDisplayName(
                                character.nameZh,
                                character.nameJa,
                                character.characterLabel,
                              );
                              const styleCount = character.styles?.length ?? 0;
                              const isSelectedChar =
                                effectiveValue !== undefined &&
                                (character.styles ?? []).some(
                                  (style) => style.id === effectiveValue,
                                );
                              const charTeam =
                                character.team?.trim() || teamGroup.team;

                              return (
                                <button
                                  key={getCharacterKey(
                                    charTeam,
                                    character,
                                    index,
                                  )}
                                  type="button"
                                  onClick={() =>
                                    setActiveCharacter({
                                      team: charTeam,
                                      character,
                                    })
                                  }
                                  className={cn(
                                    "flex min-h-[84px] flex-col justify-between gap-2 rounded-lg border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring",
                                    isSelectedChar
                                      ? "border-primary bg-primary/[0.06] ring-1 ring-primary/25 hover:bg-primary/[0.08] dark:bg-primary/[0.12]"
                                      : "border-border/80 bg-card/80 hover:border-primary/40 hover:bg-accent/50 dark:border-[var(--border-glass)] dark:bg-card/70 dark:hover:bg-accent/45",
                                  )}
                                >
                                  <div className="min-w-0 space-y-0.5">
                                    <div className="flex items-start justify-between gap-2">
                                      <span className="truncate text-sm font-semibold">
                                        {name.primary}
                                      </span>
                                      {isSelectedChar && (
                                        <Badge
                                          variant="default"
                                          className="shrink-0"
                                        >
                                          已选
                                        </Badge>
                                      )}
                                    </div>
                                    {name.secondary && (
                                      <p className="truncate text-xs text-muted-foreground">
                                        {name.secondary}
                                      </p>
                                    )}
                                  </div>
                                  <div>
                                    <Badge
                                      variant="secondary"
                                      className="tabular-nums"
                                    >
                                      {styleCount} 个风格
                                    </Badge>
                                  </div>
                                </button>
                              );
                            })}
                          </div>
                        )}
                      </TabsContent>
                    );
                  })}
                </Tabs>
              )
            ) : (
              // 部队分组未加载完成或为空时回退扁平搜索列表
              <div className="space-y-3">
                <div className="flex items-center justify-between gap-3 text-xs text-muted-foreground">
                  <span className="tabular-nums">
                    共 {fallbackFilteredStyles.length} 条匹配
                  </span>
                  {hiddenFallbackCount > 0 && (
                    <span className="tabular-nums">
                      当前显示前 {MAX_VISIBLE_FALLBACK_STYLES} 条，请输入更精确关键词
                    </span>
                  )}
                </div>

                <div
                  role="listbox"
                  aria-label="风格列表"
                  className="max-h-[52vh] space-y-1 overflow-y-auto rounded-lg border border-border/80 bg-background/50 p-1 dark:border-[var(--border-glass)] dark:bg-slate-950/30"
                >
                  {visibleFallbackStyles.length === 0 ? (
                    <p className="px-3 py-8 text-center text-sm text-muted-foreground">
                      没有找到匹配的风格，请调整关键词。
                    </p>
                  ) : (
                    visibleFallbackStyles.map((item, index) => {
                      const styleId = parsePositiveIntegerId(item.id);
                      const name = getStyleName(item);
                      const isSelected =
                        styleId !== undefined && styleId === effectiveValue;
                      const isDisabled = styleId === undefined;

                      return (
                        <button
                          key={`${item.id ?? "style"}-${index}`}
                          type="button"
                          role="option"
                          aria-selected={isSelected}
                          disabled={isDisabled}
                          onClick={() => handleSelect(styleId)}
                          className={cn(
                            "flex w-full flex-col gap-1 rounded-md border px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
                            isSelected
                              ? "border-primary bg-primary/[0.06] ring-1 ring-primary/25 dark:bg-primary/[0.12]"
                              : "border-border/80 bg-card/80 hover:border-primary/40 hover:bg-accent/50 dark:border-[var(--border-glass)] dark:bg-card/70 dark:hover:bg-accent/45",
                          )}
                        >
                          <span className="flex flex-wrap items-center gap-2">
                            <span className="font-medium">
                              {name || "未命名风格"}
                            </span>
                            {isSelected && (
                              <Badge variant="default">当前</Badge>
                            )}
                            {item.category && (
                              <Badge variant="outline">{item.category}</Badge>
                            )}
                            <Badge
                              variant="secondary"
                              className="font-mono tabular-nums"
                            >
                              {styleId !== undefined
                                ? `ID ${styleId}`
                                : `ID ${item.id ?? "—"}`}
                            </Badge>
                          </span>
                          <span className="flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-muted-foreground">
                            {item.nameZh && <span>中文：{item.nameZh}</span>}
                            {item.nameJa && <span>日文：{item.nameJa}</span>}
                            {item.label && <span>标签：{item.label}</span>}
                          </span>
                        </button>
                      );
                    })
                  )}
                </div>
              </div>
            )}
          </div>

          <DialogFooter className="mt-4">
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={() => handleSelect(undefined)}
            >
              清空选择
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* 第二层：指定角色下的风格列表嵌套弹窗 */}
      <Dialog
        open={open && activeCharacter !== null}
        onOpenChange={(nextOpen) => {
          if (!nextOpen) {
            setActiveCharacter(null);
          }
        }}
      >
        <DialogContent
          overlayClassName="z-[60]"
          className="max-w-2xl border-border/90 dark:border-[var(--border-glass)]"
        >
          <DialogHeader>
            <DialogTitle className="flex flex-wrap items-center gap-2">
              <span>{activeCharacterName?.primary ?? "角色"} · 选择风格</span>
              {activeCharacter?.team && (
                <Badge variant="outline">{activeCharacter.team}</Badge>
              )}
            </DialogTitle>
            {activeCharacterName?.secondary && (
              <p className="text-xs text-muted-foreground">
                {activeCharacterName.secondary}
              </p>
            )}
            <DialogDescription>
              共{" "}
              <span className="tabular-nums">
                {activeCharacterStyles.length}
              </span>{" "}
              个风格，按稀有度从高到低排列
            </DialogDescription>
          </DialogHeader>

          <div
            role="listbox"
            aria-label="角色风格列表"
            className="mt-4 max-h-[55vh] space-y-2 overflow-y-auto rounded-lg border border-border/70 bg-background/40 p-1.5 dark:border-[var(--border-glass)] dark:bg-slate-950/25"
          >
            {activeCharacterStyles.length === 0 ? (
              <p className="rounded-lg border border-dashed border-border/80 bg-background/40 px-4 py-8 text-center text-sm text-muted-foreground dark:border-[var(--border-glass)] dark:bg-slate-950/25 dark:text-slate-300">
                该角色暂无可选风格。
              </p>
            ) : (
              activeCharacterStyles.map((style, index) => {
                const styleId = style.id;
                const isSelected =
                  styleId !== undefined && styleId === effectiveValue;
                const displayName = getCatalogStyleDisplayName(style);
                const roleLabel = formatRoleLabel(style.role);
                const weaponLabel = formatWeaponTypeLabel(style.weaponType);
                const elements = (style.elements ?? [])
                  .map((el) => formatElementLabel(el))
                  .filter(Boolean);
                const subtitleParts = [
                  style.nameJa?.trim() && style.nameJa.trim() !== displayName
                    ? style.nameJa.trim()
                    : undefined,
                  style.label?.trim() && style.label.trim() !== displayName
                    ? style.label.trim()
                    : undefined,
                ].filter(Boolean);

                return (
                  <button
                    key={`${styleId ?? "style"}-${index}`}
                    type="button"
                    role="option"
                    aria-selected={isSelected}
                    disabled={styleId === undefined || styleId <= 0}
                    onClick={() => handleSelect(styleId)}
                    className={cn(
                      "flex w-full flex-col gap-1.5 rounded-lg border px-3.5 py-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
                      isSelected
                        ? "border-primary bg-primary/[0.06] ring-1 ring-primary/25 hover:bg-primary/[0.08] dark:bg-primary/[0.12]"
                        : "border-border/80 bg-card/80 hover:border-primary/40 hover:bg-accent/50 dark:border-[var(--border-glass)] dark:bg-card/70 dark:hover:bg-accent/45",
                    )}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="flex flex-wrap items-center gap-1.5">
                        <span className="font-semibold">{displayName}</span>
                        {isSelected && <Badge variant="default">当前</Badge>}
                      </span>
                      <Badge
                        variant="secondary"
                        className="font-mono tabular-nums"
                      >
                        ID {styleId ?? "—"}
                      </Badge>
                    </div>

                    <div className="flex flex-wrap items-center gap-1.5">
                      {style.tier && (
                        <Badge
                          variant="outline"
                          className={getTierBadgeClassName(style.tier)}
                        >
                          {style.tier}
                        </Badge>
                      )}
                      {roleLabel && (
                        <Badge variant="secondary">{roleLabel}</Badge>
                      )}
                      {weaponLabel && (
                        <Badge variant="outline">{weaponLabel}</Badge>
                      )}
                      {elements.map((el) => (
                        <Badge key={el} variant="outline">
                          {el}
                        </Badge>
                      ))}
                    </div>

                    {subtitleParts.length > 0 && (
                      <p className="text-xs text-muted-foreground">
                        {subtitleParts.join(" · ")}
                      </p>
                    )}
                  </button>
                );
              })
            )}
          </div>

          <DialogFooter className="mt-4">
            <Button
              type="button"
              variant="outline"
              onClick={() => setActiveCharacter(null)}
            >
              返回角色列表
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}
