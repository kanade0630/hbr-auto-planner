package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * 基于并行束搜索的排轴求解器。
 */
public final class BeamSearchRotationSolver implements RotationSolver, AutoCloseable {

    private static final int MAX_DECISIONS_PER_STATE = 20;
    private static final int SUB_TURN_MULTIPLIER = 6;
    private static final int SUB_TURN_SLACK = 16;
    private static final int MAX_BUCKETS_PER_KEY = 2;

    private final BattleSimulator simulator;
    private final ForkJoinPool pool;
    private final boolean ownsPool;

    public BeamSearchRotationSolver() {
        this(new BattleSimulator(), SolverExecutorFactory.createDefault(), true);
    }

    public BeamSearchRotationSolver(BattleSimulator simulator, ForkJoinPool pool) {
        this(simulator, pool, false);
    }

    private BeamSearchRotationSolver(BattleSimulator simulator, ForkJoinPool pool, boolean ownsPool) {
        this.simulator = Objects.requireNonNull(simulator, "simulator must not be null");
        this.pool = Objects.requireNonNull(pool, "pool must not be null");
        this.ownsPool = ownsPool;
    }

    @Override
    public SolveResult solve(SolveRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        try {
            return CompletableFuture.supplyAsync(() -> runSearch(request), pool).join();
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (exception.getCause() instanceof Error error) {
                throw error;
            }
            throw exception;
        }
    }

    private SolveResult runSearch(SolveRequest request) {
        long startNanos = System.nanoTime();
        long deadlineNanos = startNanos + request.options().timeBudgetMillis() * 1_000_000L;
        BattleContext context = withIncomingDamageMode(
                request.context(), request.options().incomingDamageMode(), request.options().probabilisticMode());
        SolveOptions options = request.options();
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        notifyProgress(request, new SolveProgress(
                0,
                options.targetTurns(),
                0L,
                Double.NEGATIVE_INFINITY,
                0.0,
                elapsedMillis(startNanos)
        ));

        BattleRuntimeState initialState = simulator.initialState(context);
        double initialScore = HeuristicScorer.scoreIntermediate(context, options, recipe, initialState);
        SearchNode initial = new SearchNode(
                initialState,
                initialScore,
                List.of(),
                List.of()
        );
        List<SearchNode> beam = new ArrayList<>();
        beam.add(initial);
        List<SearchNode> terminals = new ArrayList<>();
        long nodesExpanded = 0L;
        boolean cancelled = false;
        boolean timedOut = false;
        int maxSteps = options.targetTurns() * SUB_TURN_MULTIPLIER + SUB_TURN_SLACK;
        int layer = 0;

        while (!beam.isEmpty() && layer < maxSteps) {
            if (isCancelled(request)) {
                cancelled = true;
                break;
            }
            if (System.nanoTime() >= deadlineNanos) {
                timedOut = true;
                break;
            }

            List<SearchNode> active = beam.stream()
                    .filter(node -> node.state().turn() < options.targetTurns())
                    .toList();
            if (active.isEmpty()) {
                break;
            }

            final int currentLayer = layer;
            int batchSize = Math.max(1, Math.min(Math.max(4, pool.getParallelism()), active.size()));
            List<SearchNode> nextFrontier = new ArrayList<>();
            for (int start = 0; start < active.size(); start += batchSize) {
                if (isCancelled(request)) {
                    cancelled = true;
                    break;
                }
                if (System.nanoTime() >= deadlineNanos) {
                    timedOut = true;
                    break;
                }
                int from = start;
                int to = Math.min(active.size(), start + batchSize);
                List<SearchNode> batch = active.subList(from, to);
                List<SearchNode> expanded = pool.submit(() -> IntStream.range(0, batch.size())
                        .parallel()
                        .mapToObj(index -> expandNode(
                                simulator,
                                context,
                                options,
                                recipe,
                                batch.get(index),
                                MAX_DECISIONS_PER_STATE,
                                currentLayer,
                                deadlineNanos
                        ))
                        .flatMap(List::stream)
                        .toList()).join();
                nextFrontier.addAll(expanded);
                nodesExpanded += batch.size();
            }
            if (cancelled || timedOut) {
                break;
            }

            List<SearchNode> newTerminals = nextFrontier.stream()
                    .filter(node -> isTerminal(node.state(), options))
                    .toList();
            terminals.addAll(newTerminals);

            List<SearchNode> continuing = nextFrontier.stream()
                    .filter(node -> !isTerminal(node.state(), options))
                    .filter(node -> !(node.state().turn() >= options.targetTurns()
                            || (!options.exactTurnCount() && isDefeated(node.state()))))
                    .toList();
            beam = pruneToBeam(context, options, recipe, continuing);
            if (beam.isEmpty() && terminals.isEmpty()) {
                beam = pruneToBeam(context, options, recipe, nextFrontier);
            }
            layer++;
            double bestObjective = bestObjective(context, options, beam, terminals);
            double bestDamage = bestDamage(beam, terminals);
            notifyProgress(request, new SolveProgress(
                    Math.min(options.targetTurns(), layer),
                    options.targetTurns(),
                    nodesExpanded,
                    bestObjective,
                    bestDamage,
                    elapsedMillis(startNanos)
            ));
        }

        if (terminals.isEmpty()) {
            List<SearchNode> fallback = new ArrayList<>(beam);
            fallback.sort(Comparator.comparingDouble(SearchNode::heuristicScore).reversed());
            terminals.addAll(fallback);
        }
        List<TopKPostEvaluator.SearchTrajectory> trajectories = terminals.stream()
                .sorted(Comparator.comparingDouble(SearchNode::heuristicScore).reversed())
                .limit(Math.max(options.topK() * 3L, options.topK()))
                .map(node -> new TopKPostEvaluator.SearchTrajectory(
                        node.state(),
                        node.heuristicScore(),
                        node.decisions(),
                        node.turnResults()
                ))
                .toList();
        List<SolveCandidate> candidates = TopKPostEvaluator.evaluate(
                simulator,
                context,
                options,
                trajectories,
                options.topK()
        );
        long finalStateHash = terminals.isEmpty() ? initialState.stateHash() : terminals.getFirst().state().stateHash();
        int evaluatedTurns = terminals.isEmpty() ? 0
                : terminals.stream().mapToInt(node -> node.state().turn()).max().orElse(0);
        return new SolveResult(
                options.objective(),
                evaluatedTurns,
                nodesExpanded,
                elapsedMillis(startNanos),
                cancelled,
                finalStateHash,
                Thread.currentThread().getName(),
                candidates
        );
    }

    private static List<SearchNode> expandNode(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            SearchNode node,
            int maxDecisions,
            int layer,
            long deadlineNanos
    ) {
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator,
                context,
                options,
                recipe,
                node.state(),
                maxDecisions
        );
        List<SearchNode> children = new ArrayList<>(decisions.size());
        for (TurnDecision decision : decisions) {
            if (System.nanoTime() >= deadlineNanos) {
                break;
            }
            TurnResult result;
            try {
                result = simulator.stepTurn(context, node.state(), decision);
            } catch (IllegalArgumentException exception) {
                continue;
            }
            if (options.survivalCheckEnabled()
                    && DecisionGenerator.isSurvivalViolated(result.state(), options.noBreakCheckEnabled())) {
                continue;
            }
            double score = HeuristicScorer.scoreIntermediate(context, options, recipe, result.state());
            List<TurnDecision> trajectory = new ArrayList<>(node.decisions().size() + 1);
            trajectory.addAll(node.decisions());
            trajectory.add(decision);
            List<TurnResult> turnResults = new ArrayList<>(node.turnResults().size() + 1);
            turnResults.addAll(node.turnResults());
            turnResults.add(result);
            children.add(new SearchNode(result.state(), score, trajectory, turnResults));
        }
        return children;
    }

    private static List<SearchNode> pruneToBeam(
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            List<SearchNode> nodes
    ) {
        if (nodes.isEmpty()) {
            return List.of();
        }
        List<SearchNode> sorted = new ArrayList<>(nodes);
        sorted.sort(Comparator.comparingDouble(SearchNode::heuristicScore).reversed()
                .thenComparingLong(SearchNode::stateHashValue)
                .thenComparing(SearchNode::cachedTrajectorySignature));
        Set<String> transpositionKeys = new HashSet<>(Math.max(16, nodes.size() * 2));
        // 用整数编码桶键替代字符串与 LinkedHashMap，192 种组合与原字符串键一一对应。
        int[] bucketCounts = new int[192];
        int mainDpsIndex = recipe.mainDpsMemberIndex();
        List<SearchNode> deduplicated = new ArrayList<>(nodes.size());
        for (SearchNode node : sorted) {
            String transpositionKey = node.cachedTranspositionKey();
            if (!transpositionKeys.add(transpositionKey)) {
                continue;
            }
            BattleRuntimeState st = node.state();
            int odTier = Math.min(5, Math.max(0, st.activeOdLevel()));
            int odActive = st.activeOdLevel() > 0 ? 1 : 0;
            boolean dpsFront = false;
            for (int position = 0; position < BattleRuntimeState.FRONT_SLOTS; position++) {
                if (st.order(position) == mainDpsIndex) {
                    dpsFront = true;
                    break;
                }
            }
            int statusTier = Math.min(3, st.statusCount() / 4);
            int bucket = (((odTier * 2 + odActive) * 2 + (st.broken() ? 1 : 0)) * 2
                    + (dpsFront ? 1 : 0)) * 4 + statusTier;
            if (bucketCounts[bucket] >= MAX_BUCKETS_PER_KEY) {
                continue;
            }
            bucketCounts[bucket]++;
            deduplicated.add(node);
        }
        if (deduplicated.size() < options.beamWidth()) {
            Set<String> accepted = new HashSet<>(Math.max(16, deduplicated.size() * 2));
            for (SearchNode node : deduplicated) {
                accepted.add(node.cachedTranspositionKey());
            }
            for (SearchNode node : sorted) {
                if (deduplicated.size() >= options.beamWidth()) {
                    break;
                }
                if (accepted.add(node.cachedTranspositionKey())) {
                    deduplicated.add(node);
                }
            }
        }
        deduplicated.sort(Comparator.comparingDouble(SearchNode::heuristicScore).reversed()
                .thenComparingLong(SearchNode::stateHashValue));
        if (deduplicated.size() > options.beamWidth()) {
            return List.copyOf(deduplicated.subList(0, options.beamWidth()));
        }
        return List.copyOf(deduplicated);
    }

    /** 当求解选项指定的受击伤害口径或概率求值口径与上下文不一致时，返回替换对应字段后的上下文副本。 */
    private static BattleContext withIncomingDamageMode(
            BattleContext context,
            IncomingDamageMode incomingDamageMode,
            ProbabilisticMode probabilisticMode
    ) {
        boolean incomingDiffers = incomingDamageMode != null
                && incomingDamageMode != context.incomingDamageMode();
        boolean probabilisticDiffers = probabilisticMode != null
                && probabilisticMode != context.probabilisticMode();
        if (!incomingDiffers && !probabilisticDiffers) {
            return context;
        }
        return new BattleContext(
                context.mode(),
                context.config(),
                context.party(),
                context.enemy(),
                context.activeRules(),
                context.statusCatalog(),
                context.maxTurns(),
                context.summonCatalog(),
                context.synchro(),
                incomingDiffers ? incomingDamageMode : context.incomingDamageMode(),
                probabilisticDiffers ? probabilisticMode : context.probabilisticMode()
        );
    }

    private static boolean isTerminal(BattleRuntimeState state, SolveOptions options) {
        return state.turn() >= options.targetTurns()
                || (!options.exactTurnCount() && isDefeated(state));
    }

    private static boolean isDefeated(BattleRuntimeState state) {
        for (int memberIndex = 0; memberIndex < state.partySize(); memberIndex++) {
            if (state.dp(memberIndex) <= 0.0 && state.hp(memberIndex) <= 0.0) {
                return true;
            }
        }
        return false;
    }

    private static double bestObjective(
            BattleContext context,
            SolveOptions options,
            List<SearchNode> beam,
            List<SearchNode> terminals
    ) {
        double best = Double.NEGATIVE_INFINITY;
        for (SearchNode node : beam) {
            best = Math.max(best, HeuristicScorer.terminalObjective(context, options, node.state()));
        }
        for (SearchNode node : terminals) {
            best = Math.max(best, HeuristicScorer.terminalObjective(context, options, node.state()));
        }
        return best == Double.NEGATIVE_INFINITY ? 0.0 : best;
    }

    private static double bestDamage(List<SearchNode> beam, List<SearchNode> terminals) {
        double best = 0.0;
        for (SearchNode node : beam) {
            best = Math.max(best, node.state().totalDamage());
        }
        for (SearchNode node : terminals) {
            best = Math.max(best, node.state().totalDamage());
        }
        return best;
    }

    private static void notifyProgress(SolveRequest request, SolveProgress progress) {
        SolveProgressListener listener = request.progressListener();
        if (listener != null) {
            listener.onProgress(progress);
        }
    }

    private static boolean isCancelled(SolveRequest request) {
        return request.cancelFlag() != null && request.cancelFlag().get();
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String trajectorySignature(List<TurnDecision> decisions) {
        StringBuilder builder = new StringBuilder();
        for (TurnDecision decision : decisions) {
            builder.append(decision).append(';');
        }
        return builder.toString();
    }

    @Override
    public void close() {
        if (ownsPool) {
            pool.shutdown();
        }
    }

    /** 搜索节点：预存 stateHash 并缓存排序/去重字符串，避免比较器与去重循环重复计算。 */
    private static final class SearchNode {
        private final BattleRuntimeState state;
        private final double heuristicScore;
        private final List<TurnDecision> decisions;
        private final List<TurnResult> turnResults;
        private final long stateHashValue;
        private String trajectorySignature;
        private String transpositionKey;

        private SearchNode(
                BattleRuntimeState state,
                double heuristicScore,
                List<TurnDecision> decisions,
                List<TurnResult> turnResults
        ) {
            this.state = state;
            this.heuristicScore = heuristicScore;
            this.decisions = decisions == null ? List.of() : List.copyOf(decisions);
            this.turnResults = turnResults == null ? List.of() : List.copyOf(turnResults);
            this.stateHashValue = state.stateHash();
        }

        BattleRuntimeState state() {
            return state;
        }

        double heuristicScore() {
            return heuristicScore;
        }

        List<TurnDecision> decisions() {
            return decisions;
        }

        List<TurnResult> turnResults() {
            return turnResults;
        }

        long stateHashValue() {
            return stateHashValue;
        }

        String cachedTrajectorySignature() {
            if (trajectorySignature == null) {
                trajectorySignature = trajectorySignature(decisions);
            }
            return trajectorySignature;
        }

        String cachedTranspositionKey() {
            if (transpositionKey == null) {
                transpositionKey = DecisionGenerator.canonicalTranspositionKey(state);
            }
            return transpositionKey;
        }
    }
}
