import * as React from "react";

import { cn } from "@/lib/utils";

export interface ProgressProps
  extends React.HTMLAttributes<HTMLDivElement> {
  value?: number;
  max?: number;
}

const Progress = React.forwardRef<HTMLDivElement, ProgressProps>(
  ({ value = 0, max = 100, className, ...props }, ref) => {
    const safeMax = Number.isFinite(max) && max > 0 ? max : 100;
    const normalizedValue = Number.isFinite(value) ? value : 0;
    const clampedValue = Math.min(Math.max(normalizedValue, 0), safeMax);
    const percentage = (clampedValue / safeMax) * 100;

    return (
      <div
        ref={ref}
        role="progressbar"
        aria-valuemin={0}
        aria-valuemax={safeMax}
        aria-valuenow={clampedValue}
        className={cn(
          "relative h-2 w-full overflow-hidden rounded-full bg-secondary ring-1 ring-inset ring-border/60 dark:ring-[var(--border-glass)]",
          className,
        )}
        {...props}
      >
        <div
          className="h-full w-full rounded-full bg-primary transition-transform duration-200 ease-out"
          style={{ transform: `translateX(-${100 - percentage}%)` }}
        />
      </div>
    );
  },
);
Progress.displayName = "Progress";

export { Progress };
