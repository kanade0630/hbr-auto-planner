package com.hbr.planner.core.hit;

/**
 * Target pool a single hit was resolved against.
 */
public enum HitTarget {
    /** The enemy still had DP left when the hit landed. */
    DP,
    /** The enemy DP pool was already depleted when the hit landed. */
    HP
}
