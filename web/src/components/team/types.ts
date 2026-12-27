import type {
  CatalogIndexItem,
  PartyMemberRequest,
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
export type ManualStatKey =
  | "str"
  | "dex"
  | "vit"
  | "spr"
  | "intel"
  | "luck"
  | "dp"
  | "hp";

export type StatRowDef<K extends ManualStatKey = ManualStatKey> = {
  key: K;
  label: string;
};

export const SIX_STAT_ROWS: readonly StatRowDef<SixStatKey>[] = [
  { key: "str", label: "力" },
  { key: "dex", label: "器" },
  { key: "vit", label: "体" },
  { key: "spr", label: "精" },
  { key: "intel", label: "知" },
  { key: "luck", label: "运" },
];

export const RESOURCE_STAT_ROWS: readonly StatRowDef<"dp" | "hp">[] = [
  { key: "dp", label: "DP" },
  { key: "hp", label: "HP" },
];

export const STAT_ROWS: readonly StatRowDef[] = [
  ...SIX_STAT_ROWS,
  ...RESOURCE_STAT_ROWS,
];

/**
 * 判断槽位是否已配置风格或角色标识。
 */
export function isMemberConfigured(member: PartyMemberRequest): boolean {
  return (
    (member.styleId ?? 0) > 0 ||
    (member.characterLabel ?? "").trim() !== ""
  );
}

/**
 * 返回槽位中缺失或无效（非有限数字或小于 0）的最终面板项标签。
 */
export function getMissingManualStatLabels(
  member: PartyMemberRequest,
): string[] {
  return STAT_ROWS.filter(({ key }) => {
    const value = member[key];
    return typeof value !== "number" || !Number.isFinite(value) || value < 0;
  }).map(({ label }) => label);
}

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

/**
 * 清洗并拆分角色显示名称，例如 "茅森 月歌 — Ruka Kayamori — " -> { primary: "茅森 月歌", secondary: "Ruka Kayamori" }。
 */
export function splitCharacterDisplayName(
  nameZh?: string,
  nameJa?: string,
  fallbackLabel?: string,
): { primary: string; secondary?: string } {
  const cleanParts = (raw?: string): string[] => {
    if (!raw) {
      return [];
    }
    return raw
      .split(/\s*[—–]\s*/)
      .map((part) => part.trim())
      .filter(Boolean);
  };

  const zhParts = cleanParts(nameZh);
  const jaParts = cleanParts(nameJa);
  const fallbackParts = cleanParts(fallbackLabel);

  if (zhParts.length >= 2) {
    return {
      primary: zhParts[0]!,
      secondary: zhParts.slice(1).join(" · "),
    };
  }

  const primary =
    zhParts[0] ?? jaParts[0] ?? fallbackParts[0] ?? "未命名角色";
  const secondaryCandidate =
    jaParts[0] && jaParts[0] !== primary
      ? jaParts[0]
      : fallbackParts[0] && fallbackParts[0] !== primary
        ? fallbackParts[0]
        : undefined;

  return secondaryCandidate
    ? { primary, secondary: secondaryCandidate }
    : { primary };
}

const ROLE_LABEL_MAP: Record<string, string> = {
  attacker: "攻击",
  breaker: "破盾",
  blaster: "破坏",
  healer: "治疗",
  buffer: "增益",
  debuffer: "减益",
  defender: "防御",
  admiral: "统帅",
  rider: "骑手",
};

/**
 * 将后端风格定位枚举映射为中文简称，未知值回退原始文本。
 */
export function formatRoleLabel(role?: string): string {
  const trimmed = role?.trim();
  if (!trimmed) {
    return "";
  }
  return ROLE_LABEL_MAP[trimmed.toLowerCase()] ?? trimmed;
}

const WEAPON_TYPE_LABEL_MAP: Record<string, string> = {
  slash: "斩",
  pierce: "突",
  crush: "打",
};

/**
 * 将后端武器属性枚举映射为中文简称，未知值回退原始文本。
 */
export function formatWeaponTypeLabel(weaponType?: string): string {
  const trimmed = weaponType?.trim();
  if (!trimmed) {
    return "";
  }
  return WEAPON_TYPE_LABEL_MAP[trimmed.toLowerCase()] ?? trimmed;
}

const ELEMENT_LABEL_MAP: Record<string, string> = {
  fire: "火",
  ice: "冰",
  thunder: "雷",
  light: "光",
  dark: "暗",
};

/**
 * 将后端元素属性枚举映射为中文简称，未知值回退原始文本。
 */
export function formatElementLabel(element?: string): string {
  const trimmed = element?.trim();
  if (!trimmed) {
    return "";
  }
  return ELEMENT_LABEL_MAP[trimmed.toLowerCase()] ?? trimmed;
}

/**
 * 返回不同稀有度（SSR / SS / S / A）的徽章配色样式。
 */
export function getTierBadgeClassName(tier?: string): string {
  switch (tier?.trim().toUpperCase()) {
    case "SSR":
      return "border-fuchsia-500/50 bg-gradient-to-r from-amber-500/20 via-rose-500/20 to-fuchsia-500/20 font-semibold text-fuchsia-700 dark:border-fuchsia-400/50 dark:text-fuchsia-200";
    case "SS":
      return "border-amber-500/50 bg-amber-500/15 font-semibold text-amber-700 dark:border-amber-400/50 dark:bg-amber-400/15 dark:text-amber-200";
    case "S":
      return "border-sky-500/50 bg-sky-500/15 text-sky-700 dark:border-sky-400/50 dark:bg-sky-400/15 dark:text-sky-200";
    case "A":
      return "border-emerald-500/50 bg-emerald-500/15 text-emerald-700 dark:border-emerald-400/50 dark:bg-emerald-400/15 dark:text-emerald-200";
    default:
      return "border-border bg-muted text-muted-foreground";
  }
}
