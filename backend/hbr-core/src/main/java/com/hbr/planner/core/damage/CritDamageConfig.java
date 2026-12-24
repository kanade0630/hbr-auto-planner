package com.hbr.planner.core.damage;

/**
 * Structured critical damage zone.
 *
 * <p>Keeping the base {@code 100%} and the crit bonus {@code 50%} out of the free-form extra entries
 * guarantees that turning the crit toggle off also removes the crit damage.
 *
 * @param critDmgBase  base critical damage in percent
 * @param critDmgBonus additional critical damage in percent applied on a crit
 * @param extraCritDmg sum of user supplied extra critical damage entries in percent
 */
public record CritDamageConfig(double critDmgBase, double critDmgBonus, double extraCritDmg) {

    /** Default configuration: 100% base plus 50% on a crit. */
    public static final CritDamageConfig DEFAULT = new CritDamageConfig(100.0, 50.0, 0.0);

    public CritDamageConfig {
        DamageValidation.requireFinite(critDmgBase, "critDmgBase");
        DamageValidation.requireFinite(critDmgBonus, "critDmgBonus");
        DamageValidation.requireFinite(extraCritDmg, "extraCritDmg");
    }

    /**
     * Standard configuration with the default base and crit bonus plus extra entries.
     *
     * @throws IllegalArgumentException if {@code extraCritDmg} is not finite
     */
    public static CritDamageConfig standard(double extraCritDmg) {
        return new CritDamageConfig(100.0, 50.0, extraCritDmg);
    }
}
