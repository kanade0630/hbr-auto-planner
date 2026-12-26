import { ApiError } from "@/api/client";
import type {
  CatalogIndexItem,
  OptimizationObjective,
  SolveJobStatus,
  TurnDecisionDto,
} from "@/api/client";

export const OBJECTIVE_LABELS: Record<OptimizationObjective, string> = {
  MAX_SINGLE_BURST: "单次核爆",
  MAX_TOTAL_DAMAGE: "T 回合总伤",
  MAX_SCORE: "最高总分",
};

export const OBJECTIVE_OPTIONS: readonly {
  value: OptimizationObjective;
  label: string;
  description: string;
}[] = [
  {
    value: "MAX_SINGLE_BURST",
    label: "单次核爆",
    description: "最大化整场单次最高伤害",
  },
  {
    value: "MAX_TOTAL_DAMAGE",
    label: "T 回合总伤",
    description: "最大化目标回合内累计伤害",
  },
  {
    value: "MAX_SCORE",
    label: "最高总分",
    description: "按高分挑战规则最大化预估总分",
  },
];

export type SolveStatusBadgeVariant =
  | "default"
  | "secondary"
  | "destructive"
  | "outline"
  | "success"
  | "warning";

export const SOLVE_STATUS_META: Record<
  SolveJobStatus,
  { label: string; variant: SolveStatusBadgeVariant }
> = {
  PENDING: { label: "排队中", variant: "warning" },
  RUNNING: { label: "求解中", variant: "default" },
  CANCELLING: { label: "取消中", variant: "warning" },
  COMPLETED: { label: "已完成", variant: "success" },
  CANCELLED: { label: "已取消", variant: "secondary" },
  FAILED: { label: "失败", variant: "destructive" },
};

export function getCatalogItemName(item: CatalogIndexItem): string {
  return (
    item.nameZh?.trim() ||
    item.nameJa?.trim() ||
    item.label?.trim() ||
    item.id?.trim() ||
    "未命名条目"
  );
}

export function formatNumber(
  value: number | null | undefined,
  maximumFractionDigits = 0,
): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return "—";
  }
  return value.toLocaleString("zh-CN", {
    maximumFractionDigits,
  });
}

export function getErrorMessage(
  error: unknown,
  fallback = "操作失败，请稍后重试",
): string {
  if (error instanceof ApiError) {
    return error.message || fallback;
  }
  if (error instanceof Error) {
    return error.message || fallback;
  }
  return fallback;
}

export function formatOdRhythm(
  decisions: readonly TurnDecisionDto[] | undefined,
): string {
  if (!decisions || decisions.length === 0) {
    return "无 OD";
  }

  const parts: string[] = [];
  decisions.forEach((decision, index) => {
    const preOdLevel = decision.preOdLevel ?? 0;
    const postOdLevel = decision.postOdLevel ?? 0;
    if (preOdLevel === 0 && postOdLevel === 0) {
      return;
    }

    const turnLabel = `T${index + 1}`;
    if (preOdLevel > 0 && postOdLevel > 0) {
      parts.push(`${turnLabel}:OD${preOdLevel}→OD${postOdLevel}`);
      return;
    }
    if (preOdLevel > 0) {
      parts.push(`${turnLabel}:OD${preOdLevel}→`);
      return;
    }
    parts.push(`${turnLabel}:→OD${postOdLevel}`);
  });

  return parts.length > 0 ? parts.join(" · ") : "无 OD";
}
