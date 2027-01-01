import { X } from "lucide-react";
import * as React from "react";
import { createPortal } from "react-dom";

import { cn } from "@/lib/utils";

type DialogContextValue = {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  titleId: string;
  descriptionId: string;
};

const DialogContext = React.createContext<DialogContextValue | null>(null);

// 维护当前打开对话框栈与原始 body overflow，支持嵌套对话框与 ESC 分层关闭
const openDialogStack: symbol[] = [];
let savedBodyOverflow: string | null = null;

function useDialogContext(): DialogContextValue {
  const context = React.useContext(DialogContext);
  if (!context) {
    throw new Error("Dialog 组件必须在 Dialog 内使用");
  }
  return context;
}

export interface DialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  children: React.ReactNode;
}

function Dialog({ open, onOpenChange, children }: DialogProps) {
  const titleId = React.useId();
  const descriptionId = React.useId();

  return (
    <DialogContext.Provider
      value={{ open, onOpenChange, titleId, descriptionId }}
    >
      {children}
    </DialogContext.Provider>
  );
}

export interface DialogContentProps
  extends React.HTMLAttributes<HTMLDivElement> {
  closeLabel?: string;
  overlayClassName?: string;
}

const DialogContent = React.forwardRef<HTMLDivElement, DialogContentProps>(
  (
    {
      className,
      overlayClassName,
      children,
      closeLabel = "关闭对话框",
      ...props
    },
    ref,
  ) => {
    const { open, onOpenChange, titleId, descriptionId } =
      useDialogContext();
    const panelRef = React.useRef<HTMLDivElement | null>(null);
    // 用 ref 保存最新回调，避免父组件重渲染传入内联函数时重跑副作用导致栈序错乱或焦点跳回
    const onOpenChangeRef = React.useRef(onOpenChange);
    onOpenChangeRef.current = onOpenChange;

    React.useImperativeHandle(ref, () => panelRef.current as HTMLDivElement);

    React.useEffect(() => {
      if (!open) {
        return;
      }
      const dialogId = Symbol("dialog");
      const previousActiveElement =
        document.activeElement instanceof HTMLElement
          ? document.activeElement
          : null;

      openDialogStack.push(dialogId);
      if (openDialogStack.length === 1) {
        savedBodyOverflow = document.body.style.overflow;
        document.body.style.overflow = "hidden";
      }

      const handleKeyDown = (event: KeyboardEvent) => {
        if (
          event.key === "Escape" &&
          openDialogStack[openDialogStack.length - 1] === dialogId
        ) {
          event.preventDefault();
          event.stopPropagation();
          onOpenChangeRef.current(false);
        }
      };

      document.addEventListener("keydown", handleKeyDown);
      const focusTarget =
        panelRef.current?.querySelector<HTMLElement>(
          '[data-dialog-autofocus="true"], button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])',
        ) ?? panelRef.current;
      focusTarget?.focus();

      return () => {
        document.removeEventListener("keydown", handleKeyDown);
        const index = openDialogStack.indexOf(dialogId);
        if (index !== -1) {
          openDialogStack.splice(index, 1);
        }
        if (openDialogStack.length === 0) {
          document.body.style.overflow = savedBodyOverflow ?? "";
          savedBodyOverflow = null;
        }
        previousActiveElement?.focus();
      };
    }, [open]);

    if (!open || typeof document === "undefined") {
      return null;
    }

    return createPortal(
      <div
        className={cn(
          "fixed inset-0 z-50 flex items-center justify-center bg-slate-950/65 p-4 backdrop-blur-[2px]",
          overlayClassName,
        )}
        onMouseDown={(event) => {
          if (event.target === event.currentTarget) {
            onOpenChange(false);
          }
        }}
      >
        <div
          ref={panelRef}
          role="dialog"
          aria-modal="true"
          aria-labelledby={titleId}
          aria-describedby={descriptionId}
          tabIndex={-1}
          className={cn(
            "relative max-h-[90vh] w-full max-w-lg overflow-y-auto rounded-xl border border-border bg-card p-6 text-card-foreground shadow-panel ring-1 ring-inset ring-white/50 transition-[border-color,box-shadow] duration-150 dark:border-[var(--border-glass)] dark:ring-white/[0.04]",
            className,
          )}
          {...props}
        >
          <button
            type="button"
            aria-label={closeLabel}
            className="absolute right-3.5 top-3.5 inline-flex h-8 w-8 cursor-pointer items-center justify-center rounded-md text-muted-foreground transition-[color,background-color] duration-150 hover:bg-accent hover:text-accent-foreground focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:pointer-events-none disabled:opacity-50"
            onClick={() => onOpenChange(false)}
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
          {children}
        </div>
      </div>,
      document.body,
    );
  },
);
DialogContent.displayName = "DialogContent";

const DialogHeader = React.forwardRef<
  HTMLDivElement,
  React.HTMLAttributes<HTMLDivElement>
>(({ className, ...props }, ref) => (
  <div
    ref={ref}
    className={cn("flex flex-col space-y-1.5 pr-8 text-left", className)}
    {...props}
  />
));
DialogHeader.displayName = "DialogHeader";

const DialogFooter = React.forwardRef<
  HTMLDivElement,
  React.HTMLAttributes<HTMLDivElement>
>(({ className, ...props }, ref) => (
  <div
    ref={ref}
    className={cn(
      "mt-6 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end",
      className,
    )}
    {...props}
  />
));
DialogFooter.displayName = "DialogFooter";

const DialogTitle = React.forwardRef<
  HTMLHeadingElement,
  React.HTMLAttributes<HTMLHeadingElement>
>(({ className, ...props }, ref) => {
  const { titleId } = useDialogContext();
  return (
    <h2
      ref={ref}
      id={titleId}
      className={cn("text-lg font-semibold leading-none tracking-tight", className)}
      {...props}
    />
  );
});
DialogTitle.displayName = "DialogTitle";

const DialogDescription = React.forwardRef<
  HTMLParagraphElement,
  React.HTMLAttributes<HTMLParagraphElement>
>(({ className, ...props }, ref) => {
  const { descriptionId } = useDialogContext();
  return (
    <p
      ref={ref}
      id={descriptionId}
      className={cn("text-sm text-muted-foreground", className)}
      {...props}
    />
  );
});
DialogDescription.displayName = "DialogDescription";

export {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
};
