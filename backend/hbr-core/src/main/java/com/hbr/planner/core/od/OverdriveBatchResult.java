package com.hbr.planner.core.od;

import java.util.List;

/**
 * Aggregated output of a multi-row OverDrive calculation.
 *
 * @param rows                      per-row results, in input order
 * @param totalFixedOdPartPercent   sum of the fixed charge terms
 * @param totalHitOdPartPercent     sum of the hit charge terms
 * @param totalOdPercent            sum of the total OD gains
 * @param totalOdFraction           total OD gain as a fraction of a full gauge
 * @param totalEquivalentHits       total OD gain expressed in hits
 */
public record OverdriveBatchResult(
        List<OverdriveActionResult> rows,
        double totalFixedOdPartPercent,
        double totalHitOdPartPercent,
        double totalOdPercent,
        double totalOdFraction,
        double totalEquivalentHits) {

    public OverdriveBatchResult {
        rows = OdValidation.copyOfNonNull("rows", rows);
    }
}
