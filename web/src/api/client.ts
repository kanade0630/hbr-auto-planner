import { useQuery } from "@tanstack/react-query";

import type { components, paths } from "./generated/schema";

export type ApiResponse<P extends keyof paths> = paths[P] extends {
  get: {
    responses: {
      200: {
        content: {
          "application/json": infer Body;
        };
      };
    };
  };
}
  ? Body
  : never;

export type HealthResponse = ApiResponse<"/api/v1/health">;
export type CatalogIndexResponse = ApiResponse<"/api/v1/catalog/index">;

type CatalogIndexSchema = components["schemas"]["CatalogIndexResponse"];

export type CatalogIndexCounts = {
  styles: number;
  skills: number;
  enemies: number;
};

export class ApiError extends Error {
  readonly status: number;
  readonly path: string;

  constructor(message: string, status: number, path: string) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.path = path;
  }
}

export async function apiGet<P extends keyof paths>(
  path: P,
  signal?: AbortSignal,
): Promise<ApiResponse<P>> {
  let response: Response;
  try {
    response = await fetch(path, {
      method: "GET",
      headers: { Accept: "application/json" },
      signal,
    });
  } catch (cause) {
    throw new ApiError(
      cause instanceof Error ? cause.message : "网络请求失败",
      0,
      path,
    );
  }

  if (!response.ok) {
    throw new ApiError(
      `请求失败：${path}（HTTP ${response.status}）`,
      response.status,
      path,
    );
  }

  try {
    return (await response.json()) as ApiResponse<P>;
  } catch {
    throw new ApiError(`响应不是合法 JSON：${path}`, response.status, path);
  }
}

export function useHealthQuery() {
  return useQuery({
    queryKey: ["health"] as const,
    queryFn: ({ signal }) => apiGet("/api/v1/health", signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 15_000,
  });
}

export function useCatalogIndexQuery() {
  return useQuery({
    queryKey: ["catalog", "index"] as const,
    queryFn: ({ signal }) => apiGet("/api/v1/catalog/index", signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 60_000,
  });
}

export function toCatalogCounts(
  data: CatalogIndexSchema | undefined,
): CatalogIndexCounts | undefined {
  if (!data) {
    return undefined;
  }
  const count = (items: unknown[] | undefined): number =>
    Array.isArray(items) ? items.length : 0;
  return {
    styles: count(data.styles),
    skills: count(data.skills),
    enemies: count(data.enemies),
  };
}
