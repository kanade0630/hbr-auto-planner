package com.hbr.planner.core.incoming;

/**
 * Defense bias used by an enemy skill when attacking the player side.
 */
public enum DefenseBiasType {

    /** 体偏 (HP bias): {@code (2 * vit + spr) / 3}. */
    HP,

    /** 精偏 (DP bias): {@code (vit + 2 * spr) / 3}. */
    DP;

    /**
     * Computes the weighted defense white value for this bias.
     */
    public double computeBias(double vit, double spr) {
        return switch (this) {
            case HP -> (2.0 * vit + spr) / 3.0;
            case DP -> (vit + 2.0 * spr) / 3.0;
        };
    }
}
