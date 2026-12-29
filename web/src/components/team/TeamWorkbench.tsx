import {
  AlertTriangle,
  CheckCircle2,
  Loader2,
  RefreshCw,
  Users,
} from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import {
  calcStats,
  useCatalogGrowthQuery,
  useCatalogIndexQuery,
  useCatalogTeamsQuery,
  type CalcStatsRequest,
  type MemberStatResponse,
  type PartyMemberRequest,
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
import { usePlannerStore } from "@/stores/plannerStore";

import { EquipAndStatsPanel } from "./EquipAndStatsPanel";
import { MemberSlotCard } from "./MemberSlotCard";
import { SynchroConfigCard } from "./SynchroConfigCard";
import { isAbortError } from "./types";

const CALC_DEBOUNCE_MS = 150;
const SLOT_GROUPS = [
  { title: "前排", indices: [0, 1, 2] },
  { title: "后排", indices: [3, 4, 5] },
] as const;

function getErrorMessage(error: unknown): string {
  if (error instanceof Error && error.message.trim()) {
    return error.message;
  }
  return "技能与偏向同步失败，请稍后重试。";
}

export function TeamWorkbench() {
  const party = usePlannerStore((state) => state.party);
  const synchro = usePlannerStore((state) => state.synchro);
  const setSynchro = usePlannerStore((state) => state.setSynchro);
  const calcStatsResult = usePlannerStore((state) => state.calcStats);
  const setCalcStats = usePlannerStore((state) => state.setCalcStats);
  const updatePartyMember = usePlannerStore(
    (state) => state.updatePartyMember,
  );
  const resetPartyMember = usePlannerStore(
    (state) => state.resetPartyMember,
  );

  const catalogQuery = useCatalogIndexQuery();
  const catalogTeamsQuery = useCatalogTeamsQuery();
  const catalogGrowthQuery = useCatalogGrowthQuery();
  const catalog = catalogQuery.data;
  const growthCatalog = catalogGrowthQuery.data;

  const [selectedSlot, setSelectedSlot] = useState<number | null>(0);
  const [scrollNonce, setScrollNonce] = useState(0);
  const [calcError, setCalcError] = useState<string | null>(null);
  const [isCalculating, setIsCalculating] = useState(false);
  const [retryNonce, setRetryNonce] = useState(0);
  const editorPanelRef = useRef<HTMLDivElement | null>(null);

  const configuredMembers = useMemo(
    () =>
      party.flatMap((member, index) =>
        (member.styleId ?? 0) > 0
          ? [{ ...member, index }]
          : [],
      ),
    [party],
  );
  const requestKey = useMemo(
    () => JSON.stringify(configuredMembers),
    [configuredMembers],
  );
  const stableConfiguredMembers = useMemo(
    () => JSON.parse(requestKey) as PartyMemberRequest[],
    [requestKey],
  );
  const configuredCount = configuredMembers.length;
  const requestSequenceRef = useRef(0);

  useEffect(() => {
    if (configuredCount === 0) {
      requestSequenceRef.current += 1;
      setIsCalculating(false);
      setCalcError(null);
      setCalcStats(null);
      return;
    }

    const controller = new AbortController();
    const requestSequence = requestSequenceRef.current + 1;
    requestSequenceRef.current = requestSequence;
    const requestBody: CalcStatsRequest = {
      party: stableConfiguredMembers,
    };
    let active = true;

    setIsCalculating(true);
    setCalcError(null);

    const timer = window.setTimeout(() => {
      void calcStats(requestBody, controller.signal)
        .then((data) => {
          if (
            !active ||
            controller.signal.aborted ||
            requestSequenceRef.current !== requestSequence
          ) {
            return;
          }
          setCalcStats(data);
          setIsCalculating(false);
          setCalcError(null);
        })
        .catch((error: unknown) => {
          if (
            !active ||
            controller.signal.aborted ||
            requestSequenceRef.current !== requestSequence ||
            isAbortError(error)
          ) {
            return;
          }
          setIsCalculating(false);
          setCalcError(getErrorMessage(error));
        });
    }, CALC_DEBOUNCE_MS);

    return () => {
      active = false;
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [
    configuredCount,
    requestKey,
    retryNonce,
    setCalcStats,
    stableConfiguredMembers,
  ]);

  const memberStatsByIndex = useMemo(() => {
    const map = new Map<number, MemberStatResponse>();
    for (const memberStat of calcStatsResult?.members ?? []) {
      if (memberStat.index !== undefined) {
        map.set(memberStat.index, memberStat);
      }
    }
    return map;
  }, [calcStatsResult]);

  const handleStyleChange = useCallback(
    (slotIndex: number, styleId: number | undefined) => {
      // 切换风格时重置角色标识、已选技能、共鸣/潜能/精通与手动填写的 8 项最终面板
      updatePartyMember(slotIndex, {
        styleId: styleId ?? 0,
        characterLabel: "",
        skillIds: [],
        supportSkillId: undefined,
        latentAbilityIds: [],
        masterPassiveIds: [],
        str: undefined,
        dex: undefined,
        vit: undefined,
        spr: undefined,
        intel: undefined,
        luck: undefined,
        dp: undefined,
        hp: undefined,
      });
    },
    [updatePartyMember],
  );

  const handleClearSlot = useCallback(
    (slotIndex: number) => {
      resetPartyMember(slotIndex);
    },
    [resetPartyMember],
  );

  const handleSelectSlot = useCallback((slotIndex: number) => {
    setSelectedSlot(slotIndex);
    setScrollNonce((value) => value + 1);
  }, []);

  // 点击任意槽位（含已选中的默认槽位 1）时，平滑滚动到下方编辑面板
  useEffect(() => {
    if (scrollNonce === 0 || selectedSlot === null) {
      return;
    }
    editorPanelRef.current?.scrollIntoView({
      behavior: "smooth",
      block: "start",
    });
  }, [scrollNonce, selectedSlot]);

  const selectedMember =
    selectedSlot === null ? undefined : party[selectedSlot];
  const getMemberStatForSlot = useCallback(
    (slotIndex: number): MemberStatResponse | undefined => {
      const member = party[slotIndex];
      const memberStat = memberStatsByIndex.get(slotIndex);
      if (
        memberStat?.styleId !== undefined &&
        memberStat.styleId !== member?.styleId
      ) {
        return undefined;
      }
      return memberStat;
    },
    [memberStatsByIndex, party],
  );
  const selectedMemberStat =
    selectedSlot === null
      ? undefined
      : getMemberStatForSlot(selectedSlot);

  const renderCalcStatus = () => {
    if (configuredCount === 0) {
      return (
        <Badge variant="secondary">
          <Users className="h-3.5 w-3.5" aria-hidden="true" />
          待配置
        </Badge>
      );
    }
    if (isCalculating) {
      return (
        <Badge variant="secondary">
          <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
          计算中
        </Badge>
      );
    }
    if (calcError) {
      return (
        <Badge variant="destructive">
          <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
          计算失败
        </Badge>
      );
    }
    return (
      <Badge variant="success">
        <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
        已同步
      </Badge>
    );
  };

  const isRefreshing =
    catalogQuery.isFetching ||
    catalogTeamsQuery.isFetching ||
    catalogGrowthQuery.isFetching ||
    isCalculating;

  const handleRefresh = () => {
    void catalogQuery.refetch();
    void catalogTeamsQuery.refetch();
    void catalogGrowthQuery.refetch();
    if (configuredCount > 0) {
      setRetryNonce((value) => value + 1);
    }
  };

  return (
    <div className="space-y-5">
      <Card>
        <CardHeader className="gap-4 lg:flex-row lg:items-center lg:justify-between">
          <div className="space-y-1.5">
            <CardTitle className="flex items-center gap-2 text-lg">
              <Users className="h-5 w-5 text-primary" aria-hidden="true" />
              队伍配装工作台
            </CardTitle>
            <CardDescription>
              选择最多 6 名角色的风格并手动填写不含局内 BUFF（如士气等）的最终六维与 DP/HP，技能与偏向由后端同步返回。
            </CardDescription>
          </div>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={handleRefresh}
            disabled={isRefreshing}
          >
            <RefreshCw
              className={isRefreshing ? "animate-spin" : undefined}
              aria-hidden="true"
            />
            刷新目录与技能
          </Button>
        </CardHeader>
        <CardContent className="space-y-4">
          <div className="flex flex-wrap items-center gap-2">
            <Badge variant="outline">已配置 {configuredCount} / 6</Badge>
            <Badge variant="outline">
              风格索引 {catalog?.styles?.length ?? "—"}
            </Badge>
            <Badge variant="outline">
              技能索引 {catalog?.skills?.length ?? "—"}
            </Badge>
            <Badge variant="outline">
              养成饰品 {growthCatalog?.accessories?.length ?? "—"}
            </Badge>
            {renderCalcStatus()}
          </div>

          {catalogQuery.isLoading && (
            <div className="flex items-center gap-2 rounded-lg border border-border bg-muted/35 px-4 py-3 text-sm text-muted-foreground">
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
              正在加载风格与技能目录…
            </div>
          )}

          {catalogQuery.isError && (
            <div className="flex flex-col gap-3 rounded-lg border border-destructive/40 bg-destructive/5 px-4 py-3 text-sm sm:flex-row sm:items-center sm:justify-between">
              <div className="flex items-start gap-2">
                <AlertTriangle
                  className="mt-0.5 h-4 w-4 shrink-0 text-destructive"
                  aria-hidden="true"
                />
                <div>
                  <p className="font-medium">目录索引加载失败</p>
                  <p className="text-xs text-muted-foreground">
                    {getErrorMessage(catalogQuery.error)}
                  </p>
                </div>
              </div>
              <Button
                type="button"
                variant="outline"
                size="sm"
                disabled={catalogQuery.isFetching}
                onClick={() => void catalogQuery.refetch()}
              >
                重试目录
              </Button>
            </div>
          )}

          {calcError && (
            <div className="flex flex-col gap-3 rounded-lg border border-destructive/40 bg-destructive/5 px-4 py-3 text-sm sm:flex-row sm:items-center sm:justify-between">
              <div className="flex items-start gap-2">
                <AlertTriangle
                  className="mt-0.5 h-4 w-4 shrink-0 text-destructive"
                  aria-hidden="true"
                />
                <div>
                  <p className="font-medium">技能与偏向同步失败</p>
                  <p className="text-xs text-muted-foreground">{calcError}</p>
                </div>
              </div>
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => setRetryNonce((value) => value + 1)}
              >
                重试同步
              </Button>
            </div>
          )}

          {configuredCount === 0 && (
            <div className="rounded-lg border border-dashed border-border bg-muted/30 px-4 py-5 text-center">
              <p className="font-medium">尚未配置任何队员</p>
              <p className="mt-1 text-sm text-muted-foreground">
                点击下方任意槽位，从风格目录中选择一名角色开始配装。
              </p>
            </div>
          )}
        </CardContent>
      </Card>

      <SynchroConfigCard
        teams={catalogTeamsQuery.data?.teams}
        synchro={synchro}
        onChange={setSynchro}
      />

      {SLOT_GROUPS.map((group) => (
        <section key={group.title} className="space-y-3">
          <div className="flex items-center gap-2">
            <h3 className="text-sm font-semibold">{group.title}</h3>
            <span className="text-xs text-muted-foreground">
              槽位 {group.indices[0] + 1}–{group.indices[2] + 1}
            </span>
          </div>
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            {group.indices.map((slotIndex) => {
              const member = party[slotIndex];
              if (!member) {
                return null;
              }
              return (
                <MemberSlotCard
                  key={slotIndex}
                  slotIndex={slotIndex}
                  member={member}
                  memberStat={getMemberStatForSlot(slotIndex)}
                  catalog={catalog}
                  selected={selectedSlot === slotIndex}
                  onSelect={handleSelectSlot}
                  onClear={handleClearSlot}
                />
              );
            })}
          </div>
        </section>
      ))}

      {selectedSlot !== null && selectedMember && (
        <div ref={editorPanelRef} className="scroll-mt-4">
          <EquipAndStatsPanel
            key={selectedSlot}
            slotIndex={selectedSlot}
            member={selectedMember}
            memberStat={selectedMemberStat}
            catalog={catalog}
            growthCatalog={growthCatalog}
            growthLoading={catalogGrowthQuery.isLoading}
            growthError={
              catalogGrowthQuery.isError
                ? getErrorMessage(catalogGrowthQuery.error)
                : null
            }
            teams={catalogTeamsQuery.data?.teams}
            isCalculating={isCalculating}
            onStyleChange={(styleId) =>
              handleStyleChange(selectedSlot, styleId)
            }
            onUpdate={(patch) => updatePartyMember(selectedSlot, patch)}
            onClearSlot={() => handleClearSlot(selectedSlot)}
            onClose={() => setSelectedSlot(null)}
          />
        </div>
      )}
    </div>
  );
}

export default TeamWorkbench;
