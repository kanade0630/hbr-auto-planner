package com.hbr.planner.dsl;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 基于类型化战斗状态的无状态、线程安全 DSL 求值器。
 *
 * <p>完整实现全部 56 个内置函数；未知函数或非法实参一律抛 {@link IllegalArgumentException}。
 * {@code CountBC(predicate)} 遍历全部单位并支持任意层级嵌套。
 */
public final class BattleDslEvaluator {

    /** 高阶谓词计数函数名。 */
    private static final String COUNT_BC = "CountBC";

    /** 条件表达式 AST 解析缓存上限，防止动态表达式导致无界增长。 */
    private static final int MAX_PARSE_CACHE_SIZE = 4096;

    /** 线程安全的有界条件表达式 AST 缓存，避免重复词法/语法解析。 */
    private static final ConcurrentHashMap<String, ConditionExpr> PARSE_CACHE = new ConcurrentHashMap<>();

    /**
     * 解析并求值一条条件表达式。
     *
     * @param expression 条件 DSL 源码
     * @param state      战斗状态
     * @return 布尔结果
     */
    public boolean evaluate(String expression, BattleDslState state) {
        ConditionExpr expr = expression == null ? null : PARSE_CACHE.get(expression);
        if (expr == null) {
            expr = ConditionParser.parse(expression);
            if (expression != null && PARSE_CACHE.size() < MAX_PARSE_CACHE_SIZE) {
                PARSE_CACHE.putIfAbsent(expression, expr);
            }
        }
        return evaluate(expr, state);
    }

    /**
     * 求值语法树的布尔语义。
     *
     * @param expr  语法树
     * @param state 战斗状态
     * @return 布尔结果
     */
    public boolean evaluate(ConditionExpr expr, BattleDslState state) {
        BattleContext context = new BattleContext(requireState(state));
        return new ConditionEvaluator(context).evaluate(requireExpr(expr));
    }

    /**
     * 求值语法树的数值语义。
     *
     * @param expr  语法树
     * @param state 战斗状态
     * @return 数值结果
     */
    public double evaluateNumber(ConditionExpr expr, BattleDslState state) {
        return new ConditionEvaluator(new BattleContext(requireState(state))).evaluateNumber(requireExpr(expr));
    }

    /**
     * 校验状态非空。
     */
    private static BattleDslState requireState(BattleDslState state) {
        if (state == null) {
            throw new IllegalArgumentException("state must not be null");
        }
        return state;
    }

    /**
     * 校验语法树非空。
     */
    private static ConditionExpr requireExpr(ConditionExpr expr) {
        if (expr == null) {
            throw new IllegalArgumentException("expr must not be null");
        }
        return expr;
    }

    /**
     * 绑定单个战斗状态的函数解析上下文。
     */
    private static final class BattleContext implements ConditionEvaluationContext {

        private BattleDslState state;
        private ConditionEvaluator sharedEvaluator;

        private BattleContext(BattleDslState state) {
            this.state = state;
        }

        @Override
        public boolean evaluateFunction(String name, List<String> arguments) {
            return resolve(state, name, arguments) != 0.0;
        }

        @Override
        public double evaluateNumericFunction(String name, List<String> arguments) {
            return resolve(state, name, arguments);
        }

        @Override
        public double evaluatePredicateFunction(
                String name, List<ConditionExpr> arguments, ConditionEvaluator evaluator) {
            if (!COUNT_BC.equals(name)) {
                throw new IllegalArgumentException("unsupported predicate function: " + name);
            }
            if (arguments.size() != 1) {
                throw new IllegalArgumentException(
                        "CountBC expects exactly 1 argument but got " + arguments.size());
            }
            ConditionExpr predicate = arguments.get(0);
            // 复用同一上下文与求值器（保存/恢复 state 以支持嵌套 CountBC），避免每单位分配求值器。
            ConditionEvaluator currentEvaluator = sharedEvaluator;
            if (currentEvaluator == null) {
                currentEvaluator = new ConditionEvaluator(this);
                sharedEvaluator = currentEvaluator;
            }
            BattleDslState rootState = state;
            int count = 0;
            for (BattleUnitView unit : rootState.allUnits()) {
                state = rootState.withSubject(unit);
                try {
                    if (currentEvaluator.evaluate(predicate)) {
                        count++;
                    }
                } finally {
                    state = rootState;
                }
            }
            return count;
        }
    }

    /**
     * 统一解析全部内置函数，布尔函数返回 {@code 1.0} / {@code 0.0}。
     */
    private static double resolve(BattleDslState state, String name, List<String> arguments) {
        BattleUnitView subject = state.subject();
        return switch (name) {
            // ---- 0 参布尔函数 ----
            case "IsAttackNormal" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.attackNormal());
            }
            case "IsAttacker" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_ATTACKER));
            }
            case "IsBlaster" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_BLASTER));
            }
            case "IsBreaker" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_BREAKER));
            }
            case "IsBroken" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.broken());
            }
            case "IsBuffer" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_BUFFER));
            }
            case "IsCharging" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.charging());
            }
            case "IsDead" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.dead());
            }
            case "IsDebuffer" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_DEBUFFER));
            }
            case "IsDefender" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_DEFENDER));
            }
            case "IsEnemyCharge" -> {
                requireNoArguments(name, arguments);
                yield bool(state.enemyCharge());
            }
            case "IsFront" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.front());
            }
            case "IsHealer" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.hasRole(BattleUnitView.ROLE_HEALER));
            }
            case "IsHitWeak" -> {
                requireNoArguments(name, arguments);
                yield bool(state.hitWeak());
            }
            case "IsOverDrive" -> {
                requireNoArguments(name, arguments);
                yield bool(state.overDrive());
            }
            case "IsPlayer" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.player());
            }
            case "IsReinforcedMode" -> {
                requireNoArguments(name, arguments);
                yield bool(subject.reinforcedMode());
            }
            case "IsHighBoost" -> {
                requireNoArguments(name, arguments);
                yield bool(state.highBoost());
            }
            // ---- 1 参标识符布尔函数 ----
            case "HasSkill" -> {
                yield bool(subject.hasSkill(requireSingleArgument(name, arguments)));
            }
            case "IsCharacter" -> {
                yield bool(requireSingleArgument(name, arguments).equals(subject.characterId()));
            }
            case "IsNatureElement" -> {
                yield bool(subject.hasNatureElement(requireSingleArgument(name, arguments)));
            }
            case "IsRole" -> {
                yield bool(subject.hasRole(requireSingleArgument(name, arguments)));
            }
            case "IsTargetWeakNatureElement" -> {
                yield bool(state.targetWeakNatureElements().contains(requireSingleArgument(name, arguments)));
            }
            case "IsTeam" -> {
                yield bool(requireSingleArgument(name, arguments).equals(subject.teamId()));
            }
            case "IsTerritory" -> {
                yield bool(requireSingleArgument(name, arguments).equals(state.territory()));
            }
            case "IsWeakElement" -> {
                yield bool(subject.hasWeakElement(requireSingleArgument(name, arguments)));
            }
            case "IsZone" -> {
                yield bool(requireSingleArgument(name, arguments).equals(state.zone()));
            }
            // ---- 0 参数值函数 ----
            case "BreakDownTurn" -> {
                requireNoArguments(name, arguments);
                yield subject.breakDownTurn();
            }
            case "BreakHitCount" -> {
                requireNoArguments(name, arguments);
                yield state.breakHitCount();
            }
            case "ConquestBikeLevel" -> {
                requireNoArguments(name, arguments);
                yield state.conquestBikeLevel();
            }
            case "ConsumeSp" -> {
                requireNoArguments(name, arguments);
                yield subject.consumeSp();
            }
            case "DamageRate" -> {
                requireNoArguments(name, arguments);
                yield subject.damageRate();
            }
            case "DarkMarkLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.darkMarkLevel();
            }
            case "DpRate" -> {
                requireNoArguments(name, arguments);
                yield subject.dpRate();
            }
            case "EnemyChargeStep" -> {
                requireNoArguments(name, arguments);
                yield state.enemyChargeStep();
            }
            case "EnemyCount" -> {
                requireNoArguments(name, arguments);
                yield state.enemyCount();
            }
            case "Ep" -> {
                requireNoArguments(name, arguments);
                yield subject.ep();
            }
            case "FireMarkLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.fireMarkLevel();
            }
            case "HpIndex" -> {
                requireNoArguments(name, arguments);
                yield subject.hpIndex();
            }
            case "IceMarkLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.iceMarkLevel();
            }
            case "InfantilizedLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.infantilizedLevel();
            }
            case "LightMarkLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.lightMarkLevel();
            }
            case "MoraleLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.moraleLevel();
            }
            case "MotivationLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.motivationLevel();
            }
            case "OverDriveGauge" -> {
                requireNoArguments(name, arguments);
                yield state.overDriveGauge();
            }
            case "SynchroGauge" -> {
                requireNoArguments(name, arguments);
                yield state.synchroGauge();
            }
            case "ElementTranscendenceGauge" -> {
                requireNoArguments(name, arguments);
                yield state.elementTranscendenceGauge();
            }
            case "Random" -> {
                requireNoArguments(name, arguments);
                yield state.randomValue();
            }
            case "RemoveDebuffCount" -> {
                requireNoArguments(name, arguments);
                yield state.removeDebuffCount();
            }
            case "Sp" -> {
                requireNoArguments(name, arguments);
                yield subject.sp();
            }
            case "TargetBreakDownTurn" -> {
                requireNoArguments(name, arguments);
                yield state.targetBreakDownTurn();
            }
            case "ThunderMarkLevel" -> {
                requireNoArguments(name, arguments);
                yield subject.thunderMarkLevel();
            }
            case "Token" -> {
                requireNoArguments(name, arguments);
                yield subject.token();
            }
            case "Turn" -> {
                requireNoArguments(name, arguments);
                yield state.turn();
            }
            // ---- 1 参标识符数值函数 ----
            case "AdditionalHitCount" -> {
                yield subject.additionalHitCount(requireSingleArgument(name, arguments));
            }
            case "PlayedSkillCount" -> {
                yield subject.playedSkillCount(requireSingleArgument(name, arguments));
            }
            // ---- 1 参整数数值函数 ----
            case "SpecialStatusCountByType" -> {
                yield subject.specialStatusCount(requireIntArgument(name, arguments));
            }
            case "SpecialStatusIconCountByType" -> {
                yield subject.specialStatusIconCount(requireIntArgument(name, arguments));
            }
            // ---- 高阶谓词函数必须通过 PredicateFunctionCall 调用 ----
            case COUNT_BC -> throw new IllegalArgumentException(
                    "CountBC requires a predicate argument and must be evaluated as a predicate function");
            default -> throw new IllegalArgumentException("unknown DSL function: " + name);
        };
    }

    /**
     * 布尔值转数值。
     */
    private static double bool(boolean value) {
        return value ? 1.0 : 0.0;
    }

    /**
     * 断言函数不接受任何实参。
     */
    private static void requireNoArguments(String name, List<String> arguments) {
        if (!arguments.isEmpty()) {
            throw new IllegalArgumentException(
                    name + " expects no arguments but got " + arguments.size());
        }
    }

    /**
     * 断言函数恰好接受一个非空白标量实参并返回它。
     */
    private static String requireSingleArgument(String name, List<String> arguments) {
        if (arguments.size() != 1) {
            throw new IllegalArgumentException(
                    name + " expects exactly 1 argument but got "
                            + arguments.size());
        }
        String argument = arguments.get(0);
        if (argument == null || argument.isBlank()) {
            throw new IllegalArgumentException(name + " expects a non-blank argument");
        }
        return argument;
    }

    /**
     * 断言函数恰好接受一个整数实参并返回它。
     */
    private static int requireIntArgument(String name, List<String> arguments) {
        String argument = requireSingleArgument(name, arguments);
        try {
            return Integer.parseInt(argument.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(name + " expects an integer argument but got '" + argument + "'", ex);
        }
    }
}
