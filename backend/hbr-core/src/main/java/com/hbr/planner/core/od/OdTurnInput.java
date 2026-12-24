package com.hbr.planner.core.od;

import com.hbr.planner.model.BattleMode;
import java.util.List;

/**
 * Per-turn OverDrive input of the gauge evolution engine.
 *
 * @param activatedOdLevel OD level activated on this turn ({@code 0} when no OD is activated)
 * @param inOdTurn         {@code true} when the turn already sits inside an OD window
 * @param actionOdGains    OD gains of the individual actions of the turn
 * @param jailOd           OD gained from the jail (牢) mechanic
 * @param passiveOd        OD gained from passives
 * @param pursuitOd        OD gained from pursuit actions
 */
public record OdTurnInput(
        int activatedOdLevel,
        boolean inOdTurn,
        List<Double> actionOdGains,
        double jailOd,
        double passiveOd,
        double pursuitOd) {

    public OdTurnInput {
        OdValidation.requireNonNegative("activatedOdLevel", activatedOdLevel);
        List<Double> gains = OdValidation.copyOfNonNull("actionOdGains", actionOdGains);
        for (int index = 0; index < gains.size(); index++) {
            OdValidation.requireFinite("actionOdGains[" + index + "]", gains.get(index));
        }
        actionOdGains = gains;
        OdValidation.requireFinite("jailOd", jailOd);
        OdValidation.requireFinite("passiveOd", passiveOd);
        OdValidation.requireFinite("pursuitOd", pursuitOd);
    }

    /**
     * Convenience factory for a turn with a single action gain.
     */
    public static OdTurnInput of(
            int activatedOdLevel,
            boolean inOdTurn,
            double actionOdGain,
            double jailOd,
            double passiveOd,
            double pursuitOd) {
        return new OdTurnInput(activatedOdLevel, inOdTurn, List.of(actionOdGain), jailOd, passiveOd, pursuitOd);
    }

    /**
     * Builds a turn from a round label, resolving the OD level with {@link OverdriveCalculator#parseTurnLabel}.
     *
     * @throws IllegalArgumentException if the label activates an OD level above the mode limit
     */
    public static OdTurnInput fromLabel(
            String roundLabel,
            BattleMode battleMode,
            List<Double> actionOdGains,
            double jailOd,
            double passiveOd,
            double pursuitOd) {
        OdTurnLabel label = OverdriveCalculator.parseTurnLabel(roundLabel, battleMode);
        return new OdTurnInput(label.odLevel(), label.inOdTurn(), actionOdGains, jailOd, passiveOd, pursuitOd);
    }
}
