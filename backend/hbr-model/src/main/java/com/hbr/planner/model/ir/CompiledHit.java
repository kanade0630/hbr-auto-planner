package com.hbr.planner.model.ir;

/**
 * 编译后的单次命中。
 *
 * @param id         命中编号
 * @param phase      命中阶段，为 {@code null} 时取 {@link HitPhase#MAIN}
 * @param powerRatio 威力倍率
 */
public record CompiledHit(int id, HitPhase phase, double powerRatio) {

    public CompiledHit {
        phase = phase == null ? HitPhase.MAIN : phase;
    }
}
