import type {
  CatalogIndexItem,
  StatOverridesDto,
  StatVectorDto,
} from "@/api/client";

export const SIX_STAT_KEYS = [
  "str",
  "dex",
  "vit",
  "spr",
  "intel",
  "luck",
] as const;

export type SixStatKey = (typeof SIX_STAT_KEYS)[number];
export type StatRowKey = keyof StatOverridesDto;
export type StatVectorKey = keyof StatVectorDto;

export const STAT_ROWS: readonly {
  key: StatRowKey;
  label: string;
}[] = [
  { key: "str", label: "力" },
  { key: "dex", label: "器" },
  { key: "vit", label: "体" },
  { key: "spr", label: "精" },
  { key: "intel", label: "知" },
  { key: "luck", label: "运" },
  { key: "dp", label: "DP" },
  { key: "hp", label: "HP" },
];

export const STAT_VECTOR_ROWS: readonly {
  key: StatVectorKey;
  label: string;
}[] = STAT_ROWS.slice(0, 6).map((row) => ({
  key: row.key as StatVectorKey,
  label: row.label,
}));

export function parsePositiveIntegerId(value: unknown): number | undefined {
  if (typeof value === "number") {
    return Number.isSafeInteger(value) && value > 0 ? value : undefined;
  }
  if (typeof value !== "string") {
    return undefined;
  }
  const trimmed = value.trim();
  if (!/^\d+$/.test(trimmed)) {
    return undefined;
  }
  const parsed = Number(trimmed);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined;
}

export function findStyleItem(
  styles: CatalogIndexItem[] | undefined,
  styleId: number | undefined,
): CatalogIndexItem | undefined {
  if (styleId === undefined || styleId <= 0) {
    return undefined;
  }
  return styles?.find(
    (item) => parsePositiveIntegerId(item.id) === styleId,
  );
}

export function getStyleName(item: CatalogIndexItem | undefined): string {
  const nameZh = item?.nameZh?.trim();
  if (nameZh) {
    return nameZh;
  }
  const nameJa = item?.nameJa?.trim();
  if (nameJa) {
    return nameJa;
  }
  const label = item?.label?.trim();
  if (label) {
    return label;
  }
  return "";
}

export function getStyleDisplayName(
  item: CatalogIndexItem | undefined,
  styleId: number | undefined,
): string {
  const name = getStyleName(item);
  if (name) {
    return name;
  }
  return styleId !== undefined && styleId > 0
    ? `#${styleId}`
    : "未选择风格";
}

export function formatStatValue(value: number | undefined): string {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    return "—";
  }
  if (Number.isInteger(value)) {
    return String(value);
  }
  return value.toFixed(2).replace(/\.?0+$/, "");
}

export type ParsedIdList = {
  ids: number[];
  invalidTokens: string[];
};

export function parseIdListInput(input: string): ParsedIdList {
  const tokens = input
    .split(/[\s,，;；]+/)
    .map((token) => token.trim())
    .filter(Boolean);
  const ids: number[] = [];
  const invalidTokens: string[] = [];

  for (const token of tokens) {
    const parsed = parsePositiveIntegerId(token);
    if (parsed === undefined) {
      invalidTokens.push(token);
      continue;
    }
    if (!ids.includes(parsed)) {
      ids.push(parsed);
    }
  }

  return { ids, invalidTokens };
}

export function formatIdList(ids: number[] | undefined): string {
  return (ids ?? []).join(", ");
}

export function getSkillSourceLabel(source: string | undefined): string {
  const normalized = source?.trim();
  if (!normalized) {
    return "未知";
  }
  switch (normalized.toUpperCase()) {
    case "STYLE":
      return "风格";
    case "ORB":
      return "宝珠";
    case "MASTER":
      return "大师";
    case "GENERALIZED":
      return "通用";
    default:
      return normalized;
  }
}

export function getSkillSourceBadgeVariant(
  source: string | undefined,
): "default" | "secondary" | "outline" | "success" | "warning" {
  switch (source?.trim().toUpperCase()) {
    case "STYLE":
      return "default";
    case "ORB":
      return "warning";
    case "MASTER":
      return "success";
    case "GENERALIZED":
      return "secondary";
    default:
      return "outline";
  }
}

export function isAbortError(error: unknown): boolean {
  return (
    (error instanceof DOMException && error.name === "AbortError") ||
    (error instanceof Error && error.name === "AbortError")
  );
}
