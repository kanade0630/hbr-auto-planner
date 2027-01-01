import {
  AlertTriangle,
  CheckCircle2,
  Clock3,
  Eye,
  Pin,
  Play,
  Plus,
  RefreshCw,
  RotateCcw,
  Sparkles,
  Trash2,
  X,
} from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";

import { useSimulateMutation } from "@/api/client";
import type {
  AvailableSkillDto,
  CatalogIndexItem,
  MemberStatResponse,
  PartyMemberRequest,
  PinnedAction,
  PinnedTurn,
  TurnDecisionDto,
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
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/utils";
import {
  usePlannerStore,
  validatePartyForExecution,
} from "@/stores/plannerStore";
import { useUiStore } from "@/stores/uiStore";
import {
  formatNumber,
  getCatalogItemName,
  getErrorMessage,
} from "./solverFormat";

type ActionDraft = {
  memberIndex: number;
  skillId: number | undefined;
  targetIndex: number;
  selectedElement: string;
  damageLimiterOn: boolean;
};

type SwapDraft = {
  posA: number;
  posB: number;
};

type PinnedDraft = {
  preOdLevel: number;
  postOdLevel: number;
  frontMemberOrder: number[];
  roleAbilityActivations: number[];
  actions: ActionDraft[];
};

type ManualDraft = {
  preOdLevel: number;
  postOdLevel: number;
  swaps: SwapDraft[];
  roleAbilityActivations: number[];
  actions: ActionDraft[];
};

const MAX_VISIBLE_TURNS = 30;
/** 单回合最多支持 6 人行动（含同步后排同动）。 */
const MAX_ACTIONS = 6;

const TARGET_OPTIONS: readonly { value: number; label: string }[] = [
  { value: -1, label: "敌方主目标（主 Boss · 槽位 1）" },
  { value: -2, label: "敌方召唤物（槽位 2）" },
  { value: -3, label: "敌方召唤物（槽位 3）" },
  { value: 0, label: "我方槽位 1" },
  { value: 1, label: "我方槽位 2" },
  { value: 2, label: "我方槽位 3" },
  { value: 3, label: "我方槽位 4" },
  { value: 4, label: "我方槽位 5" },
  { value: 5, label: "我方槽位 6" },
];

const IMMERSION_ELEMENT_LABELS: Record<string, string> = {
  Thunder: "Thunder（雷）",
  Light: "Light（光）",
  Dark: "Dark（暗）",
};

const DEFAULT_IMMERSION_ELEMENTS = ["Thunder", "Light", "Dark"] as const;

function createEmptyAction(): ActionDraft {
  return {
    memberIndex: 0,
    skillId: undefined,
    targetIndex: -1,
    selectedElement: "",
    damageLimiterOn: false,
  };
}

function createEmptyManualDraft(): ManualDraft {
  return {
    preOdLevel: 0,
    postOdLevel: 0,
    swaps: [],
    roleAbilityActivations: [],
    actions: [],
  };
}

function createEmptyPinnedDraft(): PinnedDraft {
  return {
    preOdLevel: 0,
    postOdLevel: 0,
    frontMemberOrder: [],
    roleAbilityActivations: [],
    actions: [],
  };
}

function toActionDraft(action: {
  memberIndex?: number;
  skillId?: number;
  targetIndex?: number;
  selectedElement?: string;
  damageLimiterOn?: boolean;
}): ActionDraft {
  return {
    memberIndex: action.memberIndex ?? 0,
    skillId: action.skillId,
    targetIndex: action.targetIndex ?? -1,
    selectedElement: action.selectedElement ?? "",
    damageLimiterOn: Boolean(action.damageLimiterOn),
  };
}

function toManualDraft(turn: TurnDecisionDto | undefined): ManualDraft {
  if (!turn) {
    return createEmptyManualDraft();
  }
  return {
    preOdLevel: turn.preOdLevel ?? 0,
    postOdLevel: turn.postOdLevel ?? 0,
    swaps: (turn.swaps ?? []).map((swap) => ({
      posA: swap.posA ?? 0,
      posB: swap.posB ?? 0,
    })),
    roleAbilityActivations: [...(turn.roleAbilityActivations ?? [])],
    // 完整保留已有预设中的全部行动，不再截断超过 3 条的条目
    actions: (turn.actions ?? []).map(toActionDraft),
  };
}

function toManualTurn(draft: ManualDraft): TurnDecisionDto {
  return {
    preOdLevel: draft.preOdLevel,
    postOdLevel: draft.postOdLevel,
    swaps: draft.swaps.map((swap) => ({
      posA: swap.posA,
      posB: swap.posB,
    })),
    ...(draft.roleAbilityActivations.length > 0
      ? { roleAbilityActivations: [...draft.roleAbilityActivations] }
      : {}),
    actions: draft.actions.map((action) => ({
      memberIndex: action.memberIndex,
      skillId: action.skillId,
      targetIndex: action.targetIndex,
      ...(action.selectedElement.trim()
        ? { selectedElement: action.selectedElement.trim() }
        : {}),
      ...(action.damageLimiterOn ? { damageLimiterOn: true } : {}),
    })),
  };
}

function toPinnedDraft(turn: PinnedTurn | undefined): PinnedDraft {
  if (!turn) {
    return createEmptyPinnedDraft();
  }
  return {
    preOdLevel: turn.preOdLevel ?? 0,
    postOdLevel: turn.postOdLevel ?? 0,
    frontMemberOrder: [...(turn.frontMemberOrder ?? [])],
    roleAbilityActivations: [...(turn.roleAbilityActivations ?? [])],
    // 完整保留已有钉选中的全部行动，不再截断超过 3 条的条目
    actions: (turn.actions ?? []).map(toActionDraft),
  };
}

function resolvePinnedSubTurn(turn: PinnedTurn): number {
  return turn.subTurn ?? 0;
}

function formatPinnedTurnLabel(turn: number, subTurn = 0): string {
  return subTurn > 0 ? `T${turn}.${subTurn}` : `T${turn}`;
}

function toPinnedTurn(
  turnNumber: number,
  subTurn: number,
  draft: PinnedDraft,
): PinnedTurn {
  const actions: PinnedAction[] = draft.actions.map((action) => ({
    memberIndex: action.memberIndex,
    skillId: action.skillId,
    targetIndex: action.targetIndex,
    ...(action.selectedElement.trim()
      ? { selectedElement: action.selectedElement.trim() }
      : {}),
    ...(action.damageLimiterOn ? { damageLimiterOn: true } : {}),
  }));
  return {
    turn: turnNumber,
    // 子回合 0 与缺省语义一致，省略 subTurn 以保持导出 JSON 向后兼容
    ...(subTurn > 0 ? { subTurn } : {}),
    preOdLevel: draft.preOdLevel,
    postOdLevel: draft.postOdLevel,
    ...(draft.frontMemberOrder.length > 0
      ? { frontMemberOrder: [...draft.frontMemberOrder] }
      : {}),
    ...(draft.roleAbilityActivations.length > 0
      ? { roleAbilityActivations: [...draft.roleAbilityActivations] }
      : {}),
    actions,
  };
}

function clampOdLevel(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.min(5, Math.max(0, Math.round(value)));
}

function clampSlot(value: number): number {
  if (!Number.isFinite(value)) {
    return 0;
  }
  return Math.min(5, Math.max(0, Math.round(value)));
}

function OdSelect({
  id,
  value,
  onChange,
}: {
  id: string;
  value: number;
  onChange: (value: number) => void;
}) {
  return (
    <Select
      id={id}
      className="tabular-nums"
      value={String(clampOdLevel(value))}
      onChange={(event) => onChange(clampOdLevel(Number(event.target.value)))}
    >
      {Array.from({ length: 6 }, (_, level) => (
        <option key={level} value={String(level)}>
          {level === 0 ? "无 OD" : `OD ${level}`}
        </option>
      ))}
    </Select>
  );
}

type SkillSelectProps = {
  id?: string;
  value: number | undefined;
  onChange: (value: number | undefined) => void;
  availableSkills: readonly AvailableSkillDto[];
  catalogSkills: readonly CatalogIndexItem[];
};

function SkillSelect({
  id,
  value,
  onChange,
  availableSkills,
  catalogSkills,
}: SkillSelectProps) {
  const knownIds = new Set<number>([-1]);
  availableSkills.forEach((skill) => {
    if (skill.id !== undefined) {
      knownIds.add(skill.id);
    }
  });
  catalogSkills.forEach((skill) => {
    const parsed = Number(skill.id);
    if (Number.isInteger(parsed)) {
      knownIds.add(parsed);
    }
  });
  const unknownValue =
    value !== undefined && Number.isInteger(value) && !knownIds.has(value)
      ? value
      : undefined;

  return (
    <Select
      id={id}
      className="tabular-nums"
      value={value === undefined ? "" : String(value)}
      onChange={(event) => {
        const raw = event.target.value;
        onChange(raw === "" ? undefined : Number(raw));
      }}
    >
      <option value="">未指定技能</option>
      <option value="-1">普通攻击（-1）</option>
      {unknownValue !== undefined && (
        <option value={String(unknownValue)}>手动技能 #{unknownValue}</option>
      )}
      {availableSkills.length > 0 && (
        <optgroup label="当前成员可用技能">
          {availableSkills.map((skill, index) => (
            <option
              key={`available-${skill.id ?? index}`}
              value={skill.id === undefined ? "" : String(skill.id)}
              disabled={skill.id === undefined}
            >
              {[
                skill.nameZh || skill.nameJa || skill.label || "未命名技能",
                skill.spCost !== undefined ? `SP ${skill.spCost}` : null,
              ]
                .filter(Boolean)
                .join(" · ")}
            </option>
          ))}
        </optgroup>
      )}
      {catalogSkills.length > 0 && availableSkills.length === 0 && (
        <optgroup label="技能目录">
          {catalogSkills.map((skill, index) => {
            const numericId = Number(skill.id);
            const optionValue = Number.isInteger(numericId)
              ? String(numericId)
              : `catalog-${index}`;
            return (
              <option
                key={`catalog-${skill.id ?? index}`}
                value={optionValue}
                disabled={!Number.isInteger(numericId)}
              >
                {getCatalogItemName(skill)}
                {skill.id ? ` · #${skill.id}` : ""}
              </option>
            );
          })}
        </optgroup>
      )}
    </Select>
  );
}

type ActionEditorProps = {
  prefix: string;
  action: ActionDraft;
  onChange: (patch: Partial<ActionDraft>) => void;
  onRemove: () => void;
  memberStat?: MemberStatResponse;
  teamHasDamageLimiterOrb: boolean;
  availableSkills: readonly AvailableSkillDto[];
  catalogSkills: readonly CatalogIndexItem[];
};

function ActionEditor({
  prefix,
  action,
  onChange,
  onRemove,
  memberStat,
  teamHasDamageLimiterOrb,
  availableSkills,
  catalogSkills,
}: ActionEditorProps) {
  const selectableElements = memberStat?.roleAbility?.selectableElements ?? [];
  const showImmersionSelect =
    selectableElements.length > 0 || action.selectedElement.trim().length > 0;
  const immersionOptions = Array.from(
    new Set([
      ...(selectableElements.length > 0
        ? selectableElements
        : DEFAULT_IMMERSION_ELEMENTS),
      ...(action.selectedElement.trim() ? [action.selectedElement.trim()] : []),
    ]),
  );
  const showDamageLimiterSwitch =
    teamHasDamageLimiterOrb ||
    Boolean(memberStat?.hasDamageLimiterOrb) ||
    action.damageLimiterOn;
  const isKnownTarget = TARGET_OPTIONS.some(
    (option) => option.value === action.targetIndex,
  );

  return (
    <div className="space-y-2.5 rounded-lg border border-border/70 bg-background/50 p-3">
      <div className="grid gap-2 md:grid-cols-[minmax(0,110px)_minmax(0,1fr)_minmax(0,100px)_minmax(0,190px)_auto] md:items-end">
        <div className="space-y-1">
          <Label htmlFor={`${prefix}-member`}>成员槽位</Label>
          <Select
            id={`${prefix}-member`}
            className="tabular-nums"
            value={String(clampSlot(action.memberIndex))}
            onChange={(event) =>
              onChange({ memberIndex: clampSlot(Number(event.target.value)) })
            }
          >
            {Array.from({ length: 6 }, (_, index) => (
              <option key={index} value={String(index)}>
                槽位 {index + 1}
              </option>
            ))}
          </Select>
        </div>
        <div className="space-y-1">
          <Label htmlFor={`${prefix}-skill-select`}>技能选择</Label>
          <SkillSelect
            id={`${prefix}-skill-select`}
            value={action.skillId}
            availableSkills={availableSkills}
            catalogSkills={catalogSkills}
            onChange={(skillId) => onChange({ skillId })}
          />
        </div>
        <div className="space-y-1">
          <Label htmlFor={`${prefix}-skill-id`}>技能 ID</Label>
          <Input
            id={`${prefix}-skill-id`}
            type="number"
            min={-1}
            inputMode="numeric"
            className="tabular-nums"
            value={action.skillId === undefined ? "" : String(action.skillId)}
            placeholder="-1 为普攻"
            onChange={(event) => {
              const raw = event.target.value;
              if (raw.trim() === "") {
                onChange({ skillId: undefined });
                return;
              }
              const parsed = Number(raw);
              if (Number.isInteger(parsed) && parsed >= -1) {
                onChange({ skillId: parsed });
              }
            }}
          />
        </div>
        <div className="space-y-1">
          <Label htmlFor={`${prefix}-target`}>目标</Label>
          <Select
            id={`${prefix}-target`}
            className="tabular-nums"
            value={String(action.targetIndex)}
            onChange={(event) => {
              const parsed = Number(event.target.value);
              if (Number.isInteger(parsed)) {
                onChange({ targetIndex: parsed });
              }
            }}
          >
            {!isKnownTarget && (
              <option value={String(action.targetIndex)}>
                自定义目标 #{action.targetIndex}
              </option>
            )}
            <optgroup label="敌方目标（主 Boss / 召唤物）">
              {TARGET_OPTIONS.filter((option) => option.value < 0).map(
                (option) => (
                  <option key={option.value} value={String(option.value)}>
                    {option.label}
                  </option>
                ),
              )}
            </optgroup>
            <optgroup label="我方目标">
              {TARGET_OPTIONS.filter((option) => option.value >= 0).map(
                (option) => (
                  <option key={option.value} value={String(option.value)}>
                    {option.label}
                  </option>
                ),
              )}
            </optgroup>
          </Select>
        </div>
        <Button
          type="button"
          variant="ghost"
          size="icon"
          aria-label="删除行动"
          onClick={onRemove}
        >
          <Trash2 className="h-4 w-4" aria-hidden="true" />
        </Button>
      </div>

      {(showImmersionSelect || showDamageLimiterSwitch) && (
        <div className="flex flex-wrap items-center gap-2 border-t border-dashed border-border/70 pt-2.5">
          {showImmersionSelect && (
            <div className="flex items-center gap-2 rounded-full border border-border/70 bg-muted/30 py-1 pl-3 pr-1">
              <Label
                htmlFor={`${prefix}-element`}
                className="shrink-0 text-xs text-muted-foreground"
              >
                沉浸属性
              </Label>
              <Select
                id={`${prefix}-element`}
                value={action.selectedElement}
                className="h-7 w-[150px] rounded-full border-border/60 bg-background/70 px-2.5 text-xs"
                onChange={(event) =>
                  onChange({ selectedElement: event.target.value })
                }
              >
                <option value="">未指定</option>
                {immersionOptions.map((element) => (
                  <option key={element} value={element}>
                    {IMMERSION_ELEMENT_LABELS[element] ?? element}
                  </option>
                ))}
              </Select>
            </div>
          )}

          {showDamageLimiterSwitch && (
            <div
              className={cn(
                "flex items-center gap-2 rounded-full border px-3 py-1.5 transition-colors",
                action.damageLimiterOn
                  ? "border-warning/50 bg-warning/10 text-foreground dark:bg-warning/15"
                  : "border-border/70 bg-muted/30 text-muted-foreground",
              )}
            >
              <Switch
                id={`${prefix}-damage-limiter`}
                checked={action.damageLimiterOn}
                onCheckedChange={(checked) =>
                  onChange({ damageLimiterOn: checked })
                }
              />
              <Label
                htmlFor={`${prefix}-damage-limiter`}
                className={cn(
                  "cursor-pointer text-xs tabular-nums",
                  action.damageLimiterOn
                    ? "text-foreground"
                    : "text-muted-foreground",
                )}
              >
                伤害值限制（1 伤）
              </Label>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

type RoleAbilityActivationBarProps = {
  prefix: string;
  party: readonly PartyMemberRequest[];
  memberStats: readonly MemberStatResponse[];
  selectedIndices: readonly number[];
  onToggle: (memberIndex: number) => void;
};

function RoleAbilityActivationBar({
  prefix,
  party,
  memberStats,
  selectedIndices,
  onToggle,
}: RoleAbilityActivationBarProps) {
  const candidates = new Map<
    number,
    { label: string; title?: string; presetOnly: boolean }
  >();

  memberStats.forEach((stat, arrayIndex) => {
    const memberIndex = stat.index ?? arrayIndex;
    const ability = stat.roleAbility;
    if (ability?.activatable && ability?.supportedInSimulator) {
      const partyMember =
        party.find((item) => item.index === memberIndex) ?? party[memberIndex];
      const name =
        ability.nameZh ||
        ability.nameJa ||
        stat.characterLabel ||
        partyMember?.characterLabel ||
        ability.label ||
        "角色能力";
      candidates.set(memberIndex, {
        label: `槽位 ${memberIndex + 1} · ${name}`,
        ...(ability.descriptionZh || ability.descriptionJa
          ? { title: ability.descriptionZh || ability.descriptionJa }
          : {}),
        presetOnly: false,
      });
    }
  });

  // 兼容展示预设中已存在的激活索引，避免编辑时静默丢失
  selectedIndices.forEach((memberIndex) => {
    if (candidates.has(memberIndex)) {
      return;
    }
    const stat = memberStats.find(
      (item, arrayIndex) => (item.index ?? arrayIndex) === memberIndex,
    );
    const partyMember =
      party.find((item) => item.index === memberIndex) ?? party[memberIndex];
    const fallbackName =
      stat?.roleAbility?.nameZh ||
      stat?.characterLabel ||
      partyMember?.characterLabel ||
      "预设能力";
    candidates.set(memberIndex, {
      label: `槽位 ${memberIndex + 1} · ${fallbackName}（预设）`,
      presetOnly: true,
    });
  });

  const sortedEntries = Array.from(candidates.entries()).sort(
    ([indexA], [indexB]) => indexA - indexB,
  );

  if (sortedEntries.length === 0) {
    return null;
  }

  return (
    <div className="space-y-2 rounded-lg border border-border/70 bg-muted/20 p-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <Label className="flex items-center gap-1.5 text-xs font-medium">
          <Sparkles className="h-3.5 w-3.5 text-primary" aria-hidden="true" />
          角色能力激活
        </Label>
        <span className="text-[11px] text-muted-foreground">
          勾选本回合主动触发的角色职能能力（神威 / 鬼神 / 总攻击）
        </span>
      </div>
      <div className="flex flex-wrap gap-2">
        {sortedEntries.map(([memberIndex, meta]) => {
          const checked = selectedIndices.includes(memberIndex);
          const inputId = `${prefix}-role-ability-${memberIndex}`;
          return (
            <label
              key={memberIndex}
              htmlFor={inputId}
              title={meta.title}
              className={cn(
                "inline-flex cursor-pointer items-center gap-2 rounded-md border px-2.5 py-1.5 text-xs transition-colors",
                checked
                  ? "border-primary bg-primary/10 text-primary"
                  : "border-border bg-background text-foreground hover:bg-accent",
                meta.presetOnly && !checked && "text-muted-foreground",
              )}
            >
              <input
                id={inputId}
                type="checkbox"
                checked={checked}
                onChange={() => onToggle(memberIndex)}
                className="h-3.5 w-3.5 rounded border-border accent-primary"
              />
              <span className="tabular-nums">{meta.label}</span>
            </label>
          );
        })}
      </div>
    </div>
  );
}

export type PinnedTimelineEditorProps = {
  skills?: CatalogIndexItem[];
};

export function PinnedTimelineEditor({ skills }: PinnedTimelineEditorProps) {
  const party = usePlannerStore((state) => state.party);
  const calcStats = usePlannerStore((state) => state.calcStats);
  const targetTurns = usePlannerStore(
    (state) => state.solveOptions.targetTurns,
  );
  const pinnedTurns = usePlannerStore((state) => state.pinnedTurns);
  const manualTurns = usePlannerStore((state) => state.manualTurns);
  const simulationResult = usePlannerStore((state) => state.simulationResult);
  const upsertPinnedTurn = usePlannerStore((state) => state.upsertPinnedTurn);
  const removePinnedTurn = usePlannerStore((state) => state.removePinnedTurn);
  const clearPinnedTurns = usePlannerStore((state) => state.clearPinnedTurns);
  const setManualTurns = usePlannerStore((state) => state.setManualTurns);
  const removeManualTurn = usePlannerStore((state) => state.removeManualTurn);
  const clearManualTurns = usePlannerStore((state) => state.clearManualTurns);
  const buildSimulateRequest = usePlannerStore(
    (state) => state.buildSimulateRequest,
  );
  const setSimulationResult = usePlannerStore(
    (state) => state.setSimulationResult,
  );
  const setWorkspaceTab = useUiStore((state) => state.setActiveTab);
  const { mutateAsync: simulateBattle } = useSimulateMutation();

  const safeTargetTurns = Math.min(
    MAX_VISIBLE_TURNS,
    Math.max(1, Math.floor(Number.isFinite(targetTurns) ? targetTurns : 1)),
  );
  const [selectedTurn, setSelectedTurn] = useState(1);
  const [selectedSubTurn, setSelectedSubTurn] = useState(0);
  const [pinnedDraft, setPinnedDraft] =
    useState<PinnedDraft>(createEmptyPinnedDraft);
  const [manualDraft, setManualDraft] =
    useState<ManualDraft>(createEmptyManualDraft);
  const [editorTab, setEditorTab] = useState<"pinned" | "manual">("pinned");
  const [validationError, setValidationError] = useState<string | null>(null);
  const [simulateError, setSimulateError] = useState<string | null>(null);
  const [simulateSuccess, setSimulateSuccess] = useState<string | null>(null);
  const [isSimulating, setIsSimulating] = useState(false);
  const mountedRef = useRef(true);
  const simulateRequestVersionRef = useRef(0);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      simulateRequestVersionRef.current += 1;
    };
  }, []);

  useEffect(() => {
    if (selectedTurn > safeTargetTurns) {
      setSelectedTurn(safeTargetTurns);
    }
  }, [safeTargetTurns, selectedTurn]);

  const currentPinnedTurn = useMemo(
    () =>
      pinnedTurns.find(
        (item) =>
          item.turn === selectedTurn &&
          resolvePinnedSubTurn(item) === selectedSubTurn,
      ),
    [pinnedTurns, selectedTurn, selectedSubTurn],
  );
  const selectedTurnPins = useMemo(
    () =>
      pinnedTurns
        .filter((item) => item.turn === selectedTurn)
        .sort(
          (left, right) => resolvePinnedSubTurn(left) - resolvePinnedSubTurn(right),
        ),
    [pinnedTurns, selectedTurn],
  );
  const currentManualTurn = manualTurns[selectedTurn - 1];

  useEffect(() => {
    setPinnedDraft(toPinnedDraft(currentPinnedTurn));
  }, [currentPinnedTurn]);

  useEffect(() => {
    setManualDraft(toManualDraft(currentManualTurn));
  }, [manualTurns, selectedTurn]);

  useEffect(() => {
    if (pinnedTurns.length === 0 && manualTurns.length === 0) {
      setValidationError(null);
    }
  }, [pinnedTurns.length, manualTurns.length]);

  const catalogSkills = useMemo(() => skills ?? [], [skills]);

  const selectedMemberIndex = Math.min(
    5,
    Math.max(
      0,
      editorTab === "manual"
        ? (manualDraft.actions[0]?.memberIndex ?? 0)
        : (pinnedDraft.actions[0]?.memberIndex ?? 0),
    ),
  );

  const getMemberStat = (
    memberIndex: number,
  ): MemberStatResponse | undefined => {
    return calcStats?.members?.find(
      (member, index) => (member.index ?? index) === memberIndex,
    );
  };

  const getMemberSkills = (
    memberIndex: number,
  ): readonly AvailableSkillDto[] => {
    const statsMember = getMemberStat(memberIndex);
    if (statsMember?.availableSkills && statsMember.availableSkills.length > 0) {
      return statsMember.availableSkills;
    }
    return [];
  };

  const toggleRoleAbilityActivation = (
    mode: "pinned" | "manual",
    memberIndex: number,
  ) => {
    const toggle = (list: number[]) =>
      list.includes(memberIndex)
        ? list.filter((item) => item !== memberIndex)
        : [...list, memberIndex].sort((a, b) => a - b);
    if (mode === "pinned") {
      setPinnedDraft((current) => ({
        ...current,
        roleAbilityActivations: toggle(current.roleAbilityActivations),
      }));
    } else {
      setManualDraft((current) => ({
        ...current,
        roleAbilityActivations: toggle(current.roleAbilityActivations),
      }));
    }
  };

  const saveManualDraft = (draft: ManualDraft = manualDraft): TurnDecisionDto[] => {
    const nextTurns: TurnDecisionDto[] = manualTurns.map((turn) => ({
      ...turn,
      swaps: [...(turn.swaps ?? [])],
      actions: [...(turn.actions ?? [])],
      ...(turn.roleAbilityActivations
        ? { roleAbilityActivations: [...turn.roleAbilityActivations] }
        : {}),
    }));
    while (nextTurns.length < selectedTurn) {
      nextTurns.push(createEmptyManualDraft());
    }
    nextTurns[selectedTurn - 1] = toManualTurn(draft);
    // 使用整表替换，避免 updateManualTurn 的浅合并保留已清空的 roleAbilityActivations
    setManualTurns(nextTurns);
    return nextTurns;
  };

  const appendManualTurn = () => {
    const nextIndex = manualTurns.length + 1;
    const nextTurns = [
      ...manualTurns.map((turn) => ({
        ...turn,
        swaps: [...(turn.swaps ?? [])],
        actions: [...(turn.actions ?? [])],
        ...(turn.roleAbilityActivations
          ? { roleAbilityActivations: [...turn.roleAbilityActivations] }
          : {}),
      })),
      createEmptyManualDraft(),
    ];
    setManualTurns(nextTurns);
    setSelectedTurn(nextIndex);
    setSelectedSubTurn(0);
  };

  const handleClearManual = () => {
    clearManualTurns();
    setManualDraft(createEmptyManualDraft());
  };

  const handleSavePinned = () => {
    upsertPinnedTurn(toPinnedTurn(selectedTurn, selectedSubTurn, pinnedDraft));
    setValidationError(null);
  };

  const handleClearPinned = () => {
    clearPinnedTurns();
    setPinnedDraft(createEmptyPinnedDraft());
  };

  const handleRemovePinned = () => {
    removePinnedTurn(selectedTurn, selectedSubTurn);
    setPinnedDraft(createEmptyPinnedDraft());
  };

  const handleSimulate = async () => {
    setValidationError(null);
    setSimulateError(null);
    setSimulateSuccess(null);

    const requestVersion = simulateRequestVersionRef.current + 1;
    simulateRequestVersionRef.current = requestVersion;

    const partyError = validatePartyForExecution(party);
    if (partyError) {
      setValidationError(partyError);
      return;
    }
    if (manualTurns.length === 0) {
      setValidationError("请至少添加 1 个手动回合，再执行手动复演。");
      return;
    }

    setIsSimulating(true);
    try {
      setSimulationResult(null);
      const nextTurns = saveManualDraft();
      // buildSimulateRequest 会自动透传当前受击与概率口径，避免复演与求解配置不一致
      const request = buildSimulateRequest();
      const turnCount = Math.max(manualTurns.length, selectedTurn);
      request.turns = nextTurns.slice(0, turnCount);
      const data = await simulateBattle(request);
      if (
        !mountedRef.current ||
        simulateRequestVersionRef.current !== requestVersion
      ) {
        return;
      }
      setSimulationResult(data);
      const resultTurnCount = data.turns?.length ?? turnCount;
      const lastState = data.finalState;
      const totalDamage =
        lastState?.totalDamage ??
        data.turns?.[data.turns.length - 1]?.state?.totalDamage;
      const maxSingleDamage =
        lastState?.maxSingleDamage ??
        data.turns?.[data.turns.length - 1]?.state?.maxSingleDamage;
      const estimatedScore = data.scoreEstimate?.totalScore;
      setSimulateSuccess(
        `复演完成：${resultTurnCount} 回合 · 总伤 ${formatNumber(totalDamage)} · 单次最高伤 ${formatNumber(maxSingleDamage)} · 预估分数 ${formatNumber(estimatedScore)}`,
      );
    } catch (error) {
      if (
        mountedRef.current &&
        simulateRequestVersionRef.current === requestVersion
      ) {
        setSimulateError(getErrorMessage(error, "手动复演失败，请检查配置后重试。"));
      }
    } finally {
      if (
        mountedRef.current &&
        simulateRequestVersionRef.current === requestVersion
      ) {
        setIsSimulating(false);
      }
    }
  };

  // 伤害值限制为全队开关：任一成员持有宝玉或已精通对应被动时，全队动作均可切换。
  const teamHasDamageLimiterOrb = (calcStats?.members ?? []).some((member) =>
    Boolean(member.hasDamageLimiterOrb),
  );

  const renderActionEditor = (
    mode: "pinned" | "manual",
    action: ActionDraft,
    index: number,
  ) => {
    const prefix = `${mode}-${selectedTurn}-${selectedSubTurn}-${index}`;
    const updateAction = (patch: Partial<ActionDraft>) => {
      if (mode === "pinned") {
        setPinnedDraft((current) => ({
          ...current,
          actions: current.actions.map((item, itemIndex) =>
            itemIndex === index ? { ...item, ...patch } : item,
          ),
        }));
      } else {
        setManualDraft((current) => ({
          ...current,
          actions: current.actions.map((item, itemIndex) =>
            itemIndex === index ? { ...item, ...patch } : item,
          ),
        }));
      }
    };
    const removeAction = () => {
      if (mode === "pinned") {
        setPinnedDraft((current) => ({
          ...current,
          actions: current.actions.filter((_, itemIndex) => itemIndex !== index),
        }));
      } else {
        setManualDraft((current) => ({
          ...current,
          actions: current.actions.filter((_, itemIndex) => itemIndex !== index),
        }));
      }
    };
    return (
      <ActionEditor
        key={prefix}
        prefix={prefix}
        action={action}
        onChange={updateAction}
        onRemove={removeAction}
        memberStat={getMemberStat(action.memberIndex)}
        teamHasDamageLimiterOrb={teamHasDamageLimiterOrb}
        availableSkills={getMemberSkills(action.memberIndex)}
        catalogSkills={catalogSkills}
      />
    );
  };

  const simulateTurns = simulationResult?.turns ?? [];
  const simulationFinalState = simulationResult?.finalState;
  const simulationTotalDamage =
    simulationFinalState?.totalDamage ??
    simulateTurns[simulateTurns.length - 1]?.state?.totalDamage;
  const simulationMaxSingleDamage =
    simulationFinalState?.maxSingleDamage ??
    simulateTurns[simulateTurns.length - 1]?.state?.maxSingleDamage;

  return (
    <Card className="border-border/70 shadow-card tabular-nums">
      <CardHeader>
        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
          <div className="space-y-1.5">
            <CardTitle className="flex items-center gap-2">
              <Pin className="h-4 w-4" aria-hidden="true" />
              钉选时间轴与手动轴
            </CardTitle>
            <CardDescription>
              逐回合设置钉选约束或手动行动；手动复演自动沿用当前受击与概率口径，结果由后端返回。
            </CardDescription>
          </div>
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={handleClearPinned}
              disabled={pinnedTurns.length === 0}
            >
              <RotateCcw className="h-4 w-4" aria-hidden="true" />
              清空全部钉选
            </Button>
            <Button
              type="button"
              size="sm"
              onClick={() => void handleSimulate()}
              disabled={isSimulating}
            >
              {isSimulating ? (
                <RefreshCw className="h-4 w-4 animate-spin" aria-hidden="true" />
              ) : (
                <Play className="h-4 w-4" aria-hidden="true" />
              )}
              {isSimulating ? "复演中…" : "手动复演"}
            </Button>
          </div>
        </div>
      </CardHeader>
      <CardContent className="space-y-5">
        <div
          className="grid grid-cols-2 gap-2 sm:grid-cols-4 lg:grid-cols-6 xl:grid-cols-10"
          role="group"
          aria-label="回合时间轴"
        >
          {Array.from({ length: safeTargetTurns }, (_, index) => {
            const turnNumber = index + 1;
            const turnPins = pinnedTurns
              .filter((item) => item.turn === turnNumber)
              .sort(
                (left, right) =>
                  resolvePinnedSubTurn(left) - resolvePinnedSubTurn(right),
              );
            const primaryPin = turnPins[0];
            const manualTurn = manualTurns[turnNumber - 1];
            const isSelected = selectedTurn === turnNumber;
            return (
              <div
                key={turnNumber}
                className={cn(
                  "min-h-[84px] overflow-hidden rounded-lg border transition-[border-color,background-color,box-shadow]",
                  turnPins.length > 0
                    ? "border-primary bg-primary/5 shadow-sm"
                    : "border-border/70 bg-background/60",
                  isSelected &&
                    "ring-2 ring-primary ring-offset-1 ring-offset-background",
                )}
              >
                <button
                  type="button"
                  onClick={() => {
                    setSelectedTurn(turnNumber);
                    setSelectedSubTurn(0);
                  }}
                  aria-pressed={isSelected && selectedSubTurn === 0}
                  className="w-full rounded-t-lg px-3 pb-1 pt-2 text-left transition-colors hover:bg-accent/70 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring"
                >
                  <span className="flex items-center justify-between gap-1">
                    <span className="font-mono text-sm font-semibold tabular-nums">
                      T{turnNumber}
                    </span>
                    {turnPins.length > 0 ? (
                      <span className="rounded-md bg-primary px-1.5 py-0.5 text-[10px] font-medium text-primary-foreground tabular-nums">
                        已钉选 {turnPins.length}
                      </span>
                    ) : (
                      <span className="rounded-md border border-border px-1.5 py-0.5 text-[10px] font-medium text-muted-foreground">
                        自由
                      </span>
                    )}
                  </span>
                  <span className="mt-2 block text-[11px] leading-4 text-muted-foreground tabular-nums">
                    {primaryPin
                      ? `OD ${primaryPin.preOdLevel ?? 0}→${primaryPin.postOdLevel ?? 0} · ${primaryPin.actions?.length ?? 0} 行动`
                      : "无钉选约束"}
                  </span>
                  <span className="mt-1 block truncate text-[11px] leading-4 text-muted-foreground tabular-nums">
                    {manualTurn
                      ? `手动 OD ${manualTurn.preOdLevel ?? 0}→${manualTurn.postOdLevel ?? 0} · ${manualTurn.actions?.length ?? 0} 行动`
                      : "未填写手动轴"}
                  </span>
                </button>
                {turnPins.length > 0 && (
                  <div className="flex flex-wrap gap-1 px-2 pb-2">
                    {turnPins.map((pin) => {
                      const pinSubTurn = resolvePinnedSubTurn(pin);
                      const label = formatPinnedTurnLabel(turnNumber, pinSubTurn);
                      const badgeSelected =
                        isSelected && selectedSubTurn === pinSubTurn;
                      return (
                        <button
                          key={label}
                          type="button"
                          onClick={() => {
                            setSelectedTurn(turnNumber);
                            setSelectedSubTurn(pinSubTurn);
                          }}
                          aria-pressed={badgeSelected}
                          title={`编辑钉选 ${label}`}
                          className={cn(
                            "inline-flex min-w-7 items-center justify-center whitespace-nowrap rounded-md border px-1.5 py-0.5 font-mono text-[10px] font-semibold leading-4 transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-1 focus-visible:ring-offset-background",
                            badgeSelected
                              ? "border-primary bg-primary text-primary-foreground shadow-sm"
                              : "border-primary/25 bg-primary/10 text-foreground hover:border-primary/45 hover:bg-primary/15",
                          )}
                        >
                          {label}
                        </button>
                      );
                    })}
                  </div>
                )}
              </div>
            );
          })}
        </div>

        {validationError && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{validationError}</span>
          </div>
        )}

        {simulateError && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-lg border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive"
          >
            <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{simulateError}</span>
          </div>
        )}

        {simulateSuccess && (
          <div
            role="status"
            aria-live="polite"
            className="flex flex-col gap-3 rounded-lg border border-success/40 bg-success/10 px-3 py-3 text-sm sm:flex-row sm:items-center sm:justify-between"
          >
            <div className="flex items-start gap-2">
              <CheckCircle2
                className="mt-0.5 h-4 w-4 shrink-0 text-success"
                aria-hidden="true"
              />
              <span className="tabular-nums">{simulateSuccess}</span>
            </div>
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => setWorkspaceTab("results")}
            >
              <Eye className="h-4 w-4" aria-hidden="true" />
              查看详表
            </Button>
          </div>
        )}

        {simulationResult && !simulateSuccess && (
          <div className="flex flex-wrap items-center justify-between gap-3 rounded-lg border border-success/40 bg-success/10 px-3 py-2 text-sm">
            <span className="tabular-nums">
              已加载复演结果：{simulateTurns.length} 回合 · 总伤{" "}
              {formatNumber(simulationTotalDamage)} · 单次最高伤{" "}
              {formatNumber(simulationMaxSingleDamage)} · 预估分数{" "}
              {formatNumber(simulationResult.scoreEstimate?.totalScore)}
            </span>
            <Button
              type="button"
              size="sm"
              variant="outline"
              onClick={() => setWorkspaceTab("results")}
            >
              <Eye className="h-4 w-4" aria-hidden="true" />
              查看详表
            </Button>
          </div>
        )}

        <div className="rounded-xl border border-border/70 bg-muted/20 p-4">
          <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
            <div>
              <h4 className="text-sm font-semibold">
                编辑{" "}
                <span className="tabular-nums">
                  {formatPinnedTurnLabel(selectedTurn, selectedSubTurn)}
                </span>
              </h4>
              <p className="mt-1 text-xs text-muted-foreground">
                钉选约束会随求解请求提交；手动轴用于“手动复演”与结果查看。
              </p>
            </div>
            <Badge variant={currentPinnedTurn ? "default" : "outline"}>
              {currentPinnedTurn ? "本回合已钉选" : "本回合未钉选"}
            </Badge>
          </div>

          <Tabs
            value={editorTab}
            onValueChange={(value) => {
              if (value === "pinned" || value === "manual") {
                setEditorTab(value);
              }
            }}
          >
            <TabsList className="w-full sm:w-auto">
              <TabsTrigger value="pinned" className="flex-1 sm:flex-none">
                <Pin className="h-4 w-4" aria-hidden="true" />
                钉选约束
              </TabsTrigger>
              <TabsTrigger value="manual" className="flex-1 sm:flex-none">
                <Clock3 className="h-4 w-4" aria-hidden="true" />
                手动轴
              </TabsTrigger>
            </TabsList>

            <TabsContent value="pinned" className="space-y-4">
              <div className="flex flex-wrap items-end gap-3 rounded-lg border border-border/70 bg-background/60 p-3">
                <div className="w-36 space-y-1">
                  <Label htmlFor="pinned-sub-turn">子回合序号</Label>
                  <Input
                    id="pinned-sub-turn"
                    type="number"
                    min={0}
                    step={1}
                    className="tabular-nums"
                    value={String(selectedSubTurn)}
                    onChange={(event) => {
                      const raw = event.target.value;
                      const parsed = Number(raw);
                      if (
                        raw.trim() !== "" &&
                        Number.isInteger(parsed) &&
                        parsed >= 0
                      ) {
                        setSelectedSubTurn(parsed);
                      }
                    }}
                  />
                </div>
                <div className="min-w-0 flex-1 space-y-1.5">
                  <span className="block text-xs text-muted-foreground tabular-nums">
                    本回合已有钉选（0 为主回合，大于 0 对应 OD / 追加 / 恢复子回合）
                  </span>
                  {selectedTurnPins.length > 0 ? (
                    <div className="flex flex-wrap gap-1.5">
                      {selectedTurnPins.map((pin) => {
                        const pinSubTurn = resolvePinnedSubTurn(pin);
                        const label = formatPinnedTurnLabel(
                          selectedTurn,
                          pinSubTurn,
                        );
                        return (
                          <Button
                            key={label}
                            type="button"
                            size="sm"
                            variant={
                              selectedSubTurn === pinSubTurn
                                ? "default"
                                : "outline"
                            }
                            className="tabular-nums"
                            onClick={() => setSelectedSubTurn(pinSubTurn)}
                          >
                            {label}
                          </Button>
                        );
                      })}
                    </div>
                  ) : (
                    <p className="text-xs text-muted-foreground tabular-nums">
                      T{selectedTurn} 暂无钉选约束
                    </p>
                  )}
                </div>
              </div>

              <div className="flex flex-wrap gap-2">
                <Button type="button" size="sm" onClick={handleSavePinned}>
                  <Pin className="h-4 w-4" aria-hidden="true" />
                  钉选 / 更新本回合
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={handleRemovePinned}
                  disabled={!currentPinnedTurn}
                >
                  <X className="h-4 w-4" aria-hidden="true" />
                  取消钉选
                </Button>
              </div>

              <div className="grid gap-4 sm:grid-cols-2">
                <div className="space-y-2">
                  <Label htmlFor="pinned-pre-od">回合前 OD</Label>
                  <OdSelect
                    id="pinned-pre-od"
                    value={pinnedDraft.preOdLevel}
                    onChange={(preOdLevel) =>
                      setPinnedDraft((current) => ({ ...current, preOdLevel }))
                    }
                  />
                </div>
                <div className="space-y-2">
                  <Label htmlFor="pinned-post-od">回合后 OD</Label>
                  <OdSelect
                    id="pinned-post-od"
                    value={pinnedDraft.postOdLevel}
                    onChange={(postOdLevel) =>
                      setPinnedDraft((current) => ({ ...current, postOdLevel }))
                    }
                  />
                </div>
              </div>

              <RoleAbilityActivationBar
                prefix={`pinned-${selectedTurn}-${selectedSubTurn}`}
                party={party}
                memberStats={calcStats?.members ?? []}
                selectedIndices={pinnedDraft.roleAbilityActivations}
                onToggle={(memberIndex) =>
                  toggleRoleAbilityActivation("pinned", memberIndex)
                }
              />

              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <Label className="tabular-nums">
                    钉选行动（最多 {MAX_ACTIONS} 条）
                  </Label>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    disabled={pinnedDraft.actions.length >= MAX_ACTIONS}
                    onClick={() =>
                      setPinnedDraft((current) => ({
                        ...current,
                        actions: [...current.actions, createEmptyAction()],
                      }))
                    }
                  >
                    <Plus className="h-4 w-4" aria-hidden="true" />
                    添加行动
                  </Button>
                </div>
                {pinnedDraft.actions.length > 0 ? (
                  <div className="space-y-2">
                    {pinnedDraft.actions.map((action, index) =>
                      renderActionEditor("pinned", action, index),
                    )}
                  </div>
                ) : (
                  <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                    未指定具体行动时，仅钉选本回合的 OD 约束。
                  </p>
                )}
              </div>
            </TabsContent>

            <TabsContent value="manual" className="space-y-4">
              <div className="flex flex-wrap items-center gap-2">
                <Button
                  type="button"
                  size="sm"
                  onClick={() => saveManualDraft()}
                >
                  保存本回合手动轴
                </Button>
                {manualTurns.length < selectedTurn && (
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() => {
                      saveManualDraft();
                    }}
                  >
                    扩展至 T<span className="tabular-nums">{selectedTurn}</span>
                  </Button>
                )}
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={appendManualTurn}
                >
                  <Plus className="h-4 w-4" aria-hidden="true" />
                  添加回合
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={handleClearManual}
                  disabled={manualTurns.length === 0}
                >
                  <RotateCcw className="h-4 w-4" aria-hidden="true" />
                  清空手动轴
                </Button>
              </div>

              <div className="space-y-2">
                <Label>手动回合列表</Label>
                {manualTurns.length > 0 ? (
                  <div className="flex flex-wrap gap-2">
                    {manualTurns.map((turn, index) => (
                    <div
                      key={index}
                      className={cn(
                        "flex items-center gap-1 rounded-md border bg-background/60 px-2 py-1 text-xs",
                        selectedTurn === index + 1
                          ? "border-primary bg-primary/10 ring-1 ring-primary/20"
                          : "border-border/70",
                      )}
                    >
                      <button
                        type="button"
                        className="font-mono tabular-nums"
                        onClick={() => {
                          setSelectedTurn(index + 1);
                          setSelectedSubTurn(0);
                        }}
                      >
                        T{index + 1} · {turn.actions?.length ?? 0} 行动
                      </button>
                      <button
                        type="button"
                        aria-label={`删除 T${index + 1}`}
                        className="rounded p-0.5 text-muted-foreground hover:text-destructive"
                        onClick={() => {
                          removeManualTurn(index);
                          if (selectedTurn === index + 1) {
                            setSelectedTurn(
                              Math.max(
                                1,
                                Math.min(safeTargetTurns, manualTurns.length - 1),
                              ),
                            );
                          } else if (selectedTurn > index + 1) {
                            setSelectedTurn(selectedTurn - 1);
                          }
                        }}
                      >
                        <X className="h-3 w-3" aria-hidden="true" />
                      </button>
                    </div>
                    ))}
                  </div>
                ) : (
                  <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                    暂无手动回合。点击“添加回合”或“扩展至 T
                    <span className="tabular-nums">{selectedTurn}</span>
                    ”开始编辑。
                  </p>
                )}
              </div>

              <div className="grid gap-4 sm:grid-cols-2">
                <div className="space-y-2">
                  <Label htmlFor="manual-pre-od">回合前 OD</Label>
                  <OdSelect
                    id="manual-pre-od"
                    value={manualDraft.preOdLevel}
                    onChange={(preOdLevel) =>
                      setManualDraft((current) => ({ ...current, preOdLevel }))
                    }
                  />
                </div>
                <div className="space-y-2">
                  <Label htmlFor="manual-post-od">回合后 OD</Label>
                  <OdSelect
                    id="manual-post-od"
                    value={manualDraft.postOdLevel}
                    onChange={(postOdLevel) =>
                      setManualDraft((current) => ({ ...current, postOdLevel }))
                    }
                  />
                </div>
              </div>

              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <Label>换位操作</Label>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    onClick={() =>
                      setManualDraft((current) => ({
                        ...current,
                        swaps: [...current.swaps, { posA: 0, posB: 1 }],
                      }))
                    }
                  >
                    <Plus className="h-4 w-4" aria-hidden="true" />
                    添加换位
                  </Button>
                </div>
                {manualDraft.swaps.length > 0 ? (
                  <div className="space-y-2">
                    {manualDraft.swaps.map((swap, index) => (
                      <div
                        key={index}
                        className="grid gap-2 rounded-lg border border-border p-3 sm:grid-cols-[1fr_1fr_auto] sm:items-end"
                      >
                        <div className="space-y-1">
                          <Label htmlFor={`manual-swap-a-${index}`}>位置 A</Label>
                          <Select
                            id={`manual-swap-a-${index}`}
                            className="tabular-nums"
                            value={String(clampSlot(swap.posA))}
                            onChange={(event) => {
                              const posA = clampSlot(Number(event.target.value));
                              setManualDraft((current) => ({
                                ...current,
                                swaps: current.swaps.map((item, itemIndex) =>
                                  itemIndex === index ? { ...item, posA } : item,
                                ),
                              }));
                            }}
                          >
                            {Array.from({ length: 6 }, (_, slot) => (
                              <option key={slot} value={String(slot)}>
                                位置 {slot + 1}
                              </option>
                            ))}
                          </Select>
                        </div>
                        <div className="space-y-1">
                          <Label htmlFor={`manual-swap-b-${index}`}>位置 B</Label>
                          <Select
                            id={`manual-swap-b-${index}`}
                            className="tabular-nums"
                            value={String(clampSlot(swap.posB))}
                            onChange={(event) => {
                              const posB = clampSlot(Number(event.target.value));
                              setManualDraft((current) => ({
                                ...current,
                                swaps: current.swaps.map((item, itemIndex) =>
                                  itemIndex === index ? { ...item, posB } : item,
                                ),
                              }));
                            }}
                          >
                            {Array.from({ length: 6 }, (_, slot) => (
                              <option key={slot} value={String(slot)}>
                                位置 {slot + 1}
                              </option>
                            ))}
                          </Select>
                        </div>
                        <Button
                          type="button"
                          variant="ghost"
                          size="icon"
                          aria-label="删除换位"
                          onClick={() =>
                            setManualDraft((current) => ({
                              ...current,
                              swaps: current.swaps.filter(
                                (_, itemIndex) => itemIndex !== index,
                              ),
                            }))
                          }
                        >
                          <Trash2 className="h-4 w-4" aria-hidden="true" />
                        </Button>
                      </div>
                    ))}
                  </div>
                ) : (
                  <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                    本回合暂无换位操作。
                  </p>
                )}
              </div>

              <RoleAbilityActivationBar
                prefix={`manual-${selectedTurn}`}
                party={party}
                memberStats={calcStats?.members ?? []}
                selectedIndices={manualDraft.roleAbilityActivations}
                onToggle={(memberIndex) =>
                  toggleRoleAbilityActivation("manual", memberIndex)
                }
              />

              <div className="space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <Label className="tabular-nums">
                    手动行动（最多 {MAX_ACTIONS} 条）
                  </Label>
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    disabled={manualDraft.actions.length >= MAX_ACTIONS}
                    onClick={() =>
                      setManualDraft((current) => ({
                        ...current,
                        actions: [...current.actions, createEmptyAction()],
                      }))
                    }
                  >
                    <Plus className="h-4 w-4" aria-hidden="true" />
                    添加行动
                  </Button>
                </div>
                {manualDraft.actions.length > 0 ? (
                  <div className="space-y-2">
                    {manualDraft.actions.map((action, index) =>
                      renderActionEditor("manual", action, index),
                    )}
                  </div>
                ) : (
                  <p className="rounded-md border border-dashed border-border px-3 py-3 text-xs text-muted-foreground">
                    未添加行动时，仅复演 OD 与换位设置。
                  </p>
                )}
              </div>
            </TabsContent>
          </Tabs>
        </div>

        <p className="text-xs text-muted-foreground">
          当前编辑成员参考：槽位{" "}
          <span className="tabular-nums">{selectedMemberIndex + 1}</span>
          ；技能列表优先使用后端
          calcStats 返回的可用技能，离线时可使用目录或手动输入技能 ID。
        </p>
      </CardContent>
    </Card>
  );
}
