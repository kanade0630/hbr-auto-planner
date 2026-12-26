import type { JsonNode } from "@/api/client";

/**
 * OpenAPI 生成的 JsonNode 类型仅包含 Jackson 节点元数据字段，
 * 而后端接口实际接收 / 返回任意 JSON 载荷，这里做极薄的类型转换封装。
 */
export function toJsonNode(value: unknown): JsonNode {
  return value as JsonNode;
}

/**
 * 后端返回的 payload 在运行时就是真实 JSON 对象，直接取回原始值。
 */
export function fromJsonNode(node: JsonNode | undefined): unknown {
  if (node === undefined || node === null) {
    return undefined;
  }
  return node as unknown;
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * 兼容直接保存的 version 1 快照，以及外层包裹了 { state } 的载荷。
 */
export function unwrapRawState(raw: unknown): unknown {
  if (isRecord(raw) && "state" in raw && !("version" in raw)) {
    return raw.state;
  }
  return raw;
}

export function unwrapStatePayload(node: JsonNode | undefined): unknown {
  return unwrapRawState(fromJsonNode(node));
}
