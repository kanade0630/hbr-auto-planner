package com.hbr.planner.dsl;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * AST 静态符号审计器：递归遍历 {@link ConditionExpr}，校验函数名、实参个数与实参类型。
 *
 * <p>遍历使用穷尽式 switch，包含 {@code CountBC(...)} 等高阶谓词函数的内部子树，
 * 因此嵌套子树中的未知函数同样会被检出。
 */
public final class DslAstInspector {

    private final DslFunctionRegistry registry;

    public DslAstInspector() {
        this(DslFunctionRegistry.defaultRegistry());
    }

    public DslAstInspector(DslFunctionRegistry registry) {
        if (registry == null) {
            throw new IllegalArgumentException("registry must not be null");
        }
        this.registry = registry;
    }

    /**
     * 审计一棵语法树。
     *
     * @param expr 语法树
     * @return 审计报告
     */
    public DslValidationReport inspect(ConditionExpr expr) {
        if (expr == null) {
            throw new IllegalArgumentException("expr must not be null");
        }
        Collector collector = new Collector(registry);
        collector.visit(expr, false);
        return new DslValidationReport(collector.referenced, collector.unknown, collector.issues);
    }

    /**
     * 审计一条条件表达式源码。
     *
     * @param source 条件 DSL 源码
     * @return 审计报告
     */
    public DslValidationReport inspectSource(String source) {
        return inspect(ConditionParser.parse(source));
    }

    /**
     * 遍历过程中的可变收集器。
     */
    private static final class Collector {

        private final Set<String> referenced = new LinkedHashSet<>();

        private final Set<String> unknown = new LinkedHashSet<>();

        private final List<DslValidationIssue> issues = new ArrayList<>();

        private final DslFunctionRegistry registry;

        Collector(DslFunctionRegistry registry) {
            this.registry = registry;
        }

        /**
         * 递归访问节点。
         *
         * @param expr           当前节点
         * @param allowBareText  {@code true} 表示当前处于标识符 / 字符串实参位置，裸文本节点可接受
         */
        void visit(ConditionExpr expr, boolean allowBareText) {
            switch (expr) {
                case ConditionExpr.Literal ignored -> {
                    // 布尔字面量无需校验
                }
                case ConditionExpr.NumberLiteral ignored -> {
                    // 数值字面量无需校验
                }
                case ConditionExpr.StringLiteral literal -> {
                    if (!allowBareText) {
                        addIssue(DslValidationIssueType.UNSUPPORTED_EXPRESSION, null,
                                "不支持的裸字符串字面量: " + literal.value());
                    }
                }
                case ConditionExpr.Identifier identifier -> {
                    if (!allowBareText) {
                        addIssue(DslValidationIssueType.UNSUPPORTED_EXPRESSION, null,
                                "不支持的裸标识符: " + identifier.name());
                    }
                }
                case ConditionExpr.Not not -> visit(not.operand(), false);
                case ConditionExpr.And and -> {
                    visit(and.left(), false);
                    visit(and.right(), false);
                }
                case ConditionExpr.Or or -> {
                    visit(or.left(), false);
                    visit(or.right(), false);
                }
                case ConditionExpr.UnaryMinus minus -> visit(minus.operand(), false);
                case ConditionExpr.BinaryArithmetic arithmetic -> {
                    visit(arithmetic.left(), false);
                    visit(arithmetic.right(), false);
                }
                case ConditionExpr.Comparison comparison -> visitComparison(comparison);
                case ConditionExpr.FunctionCall call -> visitScalarCall(call);
                case ConditionExpr.PredicateFunctionCall call -> visitPredicateCall(call);
            }
        }

        /**
         * 访问比较表达式：两侧均为文本节点时仅等值比较合法，其余情况按数值语义审计。
         */
        private void visitComparison(ConditionExpr.Comparison comparison) {
            boolean bothTextual = isTextual(comparison.left()) && isTextual(comparison.right());
            boolean equality = comparison.operator() == ConditionExpr.ComparisonOperator.EQ
                    || comparison.operator() == ConditionExpr.ComparisonOperator.NE;
            if (bothTextual && equality) {
                // 文本等值比较合法，无需继续递归
                return;
            }
            visit(comparison.left(), false);
            visit(comparison.right(), false);
        }

        /**
         * 访问标量函数调用：函数名、实参个数与标量实参类型。
         */
        private void visitScalarCall(ConditionExpr.FunctionCall call) {
            referenced.add(call.name());
            Optional<DslFunctionSpec> found = registry.find(call.name());
            if (found.isEmpty()) {
                unknown.add(call.name());
                addIssue(DslValidationIssueType.UNKNOWN_FUNCTION, call.name(),
                        "未知的 DSL 函数: " + call.name());
                return;
            }
            DslFunctionSpec spec = found.get();
            List<String> arguments = call.arguments();
            if (arguments.size() < spec.minArgs() || arguments.size() > spec.maxArgs()) {
                addIssue(DslValidationIssueType.INVALID_ARITY, call.name(),
                        "函数 " + call.name() + " 的实参个数应为 " + spec.minArgs() + " 个，实际为 "
                                + arguments.size() + " 个");
                return;
            }
            for (int index = 0; index < arguments.size(); index++) {
                DslParamType paramType = spec.paramTypes().get(index);
                String argument = arguments.get(index);
                if (paramType == DslParamType.STRING) {
                    // 标量调用只能承载标识符或数值实参，字符串形参必须以字符串字面量传入
                    addIssue(DslValidationIssueType.INVALID_ARGUMENT_TYPE, call.name(),
                            "函数 " + call.name() + " 的第 " + (index + 1) + " 个实参 '" + argument
                                    + "' 必须以字符串字面量传入");
                    continue;
                }
                if (!paramType.matchesScalar(argument)) {
                    addIssue(DslValidationIssueType.INVALID_ARGUMENT_TYPE, call.name(),
                            "函数 " + call.name() + " 的第 " + (index + 1) + " 个实参 '" + argument
                                    + "' 不符合类型 " + paramType);
                }
            }
        }

        /**
         * 访问高阶谓词函数调用：校验签名并递归审计内部子树。
         */
        private void visitPredicateCall(ConditionExpr.PredicateFunctionCall call) {
            referenced.add(call.name());
            Optional<DslFunctionSpec> found = registry.find(call.name());
            if (found.isEmpty()) {
                unknown.add(call.name());
                addIssue(DslValidationIssueType.UNKNOWN_FUNCTION, call.name(),
                        "未知的 DSL 函数: " + call.name());
                for (ConditionExpr argument : call.arguments()) {
                    visit(argument, false);
                }
                return;
            }
            DslFunctionSpec spec = found.get();
            List<ConditionExpr> arguments = call.arguments();
            if (arguments.size() < spec.minArgs() || arguments.size() > spec.maxArgs()) {
                addIssue(DslValidationIssueType.INVALID_ARITY, call.name(),
                        "函数 " + call.name() + " 的实参个数应为 " + spec.minArgs() + " 个，实际为 "
                                + arguments.size() + " 个");
                for (ConditionExpr argument : arguments) {
                    visit(argument, false);
                }
                return;
            }
            for (int index = 0; index < arguments.size(); index++) {
                DslParamType paramType = spec.paramTypes().get(index);
                ConditionExpr argument = arguments.get(index);
                if (!matchesExpression(paramType, argument)) {
                    addIssue(DslValidationIssueType.INVALID_ARGUMENT_TYPE, call.name(),
                            "函数 " + call.name() + " 的第 " + (index + 1) + " 个实参不符合类型 " + paramType);
                    continue;
                }
                // 标识符与字符串形参位置允许裸文本节点
                boolean allowBareText =
                        paramType == DslParamType.IDENTIFIER || paramType == DslParamType.STRING;
                visit(argument, allowBareText);
            }
        }

        /**
         * 记录一条审计问题。
         */
        private void addIssue(DslValidationIssueType type, String functionName, String message) {
            issues.add(new DslValidationIssue(type, functionName, message));
        }
    }

    /**
     * 校验表达式实参是否符合形参类型。
     */
    private static boolean matchesExpression(DslParamType paramType, ConditionExpr argument) {
        return switch (paramType) {
            case INT -> isIntegerExpression(argument);
            case NUMBER -> isNumberExpression(argument);
            case IDENTIFIER -> argument instanceof ConditionExpr.Identifier;
            case STRING -> argument instanceof ConditionExpr.StringLiteral;
            case PREDICATE -> !(argument instanceof ConditionExpr.Identifier)
                    && !(argument instanceof ConditionExpr.StringLiteral);
        };
    }

    /**
     * 判断节点是否为文本语义（标识符或字符串字面量）。
     */
    private static boolean isTextual(ConditionExpr expr) {
        return expr instanceof ConditionExpr.Identifier || expr instanceof ConditionExpr.StringLiteral;
    }

    /**
     * 判断节点是否为整数表达式：整数数值字面量，或其任意层一元取负。
     */
    private static boolean isIntegerExpression(ConditionExpr expr) {
        if (expr instanceof ConditionExpr.NumberLiteral number) {
            return isIntegral(number.value());
        }
        if (expr instanceof ConditionExpr.UnaryMinus minus) {
            return isIntegerExpression(minus.operand());
        }
        return false;
    }

    /**
     * 判断节点是否为数值表达式：数值字面量、一元取负或算术表达式。
     */
    private static boolean isNumberExpression(ConditionExpr expr) {
        return expr instanceof ConditionExpr.NumberLiteral
                || expr instanceof ConditionExpr.UnaryMinus
                || expr instanceof ConditionExpr.BinaryArithmetic;
    }

    /**
     * 判断 double 是否为整数。
     */
    private static boolean isIntegral(double value) {
        return value == Math.rint(value);
    }
}
