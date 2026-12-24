import {
  AlertTriangle,
  CheckCircle2,
  LineChart,
  ListChecks,
  Loader2,
  Pin,
  RefreshCw,
  Sliders,
  Swords,
  Table,
  Target,
  Users,
} from "lucide-react";

import {
  toCatalogCounts,
  useCatalogIndexQuery,
  useHealthQuery,
} from "@/api/client";
import { ExportCanvasView } from "@/components/ExportCanvasView";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/utils";
import { useUiStore, type WorkspaceTab } from "@/stores/uiStore";

const WORKSPACE_TABS: readonly WorkspaceTab[] = ["team", "solver", "results"];

const TEAM_SLOTS = [
  { slot: 1, row: "前排" },
  { slot: 2, row: "前排" },
  { slot: 3, row: "前排" },
  { slot: 4, row: "后排" },
  { slot: 5, row: "后排" },
  { slot: 6, row: "后排" },
] as const;

const STAGE_OPTIONS = [
  {
    key: "score-attack",
    title: "高分挑战",
    description: "载入普通 / EX Boss、多管血、耐性与可选词条（Phase 0 占位）",
  },
  {
    key: "custom-dummy",
    title: "自定义木桩",
    description: "手动指定敌方 DP / HP / 耐性，用于纯输出轴验证（Phase 0 占位）",
  },
] as const;

const OBJECTIVES = [
  {
    key: "MAX_SINGLE_BURST",
    title: "单次核爆",
    description: "MAX_SINGLE_BURST · 最大化整场单次最高伤害",
  },
  {
    key: "MAX_TOTAL_DAMAGE",
    title: "T 回合总伤",
    description: "MAX_TOTAL_DAMAGE · 最大化目标回合内总输出",
  },
  {
    key: "MAX_SCORE",
    title: "最高总分",
    description: "MAX_SCORE · 按高分挑战打分规则最大化预估总分",
  },
] as const;

function isWorkspaceTab(value: string): value is WorkspaceTab {
  return (WORKSPACE_TABS as readonly string[]).includes(value);
}

export function App() {
  const activeTab = useUiStore((state) => state.activeTab);
  const setActiveTab = useUiStore((state) => state.setActiveTab);

  const health = useHealthQuery();
  const catalog = useCatalogIndexQuery();

  const catalogCounts = toCatalogCounts(catalog.data);
  const isRefreshing = health.isFetching || catalog.isFetching;

  const handleRefresh = () => {
    void health.refetch();
    void catalog.refetch();
  };

  const renderHealthBadge = () => {
    if (health.isLoading || (health.isFetching && !health.data)) {
      return (
        <Badge variant="secondary">
          <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
          <span>正在检测后端连接…</span>
        </Badge>
      );
    }

    if (health.isError) {
      return (
        <Badge variant="warning">
          <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
          <span>后端离线 · 占位预览模式</span>
        </Badge>
      );
    }

    if (health.isSuccess) {
      return (
        <Badge variant="success">
          <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
          <span>
            {health.data.status} · {health.data.service} · Java{" "}
            {health.data.javaVersion}
          </span>
        </Badge>
      );
    }

    return (
      <Badge variant="secondary">
        <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
        <span>正在检测后端连接…</span>
      </Badge>
    );
  };

  const renderCount = (value: number | undefined) =>
    value === undefined ? "—" : String(value);

  return (
    <div className="min-h-screen bg-background text-foreground">
      <header className="border-b border-border bg-card">
        <div className="mx-auto flex w-full max-w-7xl flex-col gap-3 px-4 py-5 sm:px-6 lg:flex-row lg:items-center lg:justify-between">
          <div className="space-y-1">
            <div className="flex items-center gap-2">
              <Swords className="h-5 w-5 text-primary" aria-hidden="true" />
              <h1 className="text-xl font-semibold sm:text-2xl">
                HBR 自动排轴系统
              </h1>
            </div>
            <p className="text-sm text-muted-foreground">
              纯展示薄前端 · 单仓 Phase 0 骨架
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {renderHealthBadge()}
            <Button
              type="button"
              variant="outline"
              size="sm"
              onClick={handleRefresh}
              disabled={isRefreshing}
            >
              <RefreshCw
                className={cn("h-4 w-4", isRefreshing && "animate-spin")}
                aria-hidden="true"
              />
              重新检测
            </Button>
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-7xl px-4 py-6 sm:px-6">
        {health.isError && (
          <p className="mb-4 rounded-md border border-dashed border-border bg-muted/40 px-4 py-3 text-sm text-muted-foreground">
            未检测到后端服务：当前为占位预览模式，页面各页签仍可正常浏览。启动{" "}
            <code className="font-mono text-foreground">hbr-server</code>（默认
            8080 端口）后点击「重新检测」即可恢复实时数据。
          </p>
        )}

        <Tabs
          value={activeTab}
          onValueChange={(value) => {
            if (isWorkspaceTab(value)) {
              setActiveTab(value);
            }
          }}
        >
          <TabsList className="w-full sm:w-auto">
            <TabsTrigger value="team" className="flex-1 sm:flex-none">
              <Users className="h-4 w-4" aria-hidden="true" />
              队伍配装
            </TabsTrigger>
            <TabsTrigger value="solver" className="flex-1 sm:flex-none">
              <Target className="h-4 w-4" aria-hidden="true" />
              关卡与求解
            </TabsTrigger>
            <TabsTrigger value="results" className="flex-1 sm:flex-none">
              <Table className="h-4 w-4" aria-hidden="true" />
              详表与导出
            </TabsTrigger>
          </TabsList>

          <TabsContent value="team" className="space-y-4">
            <Card>
              <CardHeader>
                <CardTitle>队伍配装（6 角色槽位）</CardTitle>
                <CardDescription>
                  选风格与突破后由后端{" "}
                  <code className="font-mono">/api/v1/calc/stats</code>{" "}
                  计算六维白值；前端只做展示与交互，不实现任何数值公式。
                </CardDescription>
              </CardHeader>
              <CardContent className="space-y-4">
                <div className="flex flex-wrap items-center gap-2">
                  <Badge variant="outline">
                    风格索引 {renderCount(catalogCounts?.styles)} 条
                  </Badge>
                  <Badge variant="outline">
                    技能索引 {renderCount(catalogCounts?.skills)} 条
                  </Badge>
                  <Badge variant="outline">
                    敌人索引 {renderCount(catalogCounts?.enemies)} 条
                  </Badge>
                  {catalog.isError && (
                    <span className="text-xs text-muted-foreground">
                      目录索引不可用（后端离线），数量显示为 —
                    </span>
                  )}
                </div>

                <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                  {TEAM_SLOTS.map((slot) => (
                    <div
                      key={slot.slot}
                      className="rounded-lg border border-dashed border-border p-4"
                    >
                      <div className="flex items-center justify-between">
                        <span className="text-sm font-medium">
                          {slot.row} {slot.slot}
                        </span>
                        <Badge variant="secondary">待选择</Badge>
                      </div>
                      <dl className="mt-3 space-y-1 text-xs text-muted-foreground">
                        <div className="flex justify-between gap-2">
                          <dt>风格 / 突破</dt>
                          <dd className="font-mono">—</dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt>携带技能</dt>
                          <dd className="font-mono">—</dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt>耳环 / 共鸣 / 潜能</dt>
                          <dd className="font-mono">—</dd>
                        </div>
                        <div className="flex justify-between gap-2">
                          <dt>六维白值</dt>
                          <dd className="font-mono">后端计算</dd>
                        </div>
                      </dl>
                    </div>
                  ))}
                </div>
              </CardContent>
            </Card>
          </TabsContent>

          <TabsContent value="solver" className="space-y-4">
            <div className="grid gap-4 lg:grid-cols-2">
              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <Swords className="h-4 w-4" aria-hidden="true" />
                    关卡选择
                  </CardTitle>
                  <CardDescription>
                    高分挑战与自定义木桩二选一（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent className="space-y-3">
                  {STAGE_OPTIONS.map((option) => (
                    <div
                      key={option.key}
                      className="rounded-lg border border-dashed border-border p-4"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-sm font-medium">
                          {option.title}
                        </span>
                        <Badge variant="outline">占位</Badge>
                      </div>
                      <p className="mt-2 text-xs text-muted-foreground">
                        {option.description}
                      </p>
                    </div>
                  ))}
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <Sliders className="h-4 w-4" aria-hidden="true" />
                    优化目标
                  </CardTitle>
                  <CardDescription>
                    三种可切换目标函数，由后端求解器执行（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent className="space-y-3">
                  {OBJECTIVES.map((objective) => (
                    <div
                      key={objective.key}
                      className="rounded-lg border border-dashed border-border p-4"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-sm font-medium">
                          {objective.title}
                        </span>
                        <Badge variant="secondary" className="font-mono">
                          {objective.key}
                        </Badge>
                      </div>
                      <p className="mt-2 text-xs text-muted-foreground">
                        {objective.description}
                      </p>
                    </div>
                  ))}
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <ListChecks className="h-4 w-4" aria-hidden="true" />
                    目标回合 T
                  </CardTitle>
                  <CardDescription>
                    目标回合数与求解预算（Phase 0 占位，提交后由后端求解）。
                  </CardDescription>
                </CardHeader>
                <CardContent className="space-y-3">
                  <div className="flex items-center justify-between rounded-lg border border-dashed border-border px-4 py-3">
                    <span className="text-sm text-muted-foreground">
                      目标回合数 T
                    </span>
                    <span className="font-mono text-sm">—</span>
                  </div>
                  <div className="flex items-center justify-between rounded-lg border border-dashed border-border px-4 py-3">
                    <span className="text-sm text-muted-foreground">
                      指定主 C
                    </span>
                    <span className="font-mono text-sm">—</span>
                  </div>
                  <div className="flex items-center justify-between rounded-lg border border-dashed border-border px-4 py-3">
                    <span className="text-sm text-muted-foreground">
                      Beam 宽度 / 时间预算
                    </span>
                    <span className="font-mono text-sm">—</span>
                  </div>
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <Pin className="h-4 w-4" aria-hidden="true" />
                    钉子约束（pinnedActions）
                  </CardTitle>
                  <CardDescription>
                    时间轴上锁定任意回合的槽位行动或 OD 开关（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent>
                  <div className="grid grid-cols-4 gap-2 sm:grid-cols-6">
                    {Array.from({ length: 12 }, (_, index) => (
                      <div
                        key={index}
                        className="rounded-md border border-dashed border-border px-2 py-4 text-center text-xs text-muted-foreground"
                      >
                        T{index + 1}
                      </div>
                    ))}
                  </div>
                  <p className="mt-3 text-xs text-muted-foreground">
                    钉子锁定后由后端严格复演校验；前端不参与任何结算逻辑。
                  </p>
                </CardContent>
              </Card>
            </div>
          </TabsContent>

          <TabsContent value="results" className="space-y-4">
            <div className="grid gap-4 lg:grid-cols-3">
              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <ListChecks className="h-4 w-4" aria-hidden="true" />
                    Top-K 方案对比
                  </CardTitle>
                  <CardDescription>
                    求解进度与候选轴对比条（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent>
                  <div className="space-y-2">
                    {["K1", "K2", "K3"].map((rank) => (
                      <div
                        key={rank}
                        className="flex items-center justify-between rounded-md border border-dashed border-border px-3 py-2 text-xs"
                      >
                        <span className="font-mono">{rank}</span>
                        <span className="text-muted-foreground">
                          最终伤害 / 总分 / 回合数 / 90% 保底伤：—
                        </span>
                      </div>
                    ))}
                  </div>
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <Table className="h-4 w-4" aria-hidden="true" />
                    逐回合详表
                  </CardTitle>
                  <CardDescription>
                    SP / OD / DP·HP / 破坏率 / 状态栈 / 乘区拆解（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent>
                  <div className="rounded-md border border-dashed border-border px-3 py-8 text-center text-xs text-muted-foreground">
                    待后端复演结果返回后渲染
                  </div>
                </CardContent>
              </Card>

              <Card>
                <CardHeader>
                  <CardTitle className="flex items-center gap-2">
                    <LineChart className="h-4 w-4" aria-hidden="true" />
                    浮动概率曲线
                  </CardTitle>
                  <CardDescription>
                    轻量手写 SVG 曲线，点位由后端直接返回（Phase 0 占位）。
                  </CardDescription>
                </CardHeader>
                <CardContent>
                  <div className="h-32 rounded-md border border-dashed border-border" />
                </CardContent>
              </Card>
            </div>

            <ExportCanvasView />
          </TabsContent>
        </Tabs>
      </main>

      <footer className="mx-auto w-full max-w-7xl px-4 pb-8 text-xs text-muted-foreground sm:px-6">
        Phase 0 骨架 · 所有游戏数据检索与计算均由后端 API 提供，前端不复写任何战斗公式。
      </footer>
    </div>
  );
}

export default App;
