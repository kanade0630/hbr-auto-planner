import {
  AlertTriangle,
  CheckCircle2,
  ImageDown,
  Loader2,
} from "lucide-react";
import { toPng } from "html-to-image";
import { useCallback, useRef, useState } from "react";

import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card";
import { cn } from "@/lib/utils";

type ExportStatus = "idle" | "rendering" | "done" | "error";

const EXPORT_FILE_NAME = "hbr-rotation-phase0-placeholder.png";
const EXPORT_PIXEL_RATIO = 2;

const SLOT_PLACEHOLDERS = [
  { slot: "1", row: "前排" },
  { slot: "2", row: "前排" },
  { slot: "3", row: "前排" },
  { slot: "4", row: "后排" },
  { slot: "5", row: "后排" },
  { slot: "6", row: "后排" },
] as const;

const TURN_COLUMNS = [
  { key: "turn", label: "回合", width: "w-[8%]" },
  { key: "sub", label: "子回合", width: "w-[12%]" },
  { key: "a1", label: "前排 1", width: "w-[13%]" },
  { key: "a2", label: "前排 2", width: "w-[13%]" },
  { key: "a3", label: "前排 3", width: "w-[13%]" },
  { key: "od", label: "OD", width: "w-[8%]" },
  { key: "dp", label: "敌方 DP", width: "w-[11%]" },
  { key: "hp", label: "敌方 HP", width: "w-[11%]" },
  { key: "break", label: "破坏率", width: "w-[11%]" },
] as const;

const TURN_PLACEHOLDER_ROWS = ["1", "2", "3", "…"] as const;

export function ExportCanvasView() {
  const canvasRef = useRef<HTMLDivElement>(null);
  const [status, setStatus] = useState<ExportStatus>("idle");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const handleExport = useCallback(async () => {
    const node = canvasRef.current;
    if (!node) {
      setStatus("error");
      setErrorMessage("未找到导出画布节点");
      return;
    }

    setStatus("rendering");
    setErrorMessage(null);

    try {
      await document.fonts.ready;
      const dataUrl = await toPng(node, {
        pixelRatio: EXPORT_PIXEL_RATIO,
        cacheBust: true,
        backgroundColor: "#ffffff",
      });

      const link = document.createElement("a");
      link.download = EXPORT_FILE_NAME;
      link.href = dataUrl;
      document.body.appendChild(link);
      link.click();
      link.remove();

      setStatus("done");
    } catch (error) {
      setStatus("error");
      setErrorMessage(
        error instanceof Error ? error.message : "导出失败，请稍后重试",
      );
    }
  }, []);

  return (
    <Card>
      <CardHeader>
        <CardTitle>高清长图导出（Phase 0 占位）</CardTitle>
        <CardDescription>
          导出专用静态视图：固定宽度 1200px、无滚动条、无 sticky 表头；导出前等待字体加载完成，再以
          pixelRatio 2 生成 PNG。
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <div className="flex flex-wrap items-center gap-3">
          <Button
            type="button"
            onClick={() => void handleExport()}
            disabled={status === "rendering"}
          >
            {status === "rendering" ? (
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
            ) : (
              <ImageDown className="h-4 w-4" aria-hidden="true" />
            )}
            导出高清 PNG 占位预览
          </Button>

          <div className="flex items-center gap-2" aria-live="polite">
            {status === "idle" && (
              <Badge variant="outline">待导出 · 1200px × pixelRatio 2</Badge>
            )}
            {status === "rendering" && (
              <Badge variant="secondary">
                <Loader2 className="h-3 w-3 animate-spin" aria-hidden="true" />
                正在渲染 PNG…
              </Badge>
            )}
            {status === "done" && (
              <Badge variant="success">
                <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
                已导出 {EXPORT_FILE_NAME}
              </Badge>
            )}
            {status === "error" && (
              <Badge variant="destructive">
                <AlertTriangle className="h-3 w-3" aria-hidden="true" />
                {errorMessage ?? "导出失败"}
              </Badge>
            )}
          </div>
        </div>

        <div className="overflow-x-auto rounded-lg border border-dashed border-border bg-muted/30 p-4">
          <div
            ref={canvasRef}
            className={cn(
              "w-[1200px] min-w-[1200px] overflow-hidden bg-white text-slate-900",
              "space-y-6 p-8",
            )}
          >
            <div className="flex items-end justify-between border-b border-slate-200 pb-4">
              <div className="space-y-1">
                <p className="text-xs uppercase tracking-[0.24em] text-slate-500">
                  HBR AUTO ROTATION PLANNER
                </p>
                <h2 className="text-2xl font-semibold text-slate-900">
                  HBR 自动排轴系统 · 排轴详表
                </h2>
              </div>
              <div className="text-right text-xs text-slate-500">
                <p>关卡：—（待后端返回）</p>
                <p>目标回合 T：— · 优化目标：—</p>
              </div>
            </div>

            <section className="space-y-3">
              <h3 className="text-sm font-semibold text-slate-700">
                队伍摘要（6 角色）
              </h3>
              <div className="grid grid-cols-6 gap-3">
                {SLOT_PLACEHOLDERS.map((slot) => (
                  <div
                    key={slot.slot}
                    className="rounded-md border border-dashed border-slate-300 p-3"
                  >
                    <p className="text-xs font-medium text-slate-500">
                      {slot.row} {slot.slot}
                    </p>
                    <p className="mt-2 text-sm font-semibold text-slate-400">
                      待选择
                    </p>
                    <p className="mt-1 text-[11px] text-slate-400">
                      风格 / 突破 / 技能
                    </p>
                    <p className="text-[11px] text-slate-400">
                      白值：后端计算
                    </p>
                  </div>
                ))}
              </div>
            </section>

            <section className="space-y-3">
              <h3 className="text-sm font-semibold text-slate-700">
                逐回合详表
              </h3>
              <table className="w-full table-fixed border-collapse text-xs">
                <thead>
                  <tr className="bg-slate-100 text-slate-600">
                    {TURN_COLUMNS.map((column) => (
                      <th
                        key={column.key}
                        scope="col"
                        className={cn(
                          "border border-slate-200 px-2 py-2 text-left font-medium",
                          column.width,
                        )}
                      >
                        {column.label}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {TURN_PLACEHOLDER_ROWS.map((turn) => (
                    <tr key={turn} className="text-slate-400">
                      <td className="border border-slate-200 px-2 py-2">
                        {turn}
                      </td>
                      {TURN_COLUMNS.slice(1).map((column) => (
                        <td
                          key={column.key}
                          className="border border-slate-200 px-2 py-2"
                        >
                          —
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="text-[11px] text-slate-500">
                表头不使用 sticky 定位，表格不产生内部滚动条；逐回合数据（SP / OD / DP·HP / 破坏率 /
                状态栈 / 乘区拆解）由后端复演结果填充。
              </p>
            </section>

            <section className="relative rounded-md border border-dashed border-slate-300 p-6">
              <h3 className="text-sm font-semibold text-slate-700">
                浮动概率曲线
              </h3>
              <p className="mt-2 text-xs text-slate-500">
                SVG 曲线占位：期望伤 / 90% 保底伤 / 95% 保底伤点位由后端返回，前端只负责绘制。
              </p>
              <div className="mt-4 h-24 rounded border border-dashed border-slate-200 bg-slate-50" />
              <span
                className="pointer-events-none absolute bottom-2 right-3 select-none text-[11px] uppercase tracking-[0.3em] text-slate-300"
                aria-hidden="true"
              >
                FLOAT PROBABILITY · PHASE 0
              </span>
            </section>

            <p className="border-t border-slate-200 pt-3 text-[11px] text-slate-400">
              Phase 0 占位预览 · 纯展示薄前端，不含任何游戏数值公式。
            </p>
          </div>
        </div>
      </CardContent>
    </Card>
  );
}
