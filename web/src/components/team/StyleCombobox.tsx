import { ChevronDown, Search, X } from "lucide-react";
import { useMemo, useState } from "react";

import type { CatalogIndexItem } from "@/api/client";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { cn } from "@/lib/utils";

import {
  findStyleItem,
  getStyleDisplayName,
  getStyleName,
  parsePositiveIntegerId,
} from "./types";

const MAX_VISIBLE_STYLES = 80;

export type StyleComboboxProps = {
  styles: CatalogIndexItem[];
  value: number | undefined;
  onChange: (styleId: number | undefined) => void;
  disabled?: boolean;
  className?: string;
};

export function StyleCombobox({
  styles,
  value,
  onChange,
  disabled = false,
  className,
}: StyleComboboxProps) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const effectiveValue =
    value !== undefined && value > 0 ? value : undefined;

  const selectedItem = useMemo(
    () => findStyleItem(styles, effectiveValue),
    [styles, effectiveValue],
  );
  const selectedName = getStyleDisplayName(selectedItem, effectiveValue);

  const filteredStyles = useMemo(() => {
    const keyword = query.trim().toLowerCase();
    if (!keyword) {
      return styles;
    }
    return styles.filter((item) => {
      const searchableValues = [
        item.nameZh,
        item.nameJa,
        item.label,
        item.id,
        item.category,
      ];
      return searchableValues.some(
        (field) =>
          typeof field === "string" &&
          field.toLowerCase().includes(keyword),
      );
    });
  }, [query, styles]);

  const visibleStyles = filteredStyles.slice(0, MAX_VISIBLE_STYLES);
  const hiddenCount = Math.max(0, filteredStyles.length - visibleStyles.length);

  const handleSelect = (styleId: number | undefined) => {
    onChange(styleId);
    setOpen(false);
    setQuery("");
  };

  return (
    <div className={cn("space-y-2", className)}>
      <div className="flex gap-2">
        <Button
          type="button"
          variant="outline"
          className="h-auto min-h-10 flex-1 justify-between px-3 py-2 text-left"
          aria-haspopup="dialog"
          aria-expanded={open}
          disabled={disabled}
          onClick={() => setOpen(true)}
        >
          <span className="min-w-0">
            <span
              className={cn(
                "block truncate",
                effectiveValue === undefined && "text-muted-foreground",
              )}
            >
              {selectedName}
            </span>
            {effectiveValue !== undefined && (
              <span className="mt-0.5 block truncate text-xs font-normal text-muted-foreground">
                ID {effectiveValue}
                {selectedItem?.category ? ` · ${selectedItem.category}` : ""}
              </span>
            )}
          </span>
          <ChevronDown className="h-4 w-4 shrink-0 text-muted-foreground" />
        </Button>
        {effectiveValue !== undefined && (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            aria-label="清空风格选择"
            title="清空风格选择"
            disabled={disabled}
            onClick={() => onChange(undefined)}
          >
            <X aria-hidden="true" />
          </Button>
        )}
      </div>

      <Dialog open={open} onOpenChange={setOpen}>
        <DialogContent className="max-w-2xl">
          <DialogHeader>
            <DialogTitle>选择风格</DialogTitle>
            <DialogDescription>
              按中文名、日文名、标签或 ID 检索风格目录。
            </DialogDescription>
          </DialogHeader>

          <div className="mt-4 space-y-3">
            <div className="relative">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
                aria-hidden="true"
              />
              <Label htmlFor="style-combobox-search" className="sr-only">
                搜索风格
              </Label>
              <Input
                id="style-combobox-search"
                data-dialog-autofocus="true"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="输入风格名称或 ID"
                className="pl-9"
                autoComplete="off"
              />
            </div>

            <div className="flex items-center justify-between gap-3 text-xs text-muted-foreground">
              <span>共 {filteredStyles.length} 条匹配</span>
              {hiddenCount > 0 && (
                <span>当前显示前 {MAX_VISIBLE_STYLES} 条，请输入更精确关键词</span>
              )}
            </div>

            <div
              role="listbox"
              aria-label="风格列表"
              className="max-h-[52vh] space-y-1 overflow-y-auto rounded-lg border border-border p-1"
            >
              {visibleStyles.length === 0 ? (
                <p className="px-3 py-8 text-center text-sm text-muted-foreground">
                  没有找到匹配的风格，请调整关键词。
                </p>
              ) : (
                visibleStyles.map((item, index) => {
                  const styleId = parsePositiveIntegerId(item.id);
                  const name = getStyleName(item);
                  const isSelected =
                    styleId !== undefined && styleId === effectiveValue;
                  const isDisabled = styleId === undefined;

                  return (
                    <button
                      key={`${item.id ?? "style"}-${index}`}
                      type="button"
                      role="option"
                      aria-selected={isSelected}
                      disabled={isDisabled}
                      onClick={() => handleSelect(styleId)}
                      className={cn(
                        "flex w-full flex-col gap-1 rounded-md px-3 py-2 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-not-allowed disabled:opacity-50",
                        isSelected
                          ? "bg-accent text-accent-foreground"
                          : "hover:bg-accent/60",
                      )}
                    >
                      <span className="flex flex-wrap items-center gap-2">
                        <span className="font-medium">
                          {name || "未命名风格"}
                        </span>
                        {isSelected && (
                          <Badge variant="default">当前</Badge>
                        )}
                        {item.category && (
                          <Badge variant="outline">{item.category}</Badge>
                        )}
                        <Badge variant="secondary">
                          {styleId !== undefined
                            ? `ID ${styleId}`
                            : `ID ${item.id ?? "—"}`}
                        </Badge>
                      </span>
                      <span className="flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-muted-foreground">
                        {item.nameZh && <span>中文：{item.nameZh}</span>}
                        {item.nameJa && <span>日文：{item.nameJa}</span>}
                        {item.label && <span>标签：{item.label}</span>}
                      </span>
                    </button>
                  );
                })
              )}
            </div>

            <div className="flex justify-end">
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => handleSelect(undefined)}
              >
                清空选择
              </Button>
            </div>
          </div>
        </DialogContent>
      </Dialog>
    </div>
  );
}
