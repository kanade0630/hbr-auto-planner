import {
  useMutation,
  useQuery,
  useQueryClient,
  type QueryKey,
  type UseQueryOptions,
} from "@tanstack/react-query";

import type { components, paths } from "./generated/schema";

type Schemas = components["schemas"];

export type BattleSetupRequest = Schemas["BattleSetupRequest"];
export type EnemySetupRequest = Schemas["EnemySetupRequest"];
export type PartyMemberRequest = Schemas["PartyMemberRequest"];
export type PinnedAction = Schemas["PinnedAction"];
export type PinnedTurn = Schemas["PinnedTurn"];
export type SolveJobRequest = Schemas["SolveJobRequest"];
export type SolveSubmitResponse = Schemas["SolveSubmitResponse"];
export type ActionChoice = Schemas["ActionChoice"];
export type FloatProbOptions = Schemas["FloatProbOptions"];
export type ScoreEstimateOptions = Schemas["ScoreEstimateOptions"];
export type SimulateRequest = Schemas["SimulateRequest"];
export type SwapOp = Schemas["SwapOp"];
export type TurnDecisionDto = Schemas["TurnDecisionDto"];
export type BattleStateSnapshot = Schemas["BattleStateSnapshot"];
export type DamageRiskSummary = Schemas["DamageRiskSummary"];
export type FloatDistribution = Schemas["FloatDistribution"];
export type FloatPoint = Schemas["FloatPoint"];
export type FloatRiskReport = Schemas["FloatRiskReport"];
export type ScoreResult = Schemas["ScoreResult"];
export type SimulateResponse = Schemas["SimulateResponse"];
export type StatusEntrySnapshot = Schemas["StatusEntrySnapshot"];
export type TurnSimulationRecord = Schemas["TurnSimulationRecord"];
export type CreateShareRequest = Schemas["CreateShareRequest"];
export type JsonNode = Schemas["JsonNode"];
export type ShareDto = Schemas["ShareDto"];
export type SaveRotationRequest = Schemas["SaveRotationRequest"];
export type RotationDto = Schemas["RotationDto"];
export type SavePresetRequest = Schemas["SavePresetRequest"];
export type PresetDto = Schemas["PresetDto"];
export type CalcStatsRequest = Schemas["CalcStatsRequest"];
export type AvailableSkillDto = Schemas["AvailableSkillDto"];
export type BiasStats = Schemas["BiasStats"];
export type CalcStatsResponse = Schemas["CalcStatsResponse"];
export type MemberStatResponse = Schemas["MemberStatResponse"];
export type SixStats = Schemas["SixStats"];
export type SolveCandidateDto = Schemas["SolveCandidateDto"];
export type SolveJobStatusDto = Schemas["SolveJobStatusDto"];
export type SolveProgressDto = Schemas["SolveProgressDto"];
export type SolveResultDto = Schemas["SolveResultDto"];
export type HealthStatus = Schemas["HealthStatus"];
export type CatalogIndexItem = Schemas["CatalogIndexItem"];
export type CatalogIndexResponse = Schemas["CatalogIndexResponse"];
export type CatalogTeamsResponse = Schemas["CatalogTeamsResponse"];
export type CatalogTeamGroupDto = Schemas["CatalogTeamGroupDto"];
export type CatalogCharacterGroupDto = Schemas["CatalogCharacterGroupDto"];
export type CatalogStyleItemDto = Schemas["CatalogStyleItemDto"];
export type CatalogScoreAttacksResponse = Schemas["CatalogScoreAttacksResponse"];
export type CatalogScoreAttackDto = Schemas["CatalogScoreAttackDto"];
export type CatalogScoreAttackBattleDto = Schemas["CatalogScoreAttackBattleDto"];
export type CatalogScoreAttackEnemyDto = Schemas["CatalogScoreAttackEnemyDto"];
export type CatalogScoreAttackRuleDto = Schemas["CatalogScoreAttackRuleDto"];
export type SynchroSetupRequest = Schemas["SynchroSetupRequest"];
export type ElementTranscendenceSetupRequest = Schemas["ElementTranscendenceSetupRequest"];
export type CatalogGrowthResponse = Schemas["CatalogGrowthResponse"];
export type CatalogAccessoryDto = Schemas["CatalogAccessoryDto"];
export type CatalogSupportSkillDto = Schemas["CatalogSupportSkillDto"];
export type CatalogLatentAbilityDto = Schemas["CatalogLatentAbilityDto"];
export type CatalogRoleAbilityDto = Schemas["CatalogRoleAbilityDto"];
export type CatalogPassiveOptionDto = Schemas["CatalogPassiveOptionDto"];

export type BattleMode = NonNullable<BattleSetupRequest["mode"]>;
export type OptimizationObjective = NonNullable<SolveJobRequest["objective"]>;
export type SolveJobStatus = NonNullable<SolveJobStatusDto["status"]>;

export type HealthResponse = HealthStatus;

export type CatalogIndexCounts = {
  styles: number;
  skills: number;
  enemies: number;
};

export type ApiErrorBody = {
  code?: string;
  message?: string;
  error?: string;
  detail?: string;
};

type JsonContent<Content> = Content extends { "*/*": infer Body }
  ? Body
  : Content extends { "application/json": infer Body }
    ? Body
    : never;

type OperationResponse<Operation> = Operation extends {
  responses: { 200: { content: infer Content } };
}
  ? JsonContent<Content>
  : never;

type ApiGetResponse<P extends keyof paths> = paths[P] extends {
  get: infer Operation;
}
  ? OperationResponse<Operation>
  : never;

type ApiPostResponse<P extends keyof paths> = paths[P] extends {
  post: infer Operation;
}
  ? OperationResponse<Operation>
  : never;

type ApiDeleteResponse<P extends keyof paths> = paths[P] extends {
  delete: infer Operation;
}
  ? OperationResponse<Operation>
  : never;

const API_BASE = "/api/v1";

function buildApiPath(path: string): string {
  if (path.startsWith("/api/")) {
    return path;
  }
  return `${API_BASE}${path.startsWith("/") ? path : `/${path}`}`;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function readErrorBody(value: unknown): ApiErrorBody {
  if (!isRecord(value)) {
    return {};
  }
  const readString = (key: string): string | undefined => {
    const field = value[key];
    return typeof field === "string" && field.trim() ? field : undefined;
  };
  return {
    code: readString("code"),
    message: readString("message"),
    error: readString("error"),
    detail: readString("detail"),
  };
}

function defaultErrorMessage(status: number): string {
  if (status === 400) {
    return "请求参数有误";
  }
  if (status === 404) {
    return "请求的资源不存在";
  }
  if (status === 409) {
    return "请求与当前资源状态冲突";
  }
  if (status === 422) {
    return "请求内容无法处理";
  }
  if (status >= 500) {
    return "服务器内部错误，请稍后重试";
  }
  return "请求失败，请稍后重试";
}

function extractErrorMessage(
  body: ApiErrorBody,
  status: number,
): string {
  return (
    body.message ??
    body.detail ??
    body.error ??
    body.code ??
    defaultErrorMessage(status)
  );
}

function parseJsonSafely<T>(text: string): T | null {
  try {
    return JSON.parse(text) as T;
  } catch {
    return null;
  }
}

export class ApiError extends Error {
  readonly status: number;
  readonly path: string;
  readonly code?: string;
  readonly detail?: string;

  constructor(
    message: string,
    status: number,
    path: string,
    options?: { code?: string; detail?: string; cause?: unknown },
  ) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.path = path;
    this.code = options?.code;
    this.detail = options?.detail;
    if (options?.cause !== undefined) {
      this.cause = options.cause;
    }
  }
}

async function requestJson<T>(
  method: "GET" | "POST" | "DELETE",
  path: string,
  options?: {
    body?: unknown;
    signal?: AbortSignal;
  },
): Promise<T> {
  const url = buildApiPath(path);
  const headers: Record<string, string> = {
    Accept: "application/json",
  };
  if (options?.body !== undefined) {
    headers["Content-Type"] = "application/json";
  }

  let response: Response;
  try {
    response = await fetch(url, {
      method,
      headers,
      body:
        options?.body === undefined ? undefined : JSON.stringify(options.body),
      signal: options?.signal,
    });
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === "AbortError") {
      throw cause;
    }
    throw new ApiError(`无法连接到服务：${url}`, 0, url, {
      detail: "网络请求失败",
      cause,
    });
  }

  if (!response.ok) {
    let body: ApiErrorBody = {};
    try {
      const text = await response.text();
      if (text) {
        body = readErrorBody(parseJsonSafely<unknown>(text));
      }
    } catch {
      // 错误响应读取失败时使用通用错误信息。
    }
    throw new ApiError(
      extractErrorMessage(body, response.status),
      response.status,
      url,
      {
        code: body.code,
        detail: body.detail ?? body.message,
      },
    );
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }
  const parsed = parseJsonSafely<T>(text);
  if (parsed === null) {
    throw new ApiError(`响应不是合法 JSON：${url}`, response.status, url);
  }
  return parsed;
}

export function apiGet<P extends keyof paths>(
  path: P,
  signal?: AbortSignal,
): Promise<ApiGetResponse<P>>;
export function apiGet<T>(path: string, signal?: AbortSignal): Promise<T>;
export async function apiGet<T>(
  path: string,
  signal?: AbortSignal,
): Promise<T> {
  return requestJson<T>("GET", path, { signal });
}

export function apiPost<P extends keyof paths>(
  path: P,
  body: unknown,
  signal?: AbortSignal,
): Promise<ApiPostResponse<P>>;
export function apiPost<T>(
  path: string,
  body: unknown,
  signal?: AbortSignal,
): Promise<T>;
export async function apiPost<T>(
  path: string,
  body: unknown,
  signal?: AbortSignal,
): Promise<T> {
  return requestJson<T>("POST", path, { body, signal });
}

export function apiDelete<P extends keyof paths>(
  path: P,
  signal?: AbortSignal,
): Promise<ApiDeleteResponse<P> extends never ? void : ApiDeleteResponse<P>>;
export function apiDelete<T = void>(
  path: string,
  signal?: AbortSignal,
): Promise<T>;
export async function apiDelete<T = void>(
  path: string,
  signal?: AbortSignal,
): Promise<T> {
  return requestJson<T>("DELETE", path, { signal });
}

function encodeSegment(value: string): string {
  return encodeURIComponent(value);
}

export function getHealth(signal?: AbortSignal): Promise<HealthStatus> {
  return apiGet<HealthStatus>("/health", signal);
}

export function getCatalogIndex(
  signal?: AbortSignal,
): Promise<CatalogIndexResponse> {
  return apiGet<CatalogIndexResponse>("/catalog/index", signal);
}

export function getCatalogTeams(
  signal?: AbortSignal,
): Promise<CatalogTeamsResponse> {
  return apiGet<CatalogTeamsResponse>("/catalog/teams", signal);
}

export function getCatalogScoreAttacks(
  signal?: AbortSignal,
): Promise<CatalogScoreAttacksResponse> {
  return apiGet<CatalogScoreAttacksResponse>("/catalog/score-attacks", signal);
}

/**
 * 获取养成与机制目录（饰品、共鸣技能、潜能能力、角色能力）。
 */
export function fetchCatalogGrowth(
  signal?: AbortSignal,
): Promise<CatalogGrowthResponse> {
  return apiGet<CatalogGrowthResponse>("/catalog/growth", signal);
}

export function calcStats(
  body: CalcStatsRequest,
  signal?: AbortSignal,
): Promise<CalcStatsResponse> {
  return apiPost<CalcStatsResponse>("/calc/stats", body, signal);
}

export function simulateBattle(
  body: SimulateRequest,
  signal?: AbortSignal,
): Promise<SimulateResponse> {
  return apiPost<SimulateResponse>("/simulate", body, signal);
}

export function submitSolve(
  body: SolveJobRequest,
  signal?: AbortSignal,
): Promise<SolveSubmitResponse> {
  return apiPost<SolveSubmitResponse>("/solve", body, signal);
}

export function getSolveStatus(
  jobId: string,
  signal?: AbortSignal,
): Promise<SolveJobStatusDto> {
  return apiGet<SolveJobStatusDto>(`/solve/${encodeSegment(jobId)}`, signal);
}

export function cancelSolve(
  jobId: string,
  signal?: AbortSignal,
): Promise<SolveJobStatusDto> {
  return apiDelete<SolveJobStatusDto>(
    `/solve/${encodeSegment(jobId)}`,
    signal,
  );
}

export function listPresets(signal?: AbortSignal): Promise<PresetDto[]> {
  return apiGet<PresetDto[]>("/presets", signal);
}

export function getPreset(
  id: string,
  signal?: AbortSignal,
): Promise<PresetDto> {
  return apiGet<PresetDto>(`/presets/${encodeSegment(id)}`, signal);
}

export function savePreset(
  body: SavePresetRequest,
  signal?: AbortSignal,
): Promise<PresetDto> {
  return apiPost<PresetDto>("/presets", body, signal);
}

export function deletePreset(
  id: string,
  signal?: AbortSignal,
): Promise<void> {
  return apiDelete<void>(`/presets/${encodeSegment(id)}`, signal);
}

export function listRotations(
  presetId?: string,
  signal?: AbortSignal,
): Promise<RotationDto[]> {
  const query = presetId ? `?presetId=${encodeURIComponent(presetId)}` : "";
  return apiGet<RotationDto[]>(`/rotations${query}`, signal);
}

export function getRotation(
  id: string,
  signal?: AbortSignal,
): Promise<RotationDto> {
  return apiGet<RotationDto>(`/rotations/${encodeSegment(id)}`, signal);
}

export function saveRotation(
  body: SaveRotationRequest,
  signal?: AbortSignal,
): Promise<RotationDto> {
  return apiPost<RotationDto>("/rotations", body, signal);
}

export function deleteRotation(
  id: string,
  signal?: AbortSignal,
): Promise<void> {
  return apiDelete<void>(`/rotations/${encodeSegment(id)}`, signal);
}

export function createShare(
  body: CreateShareRequest,
  signal?: AbortSignal,
): Promise<ShareDto> {
  return apiPost<ShareDto>("/shares", body, signal);
}

export function getShare(
  code: string,
  signal?: AbortSignal,
): Promise<ShareDto> {
  return apiGet<ShareDto>(`/shares/${encodeSegment(code)}`, signal);
}

export type SolveEventHandlers = {
  onProgress?: (payload: SolveProgressDto) => void;
  onCompleted?: (payload: SolveJobStatusDto) => void;
  onCancelled?: (payload: SolveJobStatusDto) => void;
  onFailed?: (payload: SolveJobStatusDto) => void;
  onError?: (error: ApiError | Event) => void;
};

function parseEventPayload<T>(event: MessageEvent<string>): T | null {
  try {
    return JSON.parse(event.data) as T;
  } catch {
    return null;
  }
}

export function subscribeSolveEvents(
  jobId: string,
  handlers: SolveEventHandlers,
): () => void {
  const url = buildApiPath(`/solve/${encodeSegment(jobId)}/events`);
  const source = new EventSource(url);
  let closed = false;

  const close = () => {
    if (closed) {
      return;
    }
    closed = true;
    source.close();
  };

  const parseOrReport = <T>(event: MessageEvent<string>): T | null => {
    const payload = parseEventPayload<T>(event);
    if (payload === null) {
      handlers.onError?.(
        new ApiError(`无法解析求解事件：${url}`, 0, url, {
          detail: "事件载荷不是合法 JSON",
        }),
      );
    }
    return payload;
  };

  source.addEventListener("progress", (event) => {
    const payload = parseOrReport<SolveProgressDto>(
      event as MessageEvent<string>,
    );
    if (payload !== null) {
      handlers.onProgress?.(payload);
    }
  });

  source.addEventListener("completed", (event) => {
    const payload = parseOrReport<SolveJobStatusDto>(
      event as MessageEvent<string>,
    );
    if (payload !== null) {
      handlers.onCompleted?.(payload);
    }
    close();
  });

  source.addEventListener("cancelled", (event) => {
    const payload = parseOrReport<SolveJobStatusDto>(
      event as MessageEvent<string>,
    );
    if (payload !== null) {
      handlers.onCancelled?.(payload);
    }
    close();
  });

  source.addEventListener("failed", (event) => {
    const payload = parseOrReport<SolveJobStatusDto>(
      event as MessageEvent<string>,
    );
    if (payload !== null) {
      handlers.onFailed?.(payload);
    }
    close();
  });

  source.onerror = (event) => {
    if (!closed) {
      handlers.onError?.(event);
    }
  };

  return close;
}

export const queryKeys = {
  health: ["health"] as const,
  catalog: ["catalog"] as const,
  catalogIndex: ["catalog", "index"] as const,
  catalogTeams: ["catalog", "teams"] as const,
  catalogScoreAttacks: ["catalog", "score-attacks"] as const,
  catalogGrowth: ["catalog", "growth"] as const,
  solve: ["solve"] as const,
  solveStatus: (jobId: string) => ["solve", "status", jobId] as const,
  presets: ["presets"] as const,
  preset: (id: string) => ["presets", id] as const,
  rotations: ["rotations"] as const,
  rotationsByPreset: (presetId?: string) =>
    ["rotations", presetId ?? "all"] as const,
  rotation: (id: string) => ["rotations", "detail", id] as const,
  shares: ["shares"] as const,
  share: (code: string) => ["shares", code] as const,
};

function invalidateQueries(
  queryClient: ReturnType<typeof useQueryClient>,
  keys: QueryKey[],
): Promise<void> {
  return Promise.all(
    keys.map((queryKey) => queryClient.invalidateQueries({ queryKey })),
  ).then(() => undefined);
}

export function useHealthQuery() {
  return useQuery({
    queryKey: queryKeys.health,
    queryFn: ({ signal }) => getHealth(signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 15_000,
  });
}

export function useCatalogIndexQuery() {
  return useQuery({
    queryKey: queryKeys.catalogIndex,
    queryFn: ({ signal }) => getCatalogIndex(signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 60_000,
  });
}

export function useCatalogTeamsQuery() {
  return useQuery({
    queryKey: queryKeys.catalogTeams,
    queryFn: ({ signal }) => getCatalogTeams(signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 60_000,
  });
}

export function useCatalogScoreAttacksQuery() {
  return useQuery({
    queryKey: queryKeys.catalogScoreAttacks,
    queryFn: ({ signal }) => getCatalogScoreAttacks(signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 60_000,
  });
}

/**
 * 查询养成与机制目录，与部队目录保持一致的缓存策略。
 */
export function useCatalogGrowthQuery() {
  return useQuery({
    queryKey: queryKeys.catalogGrowth,
    queryFn: ({ signal }) => fetchCatalogGrowth(signal),
    retry: 0,
    refetchOnWindowFocus: false,
    staleTime: 60_000,
  });
}

export function useCalcStatsMutation() {
  return useMutation({
    mutationFn: (body: CalcStatsRequest) => calcStats(body),
  });
}

export function useSimulateMutation() {
  return useMutation({
    mutationFn: (body: SimulateRequest) => simulateBattle(body),
  });
}

export function useSubmitSolveMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: SolveJobRequest) => submitSolve(body),
    onSuccess: (data) => {
      if (data.jobId) {
        void queryClient.invalidateQueries({
          queryKey: queryKeys.solveStatus(data.jobId),
        });
      }
    },
  });
}

export function useCancelSolveMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (jobId: string) => cancelSolve(jobId),
    onSuccess: (data, jobId) => {
      queryClient.setQueryData(queryKeys.solveStatus(jobId), data);
      void queryClient.invalidateQueries({
        queryKey: queryKeys.solveStatus(jobId),
      });
    },
  });
}

export function useSolveStatusQuery(
  jobId: string | null | undefined,
  options?: Omit<
    UseQueryOptions<
      SolveJobStatusDto,
      Error,
      SolveJobStatusDto,
      readonly unknown[]
    >,
    "queryKey" | "queryFn"
  >,
) {
  const normalizedJobId = jobId ?? "";
  return useQuery({
    queryKey: queryKeys.solveStatus(normalizedJobId),
    queryFn: ({ signal }) => getSolveStatus(normalizedJobId, signal),
    enabled: Boolean(normalizedJobId),
    ...options,
  });
}

export function usePresetsQuery() {
  return useQuery({
    queryKey: queryKeys.presets,
    queryFn: ({ signal }) => listPresets(signal),
  });
}

export function useSavePresetMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: SavePresetRequest) => savePreset(body),
    onSuccess: (data) =>
      invalidateQueries(queryClient, [
        queryKeys.presets,
        ...(data.id ? [queryKeys.preset(data.id)] : []),
      ]),
  });
}

export function useDeletePresetMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => deletePreset(id),
    onSuccess: (_data, id) =>
      invalidateQueries(queryClient, [
        queryKeys.presets,
        queryKeys.preset(id),
        queryKeys.rotations,
      ]),
  });
}

export function useRotationsQuery(presetId?: string) {
  return useQuery({
    queryKey: queryKeys.rotationsByPreset(presetId),
    queryFn: ({ signal }) => listRotations(presetId, signal),
  });
}

export function useSaveRotationMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: SaveRotationRequest) => saveRotation(body),
    onSuccess: (data) =>
      invalidateQueries(queryClient, [
        queryKeys.rotations,
        ...(data.id ? [queryKeys.rotation(data.id)] : []),
      ]),
  });
}

export function useDeleteRotationMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => deleteRotation(id),
    onSuccess: (_data, id) =>
      invalidateQueries(queryClient, [
        queryKeys.rotations,
        queryKeys.rotation(id),
      ]),
  });
}

export function useCreateShareMutation() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: CreateShareRequest) => createShare(body),
    onSuccess: (data) => {
      if (data.code) {
        queryClient.setQueryData(queryKeys.share(data.code), data);
      }
      void queryClient.invalidateQueries({ queryKey: queryKeys.shares });
    },
  });
}

export function useShareQuery(code: string | null | undefined) {
  const normalizedCode = code ?? "";
  return useQuery({
    queryKey: queryKeys.share(normalizedCode),
    queryFn: ({ signal }) => getShare(normalizedCode, signal),
    enabled: Boolean(normalizedCode),
  });
}

export function toCatalogCounts(
  data: CatalogIndexResponse | undefined,
): CatalogIndexCounts | undefined {
  if (!data) {
    return undefined;
  }
  const count = (items: CatalogIndexItem[] | undefined): number =>
    Array.isArray(items) ? items.length : 0;
  return {
    styles: count(data.styles),
    skills: count(data.skills),
    enemies: count(data.enemies),
  };
}
