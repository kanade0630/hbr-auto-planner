import { useMemo, useState } from "react";

import type {
  DamageRiskSummary,
  FloatDistribution,
  FloatPoint,
  FloatRiskReport,
} from "@/api/client";
import { cn } from "@/lib/utils";
import { useUiStore } from "@/stores/uiStore";

import {
  formatDamage,
  formatDecimal,
  formatProbabilityPercent,
  formatSignedPercentRatio,
  toFiniteNumber,
} from "./resultFormatters";

export type FloatProbChartProps = {
  risk?: DamageRiskSummary;
  distribution?: FloatDistribution;
  report?: FloatRiskReport;
  interactive?: boolean;
  themeMode?: "auto" | "light";
  title?: string;
  className?: string;
};

const VIEW_WIDTH = 760;
const VIEW_HEIGHT = 280;
const PLOT_LEFT = 56;
const PLOT_RIGHT = 704;
const PLOT_TOP = 62;
const PLOT_BOTTOM = 232;
const PLOT_WIDTH = PLOT_RIGHT - PLOT_LEFT;
const PLOT_HEIGHT = PLOT_BOTTOM - PLOT_TOP;

type ChartPalette = {
  plotBg: string;
  plotBorder: string;
  gridLine: string;
  axisTick: string;
  axisText: string;
  captionText: string;
  pdfArea: string;
  pdfAreaOpacity: number;
  pdfStroke: string;
  survivalStroke: string;
  markerColors: {
    floor95: string;
    floor90: string;
    expected: string;
    target: string;
  };
  crosshair: string;
  dotStroke: string;
};

const LIGHT_PALETTE: ChartPalette = {
  plotBg: "#f8fafc",
  plotBorder: "#e2e8f0",
  gridLine: "#e2e8f0",
  axisTick: "#94a3b8",
  axisText: "#64748b",
  captionText: "#334155",
  pdfArea: "#93c5fd",
  pdfAreaOpacity: 0.35,
  pdfStroke: "#2563eb",
  survivalStroke: "#0d9488",
  markerColors: {
    floor95: "#059669",
    floor90: "#0284c7",
    expected: "#7c3aed",
    target: "#dc2626",
  },
  crosshair: "#334155",
  dotStroke: "#ffffff",
};

const DARK_PALETTE: ChartPalette = {
  plotBg: "#0b1220",
  plotBorder: "rgba(148, 163, 184, 0.28)",
  gridLine: "rgba(148, 163, 184, 0.22)",
  axisTick: "#64748b",
  axisText: "#94a3b8",
  captionText: "#cbd5e1",
  pdfArea: "#38bdf8",
  pdfAreaOpacity: 0.22,
  pdfStroke: "#38bdf8",
  survivalStroke: "#34d399",
  markerColors: {
    floor95: "#34d399",
    floor90: "#38bdf8",
    expected: "#c084fc",
    target: "#f87171",
  },
  crosshair: "#cbd5e1",
  dotStroke: "#0f172a",
};

type ValidPoint = FloatPoint & {
  up: number;
  survivalProb: number;
  pdf: number;
};

type ReferenceMarker = {
  key: string;
  label: string;
  subLabel: string;
  x: number;
  color: string;
  dashed?: boolean;
  lane: number;
};

function collectValidPoints(
  distribution: FloatDistribution | undefined,
): ValidPoint[] {
  const points = distribution?.points ?? [];
  const valid: ValidPoint[] = [];
  points.forEach((point) => {
    const up = toFiniteNumber(point.up);
    const survivalProb = toFiniteNumber(point.survivalProb);
    const pdf = toFiniteNumber(point.pdf);
    if (up === undefined || survivalProb === undefined || pdf === undefined) {
      return;
    }
    valid.push({ up, survivalProb, pdf });
  });
  return valid.sort((left, right) => left.up - right.up);
}

/**
 * 仅为 SVG 绘图坐标系线性投影：把后端 up ∈ [-0.1, 0.1] 映射到像素 X。
 */
function projectUpToX(up: number): number {
  const clamped = Math.min(0.1, Math.max(-0.1, up));
  return PLOT_LEFT + ((clamped + 0.1) / 0.2) * PLOT_WIDTH;
}

/**
 * 仅为 SVG 绘图坐标系线性投影：把后端伤害值映射到像素 X，不做任何游戏数值计算。
 */
function projectDamageToX(
  damage: number,
  minDamage: number,
  maxDamage: number,
): { x: number; clamped: boolean } {
  const span = maxDamage - minDamage;
  if (!Number.isFinite(span) || span <= 0) {
    return { x: projectUpToX(0), clamped: false };
  }
  const rawRatio = (damage - minDamage) / span;
  const clampedRatio = Math.min(1, Math.max(0, rawRatio));
  return {
    x: PLOT_LEFT + clampedRatio * PLOT_WIDTH,
    clamped: rawRatio < 0 || rawRatio > 1,
  };
}

function buildSmoothPath(coords: Array<{ x: number; y: number }>): string {
  if (coords.length === 0) {
    return "";
  }
  if (coords.length === 1) {
    return `M ${coords[0]!.x.toFixed(2)} ${coords[0]!.y.toFixed(2)}`;
  }
  let path = `M ${coords[0]!.x.toFixed(2)} ${coords[0]!.y.toFixed(2)}`;
  for (let index = 1; index < coords.length; index += 1) {
    const previous = coords[index - 1]!;
    const current = coords[index]!;
    const midX = (previous.x + current.x) / 2;
    path += ` C ${midX.toFixed(2)} ${previous.y.toFixed(2)}, ${midX.toFixed(
      2,
    )} ${current.y.toFixed(2)}, ${current.x.toFixed(2)} ${current.y.toFixed(
      2,
    )}`;
  }
  return path;
}

export function FloatProbChart(props: FloatProbChartProps) {
  const {
    risk: explicitRisk,
    distribution: explicitDistribution,
    report,
    interactive = true,
    themeMode,
    title = "浮动概率曲线",
    className,
  } = props;

  const uiTheme = useUiStore((state) => state.theme);
  // 显式浅色海报模式，或未显式传参的静态导出场景，强制使用浅色高对比配色
  const forceLightPalette =
    themeMode === "light" || (themeMode === undefined && interactive === false);
  const isLightPalette = forceLightPalette || uiTheme === "light";
  const palette = isLightPalette ? LIGHT_PALETTE : DARK_PALETTE;

  const risk = explicitRisk ?? report?.risk;
  const distribution = explicitDistribution ?? report?.distribution;
  const points = useMemo(() => collectValidPoints(distribution), [distribution]);
  const [hoveredIndex, setHoveredIndex] = useState<number | null>(null);

  const titleClass = isLightPalette ? "text-slate-900" : "text-foreground";
  const captionClass = isLightPalette
    ? "text-slate-500"
    : "text-muted-foreground";
  const summaryCardClass = isLightPalette
    ? "border-slate-200 bg-slate-50"
    : "border-border bg-muted/20 dark:border-[var(--border-glass)]";
  const summaryLabelClass = isLightPalette
    ? "text-slate-500"
    : "text-muted-foreground";
  const summaryValueClass = isLightPalette ? "text-slate-900" : "text-foreground";
  const tooltipClass = isLightPalette
    ? "border-slate-300 bg-white/95 text-slate-900 shadow-md"
    : "border-border bg-popover/95 text-popover-foreground shadow-md dark:border-[var(--border-glass)]";
  const tooltipMutedClass = isLightPalette
    ? "text-slate-500"
    : "text-muted-foreground";

  const hasData = Boolean(risk) || points.length > 0;
  if (!hasData) {
    return (
      <section className={cn("space-y-2", className)}>
        <h3 className={cn("text-sm font-semibold", titleClass)}>{title}</h3>
        <div
          className={cn(
            "rounded-md border border-dashed px-4 py-10 text-center text-xs",
            isLightPalette
              ? "border-slate-300 bg-slate-50 text-slate-500"
              : "border-border bg-muted/30 text-muted-foreground",
          )}
        >
          暂无浮动概率数据，请先完成求解或手动复演。
        </div>
      </section>
    );
  }

  const maxPdf = Math.max(
    ...points.map((point) => point.pdf),
    0.0001,
  );
  const pdfPath = buildSmoothPath(
    points.map((point) => ({
      x: projectUpToX(point.up),
      y: PLOT_BOTTOM - (point.pdf / maxPdf) * PLOT_HEIGHT,
    })),
  );
  const survivalPath = buildSmoothPath(
    points.map((point) => ({
      x: projectUpToX(point.up),
      y:
        PLOT_BOTTOM -
        Math.min(1, Math.max(0, point.survivalProb)) * PLOT_HEIGHT,
    })),
  );
  const areaPath =
    points.length > 0
      ? `${pdfPath} L ${projectUpToX(
          points[points.length - 1]!.up,
        ).toFixed(2)} ${PLOT_BOTTOM} L ${projectUpToX(
          points[0]!.up,
        ).toFixed(2)} ${PLOT_BOTTOM} Z`
      : "";

  const markers: ReferenceMarker[] = [];
  const minDamage = toFiniteNumber(risk?.minDamage);
  const maxDamage = toFiniteNumber(risk?.maxDamage);
  const hasDamageRange =
    minDamage !== undefined &&
    maxDamage !== undefined &&
    maxDamage > minDamage;

  const floorUp95 = toFiniteNumber(risk?.floorUp95);
  if (floorUp95 !== undefined) {
    markers.push({
      key: "floor95",
      label: "95% 保底",
      subLabel: formatDamage(risk?.floorDamage95),
      x: projectUpToX(floorUp95),
      color: palette.markerColors.floor95,
      lane: 0,
    });
  }
  const floorUp90 = toFiniteNumber(risk?.floorUp90);
  if (floorUp90 !== undefined) {
    markers.push({
      key: "floor90",
      label: "90% 保底",
      subLabel: formatDamage(risk?.floorDamage90),
      x: projectUpToX(floorUp90),
      color: palette.markerColors.floor90,
      lane: 1,
    });
  }
  const expectedDamage = toFiniteNumber(risk?.expectedDamage);
  if (
    hasDamageRange &&
    expectedDamage !== undefined &&
    minDamage !== undefined &&
    maxDamage !== undefined
  ) {
    const projected = projectDamageToX(expectedDamage, minDamage, maxDamage);
    markers.push({
      key: "expected",
      label: "期望伤",
      subLabel: formatDamage(expectedDamage),
      x: projected.x,
      color: palette.markerColors.expected,
      dashed: true,
      lane: 2,
    });
  }
  const targetDamage = toFiniteNumber(risk?.targetDamage);
  if (targetDamage !== undefined) {
    let x = projectUpToX(0);
    let clamped = false;
    if (minDamage !== undefined && maxDamage !== undefined) {
      const projected = projectDamageToX(targetDamage, minDamage, maxDamage);
      x = projected.x;
      clamped = projected.clamped;
    }
    const reachText =
      risk?.reachTargetProbability !== undefined
        ? ` · 达成 ${formatProbabilityPercent(risk.reachTargetProbability, 1)}`
        : "";
    markers.push({
      key: "target",
      label: "目标伤",
      subLabel: `${formatDamage(targetDamage)}${
        clamped ? "（超出区间）" : ""
      }${reachText}`,
      x,
      color: palette.markerColors.target,
      dashed: true,
      lane: 3,
    });
  }

  const hoveredPoint =
    interactive && hoveredIndex !== null ? points[hoveredIndex] : undefined;
  const hoveredX = hoveredPoint ? projectUpToX(hoveredPoint.up) : 0;
  const hoveredPdfY = hoveredPoint
    ? PLOT_BOTTOM - (hoveredPoint.pdf / maxPdf) * PLOT_HEIGHT
    : 0;
  const hoveredSurvivalY = hoveredPoint
    ? PLOT_BOTTOM -
      Math.min(1, Math.max(0, hoveredPoint.survivalProb)) * PLOT_HEIGHT
    : 0;

  const handlePointerMove = (event: React.PointerEvent<SVGSVGElement>) => {
    if (!interactive || points.length === 0) {
      return;
    }
    const svg = event.currentTarget;
    const rect = svg.getBoundingClientRect();
    if (rect.width <= 0) {
      return;
    }
    const svgX = ((event.clientX - rect.left) / rect.width) * VIEW_WIDTH;
    const ratio = Math.min(
      1,
      Math.max(0, (svgX - PLOT_LEFT) / PLOT_WIDTH),
    );
    const up = -0.1 + ratio * 0.2;
    let nearestIndex = 0;
    let nearestDistance = Number.POSITIVE_INFINITY;
    points.forEach((point, index) => {
      const distance = Math.abs(point.up - up);
      if (distance < nearestDistance) {
        nearestDistance = distance;
        nearestIndex = index;
      }
    });
    setHoveredIndex(nearestIndex);
  };

  const summaryItems = [
    { label: "求解层级", value: risk?.solverTier ?? distribution?.solverTier ?? "—" },
    { label: "期望伤", value: formatDamage(risk?.expectedDamage) },
    { label: "最低伤", value: formatDamage(risk?.minDamage) },
    { label: "最高伤", value: formatDamage(risk?.maxDamage) },
    { label: "90% 保底伤", value: formatDamage(risk?.floorDamage90) },
    { label: "95% 保底伤", value: formatDamage(risk?.floorDamage95) },
    {
      label: "标准差 (up)",
      value: formatDecimal(distribution?.stdDev, 4),
    },
    {
      label: "目标达成率",
      value: formatProbabilityPercent(risk?.reachTargetProbability, 1),
    },
  ];

  return (
    <section className={cn("space-y-3", className)}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className={cn("text-sm font-semibold", titleClass)}>{title}</h3>
        <span className={cn("text-[11px]", captionClass)}>
          实线：PDF 概率密度 · 虚线：存活 / 达标概率（右轴 0%–100%）
        </span>
      </div>

      <div className="grid grid-cols-2 gap-2 sm:grid-cols-4 lg:grid-cols-8">
        {summaryItems.map((item) => (
          <div
            key={item.label}
            className={cn(
              "rounded-md border px-2 py-1.5",
              summaryCardClass,
            )}
          >
            <div className={cn("text-[10px]", summaryLabelClass)}>
              {item.label}
            </div>
            <div
              className={cn(
                "truncate font-mono text-xs font-medium tabular-nums",
                summaryValueClass,
              )}
            >
              {item.value}
            </div>
          </div>
        ))}
      </div>

      <div className="relative">
        <svg
          viewBox={`0 0 ${VIEW_WIDTH} ${VIEW_HEIGHT}`}
          className="h-auto w-full select-none"
          role="img"
          aria-label="浮动概率分布曲线图"
          onPointerMove={interactive ? handlePointerMove : undefined}
          onPointerLeave={
            interactive ? () => setHoveredIndex(null) : undefined
          }
        >
          <rect
            x={PLOT_LEFT}
            y={PLOT_TOP}
            width={PLOT_WIDTH}
            height={PLOT_HEIGHT}
            fill={palette.plotBg}
            stroke={palette.plotBorder}
          />

          {[0, 0.25, 0.5, 0.75, 1].map((ratio) => {
            const y = PLOT_BOTTOM - ratio * PLOT_HEIGHT;
            return (
              <g key={`grid-${ratio}`}>
                <line
                  x1={PLOT_LEFT}
                  x2={PLOT_RIGHT}
                  y1={y}
                  y2={y}
                  stroke={palette.gridLine}
                  strokeDasharray={ratio === 0 ? undefined : "3 3"}
                />
                <text
                  x={PLOT_LEFT - 6}
                  y={y + 3}
                  textAnchor="end"
                  fontSize="9"
                  fill={palette.axisText}
                >
                  {formatDecimal(ratio * maxPdf, 3)}
                </text>
                <text
                  x={PLOT_RIGHT + 6}
                  y={y + 3}
                  textAnchor="start"
                  fontSize="9"
                  fill={palette.axisText}
                >
                  {Math.round(ratio * 100)}%
                </text>
              </g>
            );
          })}

          {[-0.1, -0.05, 0, 0.05, 0.1].map((tick) => {
            const x = projectUpToX(tick);
            return (
              <g key={`xtick-${tick}`}>
                <line
                  x1={x}
                  x2={x}
                  y1={PLOT_BOTTOM}
                  y2={PLOT_BOTTOM + 4}
                  stroke={palette.axisTick}
                />
                <text
                  x={x}
                  y={PLOT_BOTTOM + 16}
                  textAnchor="middle"
                  fontSize="9"
                  fill={palette.axisText}
                >
                  {tick > 0 ? "+" : ""}
                  {Math.round(tick * 100)}%
                </text>
              </g>
            );
          })}

          {areaPath && (
            <path
              d={areaPath}
              fill={palette.pdfArea}
              fillOpacity={palette.pdfAreaOpacity}
            />
          )}
          {pdfPath && (
            <path
              d={pdfPath}
              fill="none"
              stroke={palette.pdfStroke}
              strokeWidth={2}
              strokeLinejoin="round"
              strokeLinecap="round"
            />
          )}
          {survivalPath && (
            <path
              d={survivalPath}
              fill="none"
              stroke={palette.survivalStroke}
              strokeWidth={1.6}
              strokeDasharray="5 4"
              strokeLinejoin="round"
              strokeLinecap="round"
            />
          )}

          {markers.map((marker) => {
            const labelY = 12 + marker.lane * 13;
            const anchor =
              marker.x < PLOT_LEFT + 60
                ? "start"
                : marker.x > PLOT_RIGHT - 60
                  ? "end"
                  : "middle";
            const labelX =
              anchor === "start"
                ? marker.x + 3
                : anchor === "end"
                  ? marker.x - 3
                  : marker.x;
            return (
              <g key={marker.key}>
                <line
                  x1={marker.x}
                  x2={marker.x}
                  y1={PLOT_TOP}
                  y2={PLOT_BOTTOM}
                  stroke={marker.color}
                  strokeWidth={1.2}
                  strokeDasharray={marker.dashed ? "4 3" : undefined}
                  strokeOpacity={0.9}
                />
                <text
                  x={labelX}
                  y={labelY}
                  textAnchor={anchor}
                  fontSize="9.5"
                  fill={marker.color}
                  fontWeight={600}
                >
                  {marker.label} · {marker.subLabel}
                </text>
              </g>
            );
          })}

          {minDamage !== undefined && (
            <text
              x={PLOT_LEFT}
              y={VIEW_HEIGHT - 8}
              textAnchor="start"
              fontSize="9.5"
              fill={palette.captionText}
            >
              最低伤 {formatDamage(minDamage)}
            </text>
          )}
          {maxDamage !== undefined && (
            <text
              x={PLOT_RIGHT + 40}
              y={VIEW_HEIGHT - 8}
              textAnchor="end"
              fontSize="9.5"
              fill={palette.captionText}
            >
              最高伤 {formatDamage(maxDamage)}
            </text>
          )}

          {hoveredPoint && (
            <g pointerEvents="none">
              <line
                x1={hoveredX}
                x2={hoveredX}
                y1={PLOT_TOP}
                y2={PLOT_BOTTOM}
                stroke={palette.crosshair}
                strokeWidth={1}
                strokeDasharray="3 3"
              />
              <circle
                cx={hoveredX}
                cy={hoveredPdfY}
                r={4}
                fill={palette.pdfStroke}
                stroke={palette.dotStroke}
                strokeWidth={1.5}
              />
              <circle
                cx={hoveredX}
                cy={hoveredSurvivalY}
                r={4}
                fill={palette.survivalStroke}
                stroke={palette.dotStroke}
                strokeWidth={1.5}
              />
            </g>
          )}
        </svg>

        {hoveredPoint && (
          <div
            className={cn(
              "pointer-events-none absolute top-2 z-10 w-[168px] rounded-md border px-2.5 py-2 text-[11px]",
              tooltipClass,
            )}
            style={{
              left: `${Math.min(
                82,
                Math.max(2, (hoveredX / VIEW_WIDTH) * 100 - 12),
              )}%`,
            }}
          >
            <div className="font-medium tabular-nums">
              浮动偏差 {formatSignedPercentRatio(hoveredPoint.up, 1)}
            </div>
            <div className="mt-1 flex justify-between gap-2">
              <span className={tooltipMutedClass}>存活 / 达标</span>
              <span className="font-mono tabular-nums">
                {formatProbabilityPercent(hoveredPoint.survivalProb, 1)}
              </span>
            </div>
            <div className="flex justify-between gap-2">
              <span className={tooltipMutedClass}>PDF</span>
              <span className="font-mono tabular-nums">
                {formatDecimal(hoveredPoint.pdf, 4)}
              </span>
            </div>
          </div>
        )}
      </div>
    </section>
  );
}
