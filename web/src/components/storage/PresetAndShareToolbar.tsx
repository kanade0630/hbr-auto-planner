import { useQueryClient } from "@tanstack/react-query";
import {
  CheckCircle2,
  CloudUpload,
  Download,
  FileJson,
  Link2,
  Loader2,
  Save,
  Trash2,
  Upload,
  X,
} from "lucide-react";
import { useRef, useState } from "react";

import {
  getShare,
  queryKeys,
  useCreateShareMutation,
  useDeletePresetMutation,
  useDeleteRotationMutation,
  usePresetsQuery,
  useRotationsQuery,
  useSavePresetMutation,
  useSaveRotationMutation,
  type ShareDto,
} from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { cn } from "@/lib/utils";
import { usePlannerStore } from "@/stores/plannerStore";

import {
  fromJsonNode,
  toJsonNode,
  unwrapRawState,
  unwrapStatePayload,
} from "./jsonNode";
import { buildTimestampedFileName } from "@/components/results/resultFormatters";

export type ShareLoadResult =
  | { ok: true; code: string }
  | { ok: false; error: string };

export type PresetAndShareToolbarProps = {
  className?: string;
  onShareLoaded?: (result: ShareLoadResult) => void;
};

type ToolbarDialog = "preset" | "rotation" | "share" | "import" | null;

type Feedback = {
  tone: "success" | "error";
  message: string;
};

function extractErrorMessage(error: unknown, fallback: string): string {
  if (error instanceof Error && error.message) {
    return error.message;
  }
  return fallback;
}

/**
 * 从分享短链响应中解析规划状态 JSON，兼容直接 version 1 快照与 { state } 包装。
 */
export async function loadShareCode(code: string): Promise<ShareLoadResult> {
  const normalizedCode = code.trim();
  if (!normalizedCode) {
    const error = "分享短码不能为空";
    return { ok: false, error };
  }
  try {
    const share = await getShare(normalizedCode);
    const payload = unwrapStatePayload(share.payload);
    if (payload === undefined || payload === null) {
      return { ok: false, error: "分享内容缺少状态载荷" };
    }
    const json = typeof payload === "string" ? payload : JSON.stringify(payload);
    const result = usePlannerStore.getState().importStateJson(json);
    if (!result.ok) {
      return { ok: false, error: `分享载荷校验失败：${result.error}` };
    }
    return { ok: true, code: normalizedCode };
  } catch (error) {
    return {
      ok: false,
      error: `加载分享失败：${extractErrorMessage(error, "请检查短码或网络")}`,
    };
  }
}

export function PresetAndShareToolbar(
  props: PresetAndShareToolbarProps = {},
) {
  const queryClient = useQueryClient();
  const [activeDialog, setActiveDialog] = useState<ToolbarDialog>(null);
  const [feedback, setFeedback] = useState<Feedback | null>(null);
  const [presetName, setPresetName] = useState("");
  const [rotationTitle, setRotationTitle] = useState("");
  const [rotationPresetId, setRotationPresetId] = useState("");
  const [presetFormError, setPresetFormError] = useState<string | null>(null);
  const [rotationFormError, setRotationFormError] = useState<string | null>(
    null,
  );
  const [importText, setImportText] = useState("");
  const [importError, setImportError] = useState<string | null>(null);
  const [shareResult, setShareResult] = useState<ShareDto | null>(null);
  const [shareLink, setShareLink] = useState("");
  const [copied, setCopied] = useState(false);
  const [shareError, setShareError] = useState<string | null>(null);
  const [shareCodeInput, setShareCodeInput] = useState("");
  const [loadingShare, setLoadingShare] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const presetsQuery = usePresetsQuery();
  const rotationsQuery = useRotationsQuery();
  const savePresetMutation = useSavePresetMutation();
  const deletePresetMutation = useDeletePresetMutation();
  const saveRotationMutation = useSaveRotationMutation();
  const deleteRotationMutation = useDeleteRotationMutation();
  const createShareMutation = useCreateShareMutation();

  const mode = usePlannerStore((state) => state.mode);
  const turns = usePlannerStore((state) => state.manualTurns);
  const exportStateJson = usePlannerStore((state) => state.exportStateJson);
  const importStateJson = usePlannerStore((state) => state.importStateJson);

  const notify = (tone: Feedback["tone"], message: string) => {
    setFeedback({ tone, message });
  };

  const openDialog = (dialog: ToolbarDialog) => {
    setPresetFormError(null);
    setRotationFormError(null);
    setImportError(null);
    setShareError(null);
    if (dialog === "import") {
      setImportText("");
    }
    setActiveDialog(dialog);
  };

  const closeDialog = () => {
    setActiveDialog(null);
  };

  const handleSavePreset = async () => {
    const name = presetName.trim();
    if (!name) {
      setPresetFormError("请填写预设名称");
      return;
    }
    setPresetFormError(null);
    try {
      const statePayload = JSON.parse(exportStateJson()) as unknown;
      const saved = await savePresetMutation.mutateAsync({
        name,
        payload: toJsonNode(statePayload),
      });
      setPresetName("");
      notify("success", `已保存队伍预设：${saved.name ?? name}`);
    } catch (error) {
      setPresetFormError(
        extractErrorMessage(error, "保存队伍预设失败，请稍后重试"),
      );
    }
  };

  const handleLoadPreset = (payload: unknown, name?: string) => {
    const unwrapped = unwrapRawState(payload);
    if (unwrapped === undefined || unwrapped === null) {
      notify("error", "预设缺少状态载荷，无法加载");
      return;
    }
    const json =
      typeof unwrapped === "string" ? unwrapped : JSON.stringify(unwrapped);
    const result = importStateJson(json);
    if (!result.ok) {
      notify("error", `加载预设失败：${result.error}`);
      return;
    }
    notify("success", `已加载队伍预设：${name ?? "未命名预设"}`);
    closeDialog();
  };

  const handleDeletePreset = async (id: string, name?: string) => {
    try {
      await deletePresetMutation.mutateAsync(id);
      notify("success", `已删除队伍预设：${name ?? id}`);
    } catch (error) {
      notify(
        "error",
        extractErrorMessage(error, "删除队伍预设失败，请稍后重试"),
      );
    }
  };

  const handleSaveRotation = async () => {
    const title = rotationTitle.trim();
    if (!title) {
      setRotationFormError("请填写排轴标题");
      return;
    }
    setRotationFormError(null);
    try {
      const statePayload = JSON.parse(exportStateJson()) as unknown;
      const saved = await saveRotationMutation.mutateAsync({
        title,
        ...(rotationPresetId ? { presetId: rotationPresetId } : {}),
        payload: toJsonNode(statePayload),
      });
      setRotationTitle("");
      notify("success", `已保存排轴记录：${saved.title ?? title}`);
    } catch (error) {
      setRotationFormError(
        extractErrorMessage(error, "保存排轴记录失败，请稍后重试"),
      );
    }
  };

  const handleLoadRotation = (payload: unknown, title?: string) => {
    const unwrapped = unwrapRawState(payload);
    if (unwrapped === undefined || unwrapped === null) {
      notify("error", "排轴记录缺少状态载荷，无法加载");
      return;
    }
    const json =
      typeof unwrapped === "string" ? unwrapped : JSON.stringify(unwrapped);
    const result = importStateJson(json);
    if (!result.ok) {
      notify("error", `加载排轴失败：${result.error}`);
      return;
    }
    notify("success", `已加载排轴记录：${title ?? "未命名排轴"}`);
    closeDialog();
  };

  const handleDeleteRotation = async (id: string, title?: string) => {
    try {
      await deleteRotationMutation.mutateAsync(id);
      notify("success", `已删除排轴记录：${title ?? id}`);
    } catch (error) {
      notify(
        "error",
        extractErrorMessage(error, "删除排轴记录失败，请稍后重试"),
      );
    }
  };

  const handleCreateShare = async () => {
    setShareError(null);
    setCopied(false);
    try {
      const statePayload = JSON.parse(exportStateJson()) as unknown;
      const share = await createShareMutation.mutateAsync({
        payload: toJsonNode(statePayload),
      });
      setShareResult(share);
      const code = share.code ?? "";
      const url = `${window.location.origin}${
        window.location.pathname
      }?share=${encodeURIComponent(code)}`;
      setShareLink(url);
      if (code) {
        queryClient.setQueryData(queryKeys.share(code), share);
      }
      try {
        if (navigator.clipboard?.writeText) {
          await navigator.clipboard.writeText(url);
          setCopied(true);
        }
      } catch {
        setCopied(false);
      }
      notify("success", `已创建分享短链：${code || "未知短码"}`);
    } catch (error) {
      setShareError(
        extractErrorMessage(error, "创建分享短链失败，请稍后重试"),
      );
    }
  };

  const handleCopyShareLink = async () => {
    if (!shareLink) {
      return;
    }
    try {
      await navigator.clipboard.writeText(shareLink);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  };

  const handleLoadShareCode = async () => {
    const code = shareCodeInput.trim();
    if (!code) {
      setShareError("请输入分享短码");
      return;
    }
    setLoadingShare(true);
    setShareError(null);
    const result = await loadShareCode(code);
    setLoadingShare(false);
    props.onShareLoaded?.(result);
    if (!result.ok) {
      setShareError(result.error);
      return;
    }
    notify("success", `已加载分享短码：${result.code}`);
    closeDialog();
  };

  const handleExportJson = () => {
    const json = exportStateJson();
    const fileName = buildTimestampedFileName(
      "hbr-planner",
      mode,
      turns.length,
      "json",
    );
    const blob = new Blob([json], { type: "application/json;charset=utf-8" });
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = fileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
    notify("success", `已导出本地 JSON：${fileName}`);
  };

  const handleImportJson = (raw: string) => {
    const text = raw.trim();
    if (!text) {
      setImportError("请选择 JSON 文件或粘贴 JSON 文本");
      return;
    }
    let parsed: unknown;
    try {
      parsed = JSON.parse(text);
    } catch {
      setImportError("JSON 格式无效，请检查括号与引号");
      return;
    }
    const normalized = unwrapRawState(parsed);
    const result = importStateJson(JSON.stringify(normalized));
    if (!result.ok) {
      setImportError(`状态校验失败：${result.error}`);
      return;
    }
    setImportError(null);
    setImportText("");
    notify("success", "本地 JSON 导入成功");
    closeDialog();
  };

  const handleFileChange = (file: File | undefined) => {
    if (!file) {
      return;
    }
    if (!file.name.toLowerCase().endsWith(".json")) {
      setImportError("仅支持导入 .json 文件");
      return;
    }
    const reader = new FileReader();
    reader.onload = () => {
      const content = typeof reader.result === "string" ? reader.result : "";
      setImportText(content);
      setImportError(null);
    };
    reader.onerror = () => {
      setImportError("读取文件失败，请重试");
    };
    reader.readAsText(file, "utf-8");
  };

  const presets = presetsQuery.data ?? [];
  const rotations = rotationsQuery.data ?? [];

  return (
    <section className={cn("space-y-2", props.className)}>
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1.5">
        <div
          className="flex flex-wrap items-center gap-1.5"
          role="group"
          aria-label="云端存储与分享"
        >
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => openDialog("preset")}
          >
            <Save className="h-3.5 w-3.5" aria-hidden="true" />
            队伍预设
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => openDialog("rotation")}
          >
            <CloudUpload className="h-3.5 w-3.5" aria-hidden="true" />
            排轴记录
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => openDialog("share")}
          >
            <Link2 className="h-3.5 w-3.5" aria-hidden="true" />
            分享短链
          </Button>
        </div>
        <span
          className="hidden h-5 w-px bg-border sm:block dark:bg-[var(--border-glass)]"
          aria-hidden="true"
        />
        <div
          className="flex flex-wrap items-center gap-1.5"
          role="group"
          aria-label="本地 JSON 文件"
        >
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={handleExportJson}
          >
            <Download className="h-3.5 w-3.5" aria-hidden="true" />
            导出 JSON
          </Button>
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={() => openDialog("import")}
          >
            <Upload className="h-3.5 w-3.5" aria-hidden="true" />
            导入 JSON
          </Button>
        </div>
      </div>

      {feedback && (
        <div
          className={cn(
            "flex items-center justify-between gap-2 rounded-lg border px-3 py-1.5 text-xs shadow-sm",
            feedback.tone === "success"
              ? "border-emerald-200 bg-emerald-50 text-emerald-900 dark:border-emerald-400/30 dark:bg-emerald-400/10 dark:text-emerald-200"
              : "border-rose-200 bg-rose-50 text-rose-900 dark:border-rose-400/30 dark:bg-rose-400/10 dark:text-rose-200",
          )}
          role={feedback.tone === "error" ? "alert" : "status"}
        >
          <span className="flex items-center gap-1.5">
            {feedback.tone === "success" ? (
              <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
            ) : (
              <X className="h-3.5 w-3.5" aria-hidden="true" />
            )}
            {feedback.message}
          </span>
          <button
            type="button"
            aria-label="关闭提示"
            className="cursor-pointer rounded-md p-1 transition-colors duration-150 hover:bg-black/5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring dark:hover:bg-white/10"
            onClick={() => setFeedback(null)}
          >
            <X className="h-3.5 w-3.5" aria-hidden="true" />
          </button>
        </div>
      )}

      <Dialog
        open={activeDialog === "preset"}
        onOpenChange={(open) => {
          if (!open) {
            closeDialog();
          }
        }}
      >
        <DialogContent className="max-w-xl">
          <DialogHeader>
            <DialogTitle>队伍预设</DialogTitle>
            <DialogDescription>
              将当前队伍配装与规划状态保存到 SQLite，或加载已有预设覆盖当前配置。
            </DialogDescription>
          </DialogHeader>
          <div className="mt-4 space-y-3">
            <div className="space-y-1.5">
              <Label htmlFor="preset-name">保存当前配置为预设</Label>
              <div className="flex gap-2">
                <Input
                  id="preset-name"
                  value={presetName}
                  placeholder="输入预设名称（必填）"
                  onChange={(event) => setPresetName(event.target.value)}
                />
                <Button
                  type="button"
                  onClick={() => void handleSavePreset()}
                  disabled={savePresetMutation.isPending}
                >
                  {savePresetMutation.isPending && (
                    <Loader2
                      className="h-3.5 w-3.5 animate-spin"
                      aria-hidden="true"
                    />
                  )}
                  保存
                </Button>
              </div>
              {presetFormError && (
                <p className="text-xs text-destructive">{presetFormError}</p>
              )}
            </div>

            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-muted-foreground">
                  已保存预设（{presets.length}）
                </span>
                {presetsQuery.isFetching && (
                  <span className="text-[11px] text-muted-foreground">
                    刷新中…
                  </span>
                )}
              </div>
              {presetsQuery.isError && (
                <p className="text-xs text-destructive">
                  读取预设失败：
                  {extractErrorMessage(presetsQuery.error, "请稍后重试")}
                </p>
              )}
              {!presetsQuery.isLoading && presets.length === 0 && (
                <p className="rounded-md border border-dashed border-border px-3 py-4 text-center text-xs text-muted-foreground">
                  暂无已保存预设
                </p>
              )}
              <ul className="max-h-64 space-y-2 overflow-y-auto">
                {presets.map((preset) => (
                  <li
                    key={preset.id}
                    className="flex items-center justify-between gap-2 rounded-md border border-border px-3 py-2"
                  >
                    <div className="min-w-0">
                      <div className="truncate text-sm font-medium">
                        {preset.name ?? "未命名预设"}
                      </div>
                      <div className="text-[11px] text-muted-foreground">
                        更新时间：{preset.updatedAt ?? "—"}
                      </div>
                    </div>
                    <div className="flex shrink-0 items-center gap-1">
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        onClick={() =>
                          handleLoadPreset(
                            fromJsonNode(preset.payload),
                            preset.name,
                          )
                        }
                      >
                        加载
                      </Button>
                      <Button
                        type="button"
                        size="sm"
                        variant="ghost"
                        className="text-destructive"
                        disabled={deletePresetMutation.isPending}
                        onClick={() =>
                          preset.id &&
                          void handleDeletePreset(preset.id, preset.name)
                        }
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        删除
                      </Button>
                    </div>
                  </li>
                ))}
              </ul>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      <Dialog
        open={activeDialog === "rotation"}
        onOpenChange={(open) => {
          if (!open) {
            closeDialog();
          }
        }}
      >
        <DialogContent className="max-w-xl">
          <DialogHeader>
            <DialogTitle>排轴记录</DialogTitle>
            <DialogDescription>
              保存当前排轴配置并可选关联队伍预设，便于后续加载、分享与复用。
            </DialogDescription>
          </DialogHeader>
          <div className="mt-4 space-y-3">
            <div className="grid gap-2 sm:grid-cols-[1fr_180px_auto] sm:items-end">
              <div className="space-y-1.5">
                <Label htmlFor="rotation-title">排轴标题（必填）</Label>
                <Input
                  id="rotation-title"
                  value={rotationTitle}
                  placeholder="例如：T10 破盾核爆轴"
                  onChange={(event) => setRotationTitle(event.target.value)}
                />
              </div>
              <div className="space-y-1.5">
                <Label htmlFor="rotation-preset">关联预设 ID（可选）</Label>
                <Select
                  id="rotation-preset"
                  value={rotationPresetId}
                  onChange={(event) => setRotationPresetId(event.target.value)}
                >
                  <option value="">不关联</option>
                  {presets.map((preset) => (
                    <option key={preset.id} value={preset.id}>
                      {preset.name ?? preset.id}
                    </option>
                  ))}
                </Select>
              </div>
              <Button
                type="button"
                onClick={() => void handleSaveRotation()}
                disabled={saveRotationMutation.isPending}
              >
                {saveRotationMutation.isPending && (
                  <Loader2
                    className="h-3.5 w-3.5 animate-spin"
                    aria-hidden="true"
                  />
                )}
                保存
              </Button>
            </div>
            {rotationFormError && (
              <p className="text-xs text-destructive">{rotationFormError}</p>
            )}

            <div className="space-y-1.5">
              <span className="text-xs font-medium text-muted-foreground">
                已保存排轴（{rotations.length}）
              </span>
              {rotationsQuery.isError && (
                <p className="text-xs text-destructive">
                  读取排轴失败：
                  {extractErrorMessage(rotationsQuery.error, "请稍后重试")}
                </p>
              )}
              {!rotationsQuery.isLoading && rotations.length === 0 && (
                <p className="rounded-md border border-dashed border-border px-3 py-4 text-center text-xs text-muted-foreground">
                  暂无已保存排轴记录
                </p>
              )}
              <ul className="max-h-64 space-y-2 overflow-y-auto">
                {rotations.map((rotation) => (
                  <li
                    key={rotation.id}
                    className="flex items-center justify-between gap-2 rounded-md border border-border px-3 py-2"
                  >
                    <div className="min-w-0">
                      <div className="truncate text-sm font-medium">
                        {rotation.title ?? "未命名排轴"}
                      </div>
                      <div className="text-[11px] text-muted-foreground">
                        更新时间：{rotation.updatedAt ?? "—"} · 关联预设：
                        {rotation.presetId ?? "—"}
                      </div>
                    </div>
                    <div className="flex shrink-0 items-center gap-1">
                      <Button
                        type="button"
                        size="sm"
                        variant="outline"
                        onClick={() =>
                          handleLoadRotation(
                            fromJsonNode(rotation.payload),
                            rotation.title,
                          )
                        }
                      >
                        加载
                      </Button>
                      <Button
                        type="button"
                        size="sm"
                        variant="ghost"
                        className="text-destructive"
                        disabled={deleteRotationMutation.isPending}
                        onClick={() =>
                          rotation.id &&
                          void handleDeleteRotation(rotation.id, rotation.title)
                        }
                      >
                        <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        删除
                      </Button>
                    </div>
                  </li>
                ))}
              </ul>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      <Dialog
        open={activeDialog === "share"}
        onOpenChange={(open) => {
          if (!open) {
            closeDialog();
          }
        }}
      >
        <DialogContent className="max-w-xl">
          <DialogHeader>
            <DialogTitle>分享短链</DialogTitle>
            <DialogDescription>
              将当前规划状态生成分享短码，并自动尝试复制完整短链。
            </DialogDescription>
          </DialogHeader>
          <div className="mt-4 space-y-3">
            <Button
              type="button"
              onClick={() => void handleCreateShare()}
              disabled={createShareMutation.isPending}
            >
              {createShareMutation.isPending ? (
                <Loader2
                  className="h-4 w-4 animate-spin"
                  aria-hidden="true"
                />
              ) : (
                <Link2 className="h-4 w-4" aria-hidden="true" />
              )}
              创建分享短链
            </Button>
            {shareError && (
              <p className="text-xs text-destructive">{shareError}</p>
            )}
            {shareResult && (
              <div className="space-y-2 rounded-md border border-border bg-muted/20 p-3">
                <div className="flex flex-wrap items-center gap-2">
                  <Badge variant="outline" className="font-mono">
                    短码：{shareResult.code ?? "—"}
                  </Badge>
                  <Badge variant="outline">
                    有效期至：{shareResult.expiresAt ?? "长期有效"}
                  </Badge>
                  {copied && <Badge variant="success">已自动复制</Badge>}
                </div>
                <div className="space-y-1">
                  <Label htmlFor="share-link">分享链接</Label>
                  <div className="flex gap-2">
                    <Input
                      id="share-link"
                      readOnly
                      value={shareLink}
                      onFocus={(event) => event.currentTarget.select()}
                    />
                    <Button
                      type="button"
                      variant="outline"
                      onClick={() => void handleCopyShareLink()}
                    >
                      复制
                    </Button>
                  </div>
                  {!copied && (
                    <p className="text-[11px] text-muted-foreground">
                      自动复制不可用时，请选中上方只读输入框手动复制。
                    </p>
                  )}
                </div>
              </div>
            )}
            <div className="space-y-1.5 border-t border-border pt-3">
              <Label htmlFor="share-code-input">通过短码加载</Label>
              <div className="flex gap-2">
                <Input
                  id="share-code-input"
                  value={shareCodeInput}
                  placeholder="输入 8 位分享短码"
                  onChange={(event) => setShareCodeInput(event.target.value)}
                />
                <Button
                  type="button"
                  variant="outline"
                  onClick={() => void handleLoadShareCode()}
                  disabled={loadingShare}
                >
                  {loadingShare && (
                    <Loader2
                      className="h-3.5 w-3.5 animate-spin"
                      aria-hidden="true"
                    />
                  )}
                  加载
                </Button>
              </div>
            </div>
          </div>
        </DialogContent>
      </Dialog>

      <Dialog
        open={activeDialog === "import"}
        onOpenChange={(open) => {
          if (!open) {
            closeDialog();
          }
        }}
      >
        <DialogContent className="max-w-xl">
          <DialogHeader>
            <DialogTitle>导入本地 JSON</DialogTitle>
            <DialogDescription>
              选择本地 .json 文件或直接粘贴 JSON 文本，校验通过后覆盖当前规划状态。
            </DialogDescription>
          </DialogHeader>
          <div className="mt-4 space-y-3">
            <div className="flex items-center gap-2">
              <input
                ref={fileInputRef}
                type="file"
                accept=".json,application/json"
                className="hidden"
                onChange={(event) => {
                  handleFileChange(event.target.files?.[0]);
                  event.target.value = "";
                }}
              />
              <Button
                type="button"
                variant="outline"
                onClick={() => fileInputRef.current?.click()}
              >
                <FileJson className="h-4 w-4" aria-hidden="true" />
                选择 .json 文件
              </Button>
            </div>
            <div className="space-y-1.5">
              <Label htmlFor="import-json">JSON 文本</Label>
              <Textarea
                id="import-json"
                value={importText}
                className="min-h-[180px] font-mono text-xs"
                placeholder='{"version":2,"party":[...], ...}'
                onChange={(event) => {
                  setImportText(event.target.value);
                  setImportError(null);
                }}
              />
            </div>
            {importError && (
              <p className="text-xs text-destructive">{importError}</p>
            )}
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={closeDialog}>
              取消
            </Button>
            <Button
              type="button"
              onClick={() => handleImportJson(importText)}
            >
              校验并导入
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </section>
  );
}
