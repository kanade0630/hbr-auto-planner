package com.hbr.planner.core.damage;

/**
 * Per-body damage breakdown in multi-body mode.
 *
 * @param atkFactor      attack zone factor
 * @param defFactor      defence zone factor
 * @param weaknessFactor weakness zone factor
 * @param preAttenuation damage before attenuation
 * @param postAttenuation damage after this body's own attenuation
 * @param displayedDamage floored post-attenuation damage
 */
public record BodyDamageResult(
        double atkFactor,
        double defFactor,
        double weaknessFactor,
        double preAttenuation,
        double postAttenuation,
        long displayedDamage) {
}
