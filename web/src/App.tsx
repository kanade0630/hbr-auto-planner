import {
  AlertTriangle,
  CheckCircle2,
  Loader2,
  Moon,
  RefreshCw,
  Sun,
  Swords,
  Table,
  Target,
  Users,
  X,
} from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";

import {
  toCatalogCounts,
  useCatalogIndexQuery,
  useHealthQuery,
} from "@/api/client";
import { ResultsWorkbench } from "@/components/results/ResultsWorkbench";
import { StageAndSolverPanel } from "@/components/solver/StageAndSolverPanel";
import {
  loadShareCode,
  PresetAndShareToolbar,
  type ShareLoadResult,
} from "@/components/storage/PresetAndShareToolbar";
import { TeamWorkbench } from "@/components/team/TeamWorkbench";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { cn } from "@/lib/utils";
import { useUiStore, type WorkspaceTab } from "@/stores/uiStore";

const WORKSPACE_TABS: readonly WorkspaceTab[] = ["team", "solver", "results"];

type ShareBannerState = {
  tone: "loading" | "success" | "error";
  message: string;
};

function isWorkspaceTab(value: string): value is WorkspaceTab {
  return (WORKSPACE_TABS as readonly string[]).includes(value);
}

export function App() {
  const activeTab = useUiStore((state) => state.activeTab);
  const setActiveTab = useUiStore((state) => state.setActiveTab);
  const theme = useUiStore((state) => state.theme);
  const toggleTheme = useUiStore((state) => state.toggleTheme);
  const [shareBanner, setShareBanner] = useState<ShareBannerState | null>(null);

  const loadedShareCodeRef = useRef<string | null>(null);
  const isMountedRef = useRef(true);

  const health = useHealthQuery();
  const catalog = useCatalogIndexQuery();

  const catalogCounts = toCatalogCounts(catalog.data);
  const isRefreshing = health.isFetching || catalog.isFetching;

  const handleRefresh = () => {
    void health.refetch();
    void catalog.refetch();
  };

  const handleShareLoaded = useCallback((result: ShareLoadResult) => {
    setShareBanner(
      result.ok
        ? {
            tone: "success",
            message: `已加载分享短码：${result.code}`,
          }
        : {
            tone: "error",
            message: result.error,
          },
    );
  }, []);

  useEffect(() => {
    isMountedRef.current = true;
    const shareCode = new URLSearchParams(window.location.search)
      .get("share")
      ?.trim();

    if (!shareCode || loadedShareCodeRef.current === shareCode) {
      return () => {
        isMountedRef.current = false;
      };
    }

    loadedShareCodeRef.current = shareCode;
    setShareBanner({
      tone: "loading",
      message: `正在加载分享短码：${shareCode}`,
    });

    const loadSharedState = async () => {
      try {
        const result = await loadShareCode(shareCode);
        if (!isMountedRef.current) {
          return;
        }
        handleShareLoaded(result);
      } catch (error) {
        if (!isMountedRef.current) {
          return;
        }
        setShareBanner({
          tone: "error",
          message: `加载分享失败：${
            error instanceof Error && error.message
              ? error.message
              : "请检查短码或网络"
          }`,
        });
      }
    };

    void loadSharedState();

    return () => {
      isMountedRef.current = false;
    };
  }, [handleShareLoaded]);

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
          <span>后端离线 · 请启动服务</span>
        </Badge>
      );
    }

    if (health.isSuccess) {
      return (
        <Badge variant="success" className="max-w-full tabular-nums">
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

  const renderCatalogBadge = () => {
    if (catalog.isLoading) {
      return (
        <Badge variant="secondary">
          <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
          <span>正在检测目录索引…</span>
        </Badge>
      );
    }

    if (catalog.isError) {
      return (
        <Badge variant="warning">
          <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
          <span>目录索引离线</span>
        </Badge>
      );
    }

    if (catalog.isSuccess) {
      return (
        <Badge
          variant="outline"
          className="max-w-full whitespace-normal tabular-nums"
        >
          <span>
            目录索引 · 风格 {renderCount(catalogCounts?.styles)} · 技能{" "}
            {renderCount(catalogCounts?.skills)} · 敌人{" "}
            {renderCount(catalogCounts?.enemies)}
          </span>
        </Badge>
      );
    }

    return null;
  };

  const renderShareBanner = () => {
    if (!shareBanner) {
      return null;
    }

    return (
      <div
        className={cn(
          "mb-4 flex items-start gap-2.5 rounded-lg border px-4 py-3 text-sm shadow-sm backdrop-blur-sm",
          shareBanner.tone === "loading" &&
            "border-sky-200 bg-sky-50 text-sky-900 dark:border-sky-400/30 dark:bg-sky-400/10 dark:text-sky-200",
          shareBanner.tone === "success" &&
            "border-emerald-200 bg-emerald-50 text-emerald-900 dark:border-emerald-400/30 dark:bg-emerald-400/10 dark:text-emerald-200",
          shareBanner.tone === "error" &&
            "border-rose-200 bg-rose-50 text-rose-900 dark:border-rose-400/30 dark:bg-rose-400/10 dark:text-rose-200",
        )}
        role={shareBanner.tone === "error" ? "alert" : "status"}
        aria-live="polite"
      >
        {shareBanner.tone === "loading" && (
          <Loader2
            className="mt-0.5 h-4 w-4 shrink-0 animate-spin"
            aria-hidden="true"
          />
        )}
        {shareBanner.tone === "success" && (
          <CheckCircle2
            className="mt-0.5 h-4 w-4 shrink-0"
            aria-hidden="true"
          />
        )}
        {shareBanner.tone === "error" && (
          <AlertTriangle
            className="mt-0.5 h-4 w-4 shrink-0"
            aria-hidden="true"
          />
        )}
        <p className="min-w-0 flex-1 break-words">{shareBanner.message}</p>
        <Button
          type="button"
          variant="ghost"
          size="icon"
          className="h-7 w-7 shrink-0"
          aria-label="关闭分享加载提示"
          onClick={() => setShareBanner(null)}
        >
          <X className="h-4 w-4" aria-hidden="true" />
        </Button>
      </div>
    );
  };

  return (
    <div className="min-h-screen overflow-x-hidden bg-background text-foreground">
      <header className="sticky top-0 z-40 border-b border-border/80 bg-card/85 backdrop-blur-md dark:border-[var(--border-glass)] dark:bg-card/80">
        <div className="mx-auto flex w-full max-w-7xl flex-col gap-2.5 px-4 py-3 sm:px-6">
          <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
            <div className="flex min-w-0 items-start gap-3">
              <div className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-primary/20 bg-primary/10 text-primary shadow-glass dark:border-primary/25 dark:bg-primary/10">
                <Swords className="h-[18px] w-[18px]" aria-hidden="true" />
              </div>
              <div className="min-w-0 space-y-0.5">
                <h1 className="text-lg font-semibold leading-tight sm:text-xl">
                  HBR 自动排轴系统
                </h1>
                <p className="text-xs text-muted-foreground sm:text-sm">
                  战术规划工作台 · 所有数值与求解均由后端 API 计算
                </p>
              </div>
            </div>

            <div className="flex min-w-0 flex-wrap items-center gap-1.5 xl:justify-end">
              {renderHealthBadge()}
              {renderCatalogBadge()}
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="shrink-0"
                onClick={handleRefresh}
                disabled={isRefreshing}
              >
                <RefreshCw
                  className={cn("h-4 w-4", isRefreshing && "animate-spin")}
                  aria-hidden="true"
                />
                重新检测
              </Button>
              <Button
                type="button"
                variant="outline"
                size="icon"
                className="h-8 w-8 shrink-0"
                aria-label={
                  theme === "dark" ? "切换到亮色主题" : "切换到暗色主题"
                }
                title={
                  theme === "dark" ? "切换到亮色主题" : "切换到暗色主题"
                }
                onClick={toggleTheme}
              >
                {theme === "dark" ? (
                  <Sun aria-hidden="true" />
                ) : (
                  <Moon aria-hidden="true" />
                )}
              </Button>
            </div>
          </div>

          <div className="border-t border-border/70 pt-2.5 dark:border-[var(--border-glass)]">
            <PresetAndShareToolbar onShareLoaded={handleShareLoaded} />
          </div>
        </div>
      </header>

      <main className="mx-auto w-full max-w-7xl px-4 py-5 sm:px-6 sm:py-6">
        {renderShareBanner()}

        {health.isError && (
          <div
            className="mb-4 flex items-start gap-2.5 rounded-lg border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950 shadow-sm dark:border-amber-400/30 dark:bg-amber-400/10 dark:text-amber-100"
            role="status"
          >
            <AlertTriangle
              className="mt-0.5 h-4 w-4 shrink-0 text-amber-600 dark:text-amber-300"
              aria-hidden="true"
            />
            <p className="min-w-0 flex-1">
              后端离线 · 请启动{" "}
              <code className="rounded bg-background/70 px-1.5 py-0.5 font-mono text-foreground">
                hbr-server
              </code>
              （默认 8080 端口）后点击「重新检测」恢复实时数据。本地界面仍可查看，实时计算与保存功能将在后端恢复后可用。
            </p>
          </div>
        )}

        <Tabs
          value={activeTab}
          onValueChange={(value) => {
            if (isWorkspaceTab(value)) {
              setActiveTab(value);
            }
          }}
          className="min-w-0"
        >
          <TabsList className="grid h-auto w-full grid-cols-1 gap-1 p-1 sm:inline-flex sm:h-auto sm:w-auto sm:gap-1">
            <TabsTrigger
              value="team"
              className="group min-h-10 w-full justify-start gap-2 px-3 sm:w-auto sm:justify-center"
            >
              <span className="font-mono text-[10px] font-semibold tracking-[0.12em] tabular-nums text-muted-foreground transition-colors duration-150 group-data-[state=active]:text-primary">
                01
              </span>
              <Users className="h-4 w-4" aria-hidden="true" />
              队伍配装
            </TabsTrigger>
            <TabsTrigger
              value="solver"
              className="group min-h-10 w-full justify-start gap-2 px-3 sm:w-auto sm:justify-center"
            >
              <span className="font-mono text-[10px] font-semibold tracking-[0.12em] tabular-nums text-muted-foreground transition-colors duration-150 group-data-[state=active]:text-primary">
                02
              </span>
              <Target className="h-4 w-4" aria-hidden="true" />
              关卡与求解
            </TabsTrigger>
            <TabsTrigger
              value="results"
              className="group min-h-10 w-full justify-start gap-2 px-3 sm:w-auto sm:justify-center"
            >
              <span className="font-mono text-[10px] font-semibold tracking-[0.12em] tabular-nums text-muted-foreground transition-colors duration-150 group-data-[state=active]:text-primary">
                03
              </span>
              <Table className="h-4 w-4" aria-hidden="true" />
              详表与导出
            </TabsTrigger>
          </TabsList>

          <TabsContent value="team" className="min-w-0">
            <TeamWorkbench />
          </TabsContent>

          <TabsContent value="solver" className="min-w-0">
            <StageAndSolverPanel />
          </TabsContent>

          <TabsContent value="results" className="min-w-0">
            <ResultsWorkbench />
          </TabsContent>
        </Tabs>
      </main>

      <footer className="mx-auto w-full max-w-7xl px-4 pb-8 text-xs text-muted-foreground sm:px-6">
        HBR 自动排轴系统 · 所有游戏数据检索、数值计算与求解均由后端 API 提供，前端不复写任何战斗公式。
      </footer>
    </div>
  );
}

export default App;
