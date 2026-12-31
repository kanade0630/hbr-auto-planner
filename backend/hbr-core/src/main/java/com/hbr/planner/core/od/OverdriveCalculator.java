package com.hbr.planner.core.od;

import com.hbr.planner.core.BattleMath;
import com.hbr.planner.model.BattleMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure OverDrive (OD) kernel: single-action OD production, multi-row aggregation, per-turn gauge
 * evolution and gauge unit conversion.
 *
 * <p>Only the Copy-OD formula is implemented; the legacy {@code Ori.xlsx} variant is intentionally
 * discarded.
 */
public final class OverdriveCalculator {

    /** Earring coefficient floor applied to the first hit, in percent points. */
    private static final double EARRING_FLOOR_PERCENT = 5.0;

    /** Hit count at which the earring coefficient reaches the full configured value. */
    private static final int EARRING_FULL_HIT_COUNT = 10;

    /** Per-hit base OD charge, in percent points. */
    private static final double BASE_HIT_OD_PERCENT = 2.5;

    /** Hit count equivalent to a full gauge when converting an OD fraction into hits. */
    private static final double HITS_PER_FULL_GAUGE = 40.0;

    private static final double PERCENT_PER_OD_FRACTION = 100.0;

    private static final int CONVERSION_SCALE = 6;

    /** Label fragment marking a turn that already sits inside an OD window. */
    private static final String IN_OD_TURN_MARKER = "OD内";

    private OverdriveCalculator() {
    }

    /**
     * Interpolated OD earring bonus {@code e}, in percent points.
     *
     * <p>The bonus starts at {@code 5%} for a single hit, grows linearly and reaches the full
     * {@code earringPercent} at 10 hits. It is {@code 0} when the skill has no original hit or when no
     * earring is equipped.
     *
     * @throws IllegalArgumentException if {@code origHit < 0} or {@code earringPercent} is negative / non-finite
     */
    public static double earringBonusPercent(int origHit, double earringPercent) {
        OdValidation.requireNonNegative("origHit", origHit);
        OdValidation.requireNonNegativeFinite("earringPercent", earringPercent);
        if (origHit == 0 || earringPercent == 0.0) {
            return 0.0;
        }
        if (origHit > EARRING_FULL_HIT_COUNT - 1) {
            return earringPercent;
        }
        return (origHit - 1) / 9.0 * (earringPercent - EARRING_FLOOR_PERCENT) + EARRING_FLOOR_PERCENT;
    }

    /**
     * Computes the OD production of a single action.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static OverdriveActionResult calculate(OverdriveActionInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        // OD 计算含 BigDecimal 舍入且纯函数、结果不可变：用线程局部 32 槽环形缓存复用重复参数结果，消除热路径 BigDecimal/String 分配。
        OverdriveActionResult[] cachedResults = OD_CACHE_RESULTS.get();
        OverdriveActionInput[] cachedInputs = OD_CACHE_INPUTS.get();
        int mask = OD_CACHE_SIZE - 1;
        for (int i = 0; i < OD_CACHE_SIZE; i++) {
            OverdriveActionInput key = cachedInputs[i];
            if (key != null
                    && key.origHit() == input.origHit()
                    && key.addHit() == input.addHit()
                    && key.fixedOdPercent() == input.fixedOdPercent()
                    && key.targets() == input.targets()
                    && key.earringPercent() == input.earringPercent()
                    && key.odRatePercent() == input.odRatePercent()
                    && key.odRisePercent() == input.odRisePercent()
                    && key.extraOdRisePercent() == input.extraOdRisePercent()
                    && key.resist() == input.resist()) {
                return cachedResults[i];
            }
        }
        OverdriveActionResult computed = computeUncached(input);
        int slot = OD_CACHE_CURSOR.get() & mask;
        OD_CACHE_CURSOR.set(slot + 1);
        cachedInputs[slot] = input;
        cachedResults[slot] = computed;
        return computed;
    }

    private static final int OD_CACHE_SIZE = 32;
    private static final ThreadLocal<OverdriveActionInput[]> OD_CACHE_INPUTS =
            ThreadLocal.withInitial(() -> new OverdriveActionInput[OD_CACHE_SIZE]);
    private static final ThreadLocal<OverdriveActionResult[]> OD_CACHE_RESULTS =
            ThreadLocal.withInitial(() -> new OverdriveActionResult[OD_CACHE_SIZE]);
    private static final ThreadLocal<Integer> OD_CACHE_CURSOR = ThreadLocal.withInitial(() -> 0);

    private static OverdriveActionResult computeUncached(OverdriveActionInput input) {
        double earringBonus = earringBonusPercent(input.origHit(), input.earringPercent());
        double odRiseMultiplier = 1.0
                + earringBonus / PERCENT_PER_OD_FRACTION
                + (input.odRisePercent() + input.extraOdRisePercent()) / PERCENT_PER_OD_FRACTION;
        double fixedOdPart = BattleMath.round2(input.fixedOdPercent() * odRiseMultiplier);
        double j25 = BattleMath.floor2(odRiseMultiplier * BASE_HIT_OD_PERCENT);
        double singleHitOd = BattleMath.floor2(j25 * (input.odRatePercent() / PERCENT_PER_OD_FRACTION));
        double hitOdPart = input.resist()
                ? 0.0
                : (input.origHit() + input.addHit()) * singleHitOd * input.targets();
        double totalOdPercent = fixedOdPart + hitOdPart;
        double odFraction = totalOdPercent / PERCENT_PER_OD_FRACTION;
        double equivalentHits = odFraction * HITS_PER_FULL_GAUGE;
        return new OverdriveActionResult(
                earringBonus,
                odRiseMultiplier,
                fixedOdPart,
                j25,
                singleHitOd,
                hitOdPart,
                totalOdPercent,
                odFraction,
                equivalentHits);
    }

    /**
     * Computes the OD production of several rows sharing the same global attributes.
     *
     * @throws IllegalArgumentException if any argument is {@code null}, if {@code rows} contains
     *                                  {@code null} elements, or if a row fails validation
     */
    public static OverdriveBatchResult calculateBatch(OverdriveSharedInput shared, List<OverdriveRowInput> rows) {
        if (shared == null) {
            throw new IllegalArgumentException("shared must not be null");
        }
        if (rows == null) {
            throw new IllegalArgumentException("rows must not be null");
        }
        List<OverdriveActionResult> results = new ArrayList<>(rows.size());
        double totalFixedOdPart = 0.0;
        double totalHitOdPart = 0.0;
        double totalOdPercent = 0.0;
        for (int index = 0; index < rows.size(); index++) {
            OverdriveRowInput row = rows.get(index);
            if (row == null) {
                throw new IllegalArgumentException("rows[" + index + "] must not be null");
            }
            OverdriveActionResult result = calculate(new OverdriveActionInput(
                    row.origHit(),
                    row.addHit(),
                    row.fixedOdPercent(),
                    shared.targets(),
                    row.earringPercent(),
                    shared.odRatePercent(),
                    shared.odRisePercent(),
                    row.extraOdRisePercent(),
                    row.resist()));
            results.add(result);
            totalFixedOdPart += result.fixedOdPartPercent();
            totalHitOdPart += result.hitOdPartPercent();
            totalOdPercent += result.totalOdPercent();
        }
        double totalOdFraction = totalOdPercent / PERCENT_PER_OD_FRACTION;
        return new OverdriveBatchResult(
                results,
                totalFixedOdPart,
                totalHitOdPart,
                totalOdPercent,
                totalOdFraction,
                totalOdFraction * HITS_PER_FULL_GAUGE);
    }

    /**
     * Parses the OD activation level and the in-OD marker out of a round label.
     *
     * <p>Levels are scanned in descending priority ({@code OD5} down to {@code OD1}); a blank label
     * yields {@link OdTurnLabel#OdTurnLabel(int, boolean)} with level {@code 0}.
     *
     * <p>The {@code OD} marker itself is matched case-insensitively, while the {@code OD内} marker keeps
     * its exact casing.
     *
     * @throws IllegalArgumentException if the label activates an OD level above the limit of
     *                                  {@code battleMode}, or if {@code battleMode} is {@code null}
     */
    public static OdTurnLabel parseTurnLabel(String roundLabel, BattleMode battleMode) {
        if (battleMode == null) {
            throw new IllegalArgumentException("battleMode must not be null");
        }
        if (roundLabel == null || roundLabel.isBlank()) {
            return new OdTurnLabel(0, false);
        }
        boolean inOdTurn = roundLabel.contains(IN_OD_TURN_MARKER);
        String normalized = roundLabel.toUpperCase(Locale.ROOT);
        for (int level = 5; level >= 1; level--) {
            if (normalized.contains("OD" + level)) {
                int maxOdLevel = OdGaugeMode.of(battleMode, OdDisplayUnit.PERCENT).maxOdLevel();
                if (level > maxOdLevel) {
                    throw new IllegalArgumentException(
                            "OD level " + level + " exceeds the limit of " + battleMode + " mode: " + roundLabel);
                }
                return new OdTurnLabel(level, inOdTurn);
            }
        }
        return new OdTurnLabel(0, inOdTurn);
    }

    /**
     * Evolves the OD gauge turn by turn: overflow discard and activation deduction first, then the
     * accumulation of every gain of the turn.
     *
     * @throws IllegalArgumentException if {@code plan} is {@code null} or a turn activates an OD level
     *                                  above {@link OdGaugeMode#maxOdLevel()}
     */
    public static OdGaugeSimulationResult simulateTurnGauge(OdTurnPlanInput plan) {
        if (plan == null) {
            throw new IllegalArgumentException("plan must not be null");
        }
        OdGaugeMode mode = plan.mode();
        List<OdTurnInput> turns = plan.turns();
        List<OdTurnSnapshot> snapshots = new ArrayList<>(turns.size());
        double odAssist = 0.0;
        for (int turnIndex = 0; turnIndex < turns.size(); turnIndex++) {
            OdTurnInput turn = turns.get(turnIndex);
            if (turn.activatedOdLevel() > mode.maxOdLevel()) {
                throw new IllegalArgumentException("turns[" + turnIndex + "].activatedOdLevel "
                        + turn.activatedOdLevel() + " exceeds maxOdLevel " + mode.maxOdLevel()
                        + " of mode " + mode);
            }
            double odCost = 0.0;
            if (!turn.inOdTurn() && turn.activatedOdLevel() > 0) {
                odCost = turn.activatedOdLevel() * mode.costPerLevel();
                odAssist = Math.min(odAssist, mode.maxCap()) - odCost;
            }
            double frontOd = 0.0;
            for (double actionOdGain : turn.actionOdGains()) {
                frontOd += actionOdGain;
            }
            double passiveBonus = turnIndex == 0 ? plan.defaultPassiveOd() : 0.0;
            double turnGain = frontOd + turn.jailOd() + turn.passiveOd() + turn.pursuitOd() + passiveBonus;
            odAssist += turnGain;
            double odCapped = Math.min(odAssist, mode.maxCap());
            snapshots.add(new OdTurnSnapshot(
                    turnIndex,
                    turn.activatedOdLevel(),
                    turn.inOdTurn(),
                    odCost,
                    turnGain,
                    odAssist,
                    odCapped));
        }
        if (snapshots.isEmpty()) {
            return new OdGaugeSimulationResult(mode, snapshots, 0.0, 0.0);
        }
        OdTurnSnapshot last = snapshots.get(snapshots.size() - 1);
        return new OdGaugeSimulationResult(mode, snapshots, last.odAssist(), last.odCapped());
    }

    /**
     * Converts a gauge value between two modes.
     *
     * <p>Same-unit conversions (normal {@code <->} EX) never scale; cross-unit conversions apply
     * {@code to.costPerLevel() / from.costPerLevel()} and round half up to six decimals.
     *
     * @throws IllegalArgumentException if any argument is {@code null} or {@code value} is non-finite
     */
    public static double convertValue(double value, OdGaugeMode from, OdGaugeMode to) {
        if (from == null) {
            throw new IllegalArgumentException("from must not be null");
        }
        if (to == null) {
            throw new IllegalArgumentException("to must not be null");
        }
        OdValidation.requireFinite("value", value);
        if (from.unit() == to.unit()) {
            return value;
        }
        double ratio = to.costPerLevel() / from.costPerLevel();
        return BigDecimal.valueOf(value * ratio)
                .setScale(CONVERSION_SCALE, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * Converts every OD quantity of a plan into the target mode.
     *
     * <p>Only the OD amounts are scaled; OD activation levels are kept as-is and are validated later by
     * {@link #simulateTurnGauge(OdTurnPlanInput)} against the target mode.
     *
     * @throws IllegalArgumentException if any argument is {@code null}
     */
    public static OdTurnPlanInput convertMode(OdTurnPlanInput plan, OdGaugeMode targetMode) {
        if (plan == null) {
            throw new IllegalArgumentException("plan must not be null");
        }
        if (targetMode == null) {
            throw new IllegalArgumentException("targetMode must not be null");
        }
        OdGaugeMode sourceMode = plan.mode();
        double defaultPassiveOd = convertValue(plan.defaultPassiveOd(), sourceMode, targetMode);
        List<OdTurnInput> sourceTurns = plan.turns();
        List<OdTurnInput> convertedTurns = new ArrayList<>(sourceTurns.size());
        for (OdTurnInput turn : sourceTurns) {
            List<Double> sourceGains = turn.actionOdGains();
            List<Double> convertedGains = new ArrayList<>(sourceGains.size());
            for (double gain : sourceGains) {
                convertedGains.add(convertValue(gain, sourceMode, targetMode));
            }
            convertedTurns.add(new OdTurnInput(
                    turn.activatedOdLevel(),
                    turn.inOdTurn(),
                    convertedGains,
                    convertValue(turn.jailOd(), sourceMode, targetMode),
                    convertValue(turn.passiveOd(), sourceMode, targetMode),
                    convertValue(turn.pursuitOd(), sourceMode, targetMode)));
        }
        return new OdTurnPlanInput(targetMode, defaultPassiveOd, convertedTurns);
    }
}
