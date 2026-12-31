package com.hbr.planner.simulator;

/**
 * 概率型 DSL 条件（{@code Random()}）的求值口径。
 *
 * <p>求解器在评估含概率条件时采用固定极值代替真实随机抽样，保证分支裁剪确定可复现。</p>
 */
public enum ProbabilisticMode {

    /** 悲观口径：随机值取 {@code [0, 1)} 内最接近 1 的值，使常规概率阈值条件判定为不触发。 */
    PESSIMISTIC,

    /** 乐观口径：随机值取 {@code 0.0}，使常规概率阈值条件判定为触发。 */
    OPTIMISTIC
}
