package learning;

import game.Board;
import game.RandomSource;
import game.Direction;
import java.io.*;
import java.util.*;

/** Score-only action-value learning. New interpretable runs use diversified lifetime replay. */
public final class Learner {
    public enum Kind {
        INTERPRETABLE("Interpretable ranking"), NEURAL("Neural baseline");
        private final String label;
        Kind(String label) { this.label = label; }
        @Override public String toString() { return label; }
        public static Kind parse(String value) {
            return switch (value.toLowerCase(java.util.Locale.ROOT)) {
                case "interpretable" -> INTERPRETABLE;
                case "neural" -> NEURAL;
                default -> throw new IllegalArgumentException("Learner must be interpretable or neural");
            };
        }
    }
    public static final double SCORE_SCALE = 256.0;
    private static final int STABLE_BATCH = 32, UPDATES_PER_MOVES = 8;
    private static final double TARGET_BLEND = .01;
    private Network online, target;
    private AdditiveModel additive, additiveTarget;
    private RelationalModel relations, relationsTarget;
    private RelativeModel relative, relativeTarget;
    private Kind kind;
    private ReplayBuffer replay = new ReplayBuffer();
    private StableReplayBuffer stableReplay;
    private OutcomeReplay outcomeReplay;
    private PreviewModel preview, previewTarget;
    private EventReplay events;
    private ExplorationSchedule exploration;
    private ScoreFeedback scoreFeedback;
    private OnlineTraining online14;
    private BoardFacts.Cache factCache14;
    private boolean modern, knownTerminalBound;
    private long measuredErrors, positiveErrors, negativeErrors;
    private double meanAbsoluteError, terminalAbsoluteError;
    public record Options(boolean preview, boolean events, boolean explorationGroups, boolean terminalBound) {
        public static Options defaults() { return new Options(true, true, true, false); }
    }
    private boolean stable;
    private RandomSource random;
    private long steps;
    private double loss;

    public Learner(long seed) {
        this(seed, Kind.INTERPRETABLE);
    }
    public Learner(long seed, Kind kind) {
        this(seed, kind, kind == Kind.NEURAL);
        if (kind == Kind.INTERPRETABLE) {
            // Fresh interpretable runs use v14: named board facts + exact-value patterns, updated after every move.
            // No preview: on two 1,000-game runs it made no measurable difference (docs/analysis/v14-no-preview).
            factCache14 = new BoardFacts.Cache();
            additive = new AdditiveModel(factCache14); additiveTarget = null;
            relations = new RelationalModel(new RelationalModel.Cache(true)); relationsTarget = null;
            preview = null; previewTarget = null;
            stable = false; modern = false; knownTerminalBound = false;
            stableReplay = null; outcomeReplay = null; events = null; exploration = null; scoreFeedback = null; replay = new ReplayBuffer();
            online14 = new OnlineTraining(additive, factCache14, relations, preview);
        }
    }
    /** The v13 relative learner, previously the default for fresh runs. */
    public static Learner version13ForCompatibility(long seed) { return new Learner(seed, Kind.INTERPRETABLE, true); }
    public boolean onlineLearning() { return online14 != null; }
    private Learner(long seed, Kind kind, boolean useRelative) {
        this.kind = kind;
        random = new RandomSource(seed);
        if (kind == Kind.NEURAL) {
            online = new Network(random); target = new Network(random); target.copyWeightsFrom(online);
        } else if (useRelative) {
            var cache = new RelativeFeatures.Cache(3);
            relative = new RelativeModel(cache,true); relativeTarget = new RelativeModel(cache,true);
            stable = true; modern = true; stableReplay = new StableReplayBuffer(seed);
            events = new EventReplay(random.state()); exploration = new ExplorationSchedule(random.state());
            scoreFeedback = new ScoreFeedback(true,false);
        } else {
            BoardFacts.Cache cache = new BoardFacts.Cache();
            additive = new AdditiveModel(cache); additiveTarget = new AdditiveModel(cache);
            RelationalModel.Cache relationalCache = new RelationalModel.Cache();
            relations = new RelationalModel(relationalCache); relationsTarget = new RelationalModel(relationalCache);
            stableReplay = new StableReplayBuffer(seed);
            outcomeReplay = new OutcomeReplay(new long[0]);
            stable = true;
            enableCurrent(Options.defaults(), new int[0]);
            scoreFeedback = new ScoreFeedback(true, true);
        }
    }
    /** Constructs the learning path used by checkpoint formats 1-4. */
    public static Learner legacyForCompatibility(long seed, Kind kind) {
        Learner learner = new Learner(seed, kind, false);
        if (kind == Kind.INTERPRETABLE) {
            learner.clearCurrent();
            learner.stable = false;
            learner.relations = null; learner.relationsTarget = null;
            learner.stableReplay = null;
            learner.outcomeReplay = null;
            learner.replay = new ReplayBuffer();
        }
        return learner;
    }
    private Learner() {}
    static Learner version5ForCompatibility(long seed) {
        Learner learner = version6ForCompatibility(seed);
        learner.relations = null; learner.relationsTarget = null;
        return learner;
    }
    static Learner version6ForCompatibility(long seed) {
        Learner learner = version7ForCompatibility(seed); learner.outcomeReplay = null; return learner;
    }
    public static Learner version7ForCompatibility(long seed) {
        Learner learner = new Learner(seed,Kind.INTERPRETABLE,false); learner.clearCurrent(); learner.outcomeReplay = new OutcomeReplay(new long[0]); return learner;
    }
    public static Learner version8ForCompatibility(long seed) { var learner = new Learner(seed,Kind.INTERPRETABLE,false); learner.scoreFeedback = null; return learner; }
    static Learner version9ForCompatibility(long seed) { var learner = new Learner(seed,Kind.INTERPRETABLE,false); learner.scoreFeedback = new ScoreFeedback(true, true, false); return learner; }
    static Learner version10ForCompatibility(long seed) { return new Learner(seed,Kind.INTERPRETABLE,false); }
    public static Learner version12ForCompatibility(long seed) {
        var learner=version13ForCompatibility(seed);var cache=new RelativeFeatures.Cache();
        learner.relative=new RelativeModel(cache,true);learner.relativeTarget=new RelativeModel(cache,true);return learner;
    }
    void configureFeedback(boolean eventAnchors, boolean observedReturns) {
        if (!modern || relative != null || steps != 0) throw new IllegalStateException("Configure v9/v10 feedback before training");
        scoreFeedback = new ScoreFeedback(eventAnchors, observedReturns);
    }
    /** Keep a trained v8 policy while enabling direct event targets and exploration-safe sequences. */
    public void upgradeEventReplay() {
        if (!modern || kind != Kind.INTERPRETABLE || events == null || exploration == null || scoreFeedback != null)
            throw new IllegalStateException("Direct-event upgrade requires a v8 interpretable model with events and exploration groups");
        scoreFeedback = new ScoreFeedback(true, false);
    }
    private void clearCurrent() { modern = false; preview = previewTarget = null; events = null; exploration = null; scoreFeedback = null; }
    public boolean currentLearning() { return modern; }
    public boolean scoreFeedbackLearning() { return scoreFeedback != null; }
    public boolean observedReturnLearning() { return scoreFeedback != null && scoreFeedback.observedReturns; }
    public boolean eventReplayRevision() { return scoreFeedback != null && scoreFeedback.eventAnchors && !scoreFeedback.observedReturns; }
    public boolean boundedScoreFeedback() { return observedReturnLearning() && scoreFeedback.boundedReturns; }
    public String scoreFeedbackStatus() { return scoreFeedback == null ? "" : scoreFeedback.status(); }
    public record ScoreAccuracy(int game, double prediction, double actual, double absoluteError,
                                double openingPrediction, long finalScore, double endingPrediction, long endingReward) {}
    public List<ScoreAccuracy> scoreAccuracy() {
        return scoreFeedback == null ? List.of() : scoreFeedback.readings().stream().map(r ->
                new ScoreAccuracy(r.game(), r.prediction(), r.actual(), r.absoluteError(), r.openingPrediction(), r.finalScore(), r.endingPrediction(), r.endingReward())).toList();
    }
    public boolean relativeLearning() { return relative != null; }
    public boolean sizeAwareLearning() { return relative != null && relative.sizeAware(); }
    public boolean previewLearning() { return relative != null ? relative.previewEnabled() : preview != null; }
    public Options options() { return new Options(previewLearning(), events != null, exploration != null, terminalBoundEnabled()); }
    public void configureCurrent(Options options) {
        if (!modern || steps != 0) throw new IllegalStateException("Configure a new current-version model before training");
        if (relative != null) {
            if (options.terminalBound()) throw new IllegalArgumentException("Relative models learn terminal values from score feedback; terminal override is unavailable");
            relative.setPreview(options.preview()); relativeTarget.setPreview(options.preview());
            events = options.events() ? new EventReplay(random.state()) : null;
            exploration = options.explorationGroups() ? new ExplorationSchedule(random.state()) : null;
            return;
        }
        enableCurrent(options, new int[0]);
    }
    public void upgradeCurrent(int[] lengths, long[] scores, Options options) {
        if (modern || relations == null) throw new IllegalStateException("Upgrade requires a version-6 or version-7 relational model");
        if (outcomeReplay == null) outcomeReplay = new OutcomeReplay(scores);
        enableCurrent(options, lengths);
    }
    private void enableCurrent(Options options, int[] lengths) {
        modern = true; knownTerminalBound = options.terminalBound;
        if (options.preview) { var cache = new PreviewModel.Cache(); preview = new PreviewModel(cache); previewTarget = new PreviewModel(cache); }
        else preview = previewTarget = null;
        if (options.events) {
            events = new EventReplay(random.state());
            if (outcomeReplay != null) for (var episode : outcomeReplay.episodes()) events.addRecent(episode.moves());
            outcomeReplay = null;
        } else { events = null; if (outcomeReplay == null) outcomeReplay = new OutcomeReplay(new long[0]); }
        exploration = options.explorationGroups ? new ExplorationSchedule(random.state()) : null;
        if (exploration != null) exploration.seedLengths(lengths);
    }
    private boolean terminalBoundEnabled() { return modern ? knownTerminalBound : outcomeReplay != null; }
    public boolean outcomeLearning() { return modern || outcomeReplay != null; }
    public void upgradeOutcomeLearning(long[] previousScores) {
        if (relations == null || outcomeReplay != null)
            throw new IllegalStateException("Upgrade requires a version-6 relational model");
        outcomeReplay = new OutcomeReplay(previousScores);
    }
    public String outcomeStatus() {
        if (online14 != null) return String.format(Locale.ROOT, "Learns after every move; no replay or delayed copy; per-entry step sizes | recent mean absolute error %.0f points",
                online14.meanAbsoluteError() * SCORE_SCALE);
        if (modern) return (scoreFeedback == null ? "" : scoreFeedback.status() + " | ")
                + (events == null ? (scoreFeedback == null ? "Event replay disabled; legacy outcome sampling" : "Event replay disabled; one-step experience only") : events.status())
                + String.format(Locale.ROOT, " | Preview %s; exploration groups %s; terminal override %s | Replay target errors: +%,d / -%,d; mean absolute %.0f points; terminal %.0f points",
                !previewLearning() ? "off" : relative != null ? "bounded relative difference" : "on", exploration == null ? "off" : "on", knownTerminalBound ? "on" : "off",
                positiveErrors, negativeErrors, meanAbsoluteError * SCORE_SCALE, terminalAbsoluteError * SCORE_SCALE);
        return outcomeReplay == null ? "Outcome sequence replay: off (original learning method)"
                : String.format(Locale.ROOT, "Outcome replay since game %,d: %,d sequences; %,d unusually low / %,d unusually high; %,d games retained",
                outcomeReplay.startedAfter(), outcomeReplay.samples(), outcomeReplay.lowSamples(), outcomeReplay.highSamples(), outcomeReplay.size());
    }
    public long steps() { return steps; }
    public long updates() { return online14 != null ? online14.updates() : relative != null ? relative.updates() : kind == Kind.NEURAL ? online.updates() : additive.updates(); }
    public Kind kind() { return kind; }
    public boolean stableLearning() { return stable; }
    public boolean relationalLearning() { return relative != null || relations != null; }
    public int relationalParameters() { return relative != null ? relative.parameters() : relations == null ? 0 : relations.parameters(); }
    /** Capture only while this learner is idle; the result holds no mutable model state. */
    public RankingCatalog rankings() {
        if (kind != Kind.INTERPRETABLE) return new RankingCatalog(learningMethod(), List.of());
        if (relative != null) return relative.rankings(learningMethod());
        List<RankingCatalog.Factor> factors = new ArrayList<>();
        if (relations != null) relations.appendRankings(factors);
        additive.appendRankings(factors, stable);
        if (preview != null) preview.appendRankings(factors);
        return new RankingCatalog(learningMethod(), factors);
    }
    /** Package-local experiment opt-in; new runs and normal resume retain their existing vocabulary. */
    void useContextualNeighboursForExperiment() {
        if(relative==null)throw new IllegalStateException("Requires a relative learner");
        var cache=new RelativeFeatures.Cache(true);
        var online=relative.withContextualNeighbours(cache);
        var delayed=relativeTarget.withContextualNeighbours(cache);
        relative=online;relativeTarget=delayed;
    }
    public String learningMethod() {
        if (online14 != null) return preview != null ? "online learner (v14; named board facts, exact-value patterns and preview; learns after every move)"
                : "online learner (v14; named board facts and exact-value patterns; learns after every move)";
        if (sizeAwareLearning()) return "relative relationship learner (v13; shared base + tile-size effects; combination adjustments; " + (previewLearning()?"spawn-checked two-slide preview":"preview off") + ")";
        if (relative != null) return "relative relationship learner (v12; " + (relative.contextualNeighbours()?"experimental contextual neighbours; ":"") + (previewLearning() ? "bounded two-slide preview" : "preview off") + ")";
        if (eventReplayRevision()) return "interpretable learner with direct event replay (v11; no complete-game return targets)";
        if (scoreFeedback != null) return boundedScoreFeedback() ? "interpretable ranking with bounded outcome sampling (v10)" : "interpretable ranking with observed score feedback (v9)";
        if (modern) return preview == null ? "interpretable learner (v8, preview off)" : "interpretable learner with lightweight preview (v8)";
        return outcomeReplay != null ? "relational ranking with outcome replay (v7)" : relations != null ? "relational ranking with lifetime replay (v6)" : stable ? "stable lifetime replay (v5)" : "legacy replay";
    }
    public AdditiveModel.Evaluation explain(Board board, Direction direction) {
        if (kind != Kind.INTERPRETABLE) throw new IllegalStateException("Neural checkpoints have no named contributions");
        if (relative != null) return relative.explain(board,direction);
        var base = additive.explain(board, direction);
        if (relations == null) return base;
        List<AdditiveModel.Contribution> contributions = new ArrayList<>(base.contributions());
        contributions.addAll(relations.explain(board, direction));
        if (preview != null) contributions.addAll(preview.explain(board, direction));
        if (terminalBoundEnabled()) {
            var facts = additive.facts(board.cells(), direction.ordinal());
            double raw = contributions.stream().mapToDouble(AdditiveModel.Contribution::points).sum();
            double bounded = terminalBound(raw / SCORE_SCALE, facts) * SCORE_SCALE;
            contributions.add(new AdditiveModel.Contribution("Known end-of-game bound", BoardFacts.Group.SPAWN,
                    facts.guaranteedTerminal() ? String.format(Locale.ROOT, "Every possible next tile ends the game; at most %.0f remaining points", facts.immediate())
                            : "Some next-tile outcomes allow further play; no bound applied", bounded - raw));
        }
        return new AdditiveModel.Evaluation(direction, contributions.stream().mapToDouble(AdditiveModel.Contribution::points).sum(), List.copyOf(contributions));
    }
    private double[] predict(byte[] cells, boolean delayed) {
        if (online14 != null) {
            double[] result = additive.predict(cells);
            for (int a = 0; a < 4; a++) if (Double.isFinite(result[a])) result[a] += relations.predict(cells, a) + (preview == null ? 0 : preview.predict(cells, a));
            return result;
        }
        if (relative != null) return (delayed ? relativeTarget : relative).predict(cells);
        if (kind == Kind.NEURAL) return (delayed ? target : online).predict(cells);
        double[] result = (delayed ? additiveTarget : additive).predict(cells);
        if (relations != null) for (int a = 0; a < 4; a++) if (Double.isFinite(result[a]))
            result[a] += (delayed ? relationsTarget : relations).predict(cells, a);
        if (preview != null) for (int a = 0; a < 4; a++) if (Double.isFinite(result[a])) result[a] += (delayed ? previewTarget : preview).predict(cells, a);
        if (terminalBoundEnabled()) for (int a = 0; a < 4; a++) if (Double.isFinite(result[a]))
            result[a] = terminalBound(result[a], additive.facts(cells, a));
        return result;
    }
    private static double terminalBound(double value, BoardFacts.Action facts) {
        // A rule-derived ceiling, not an added immediate-score preference. Zero initialization stays neutral.
        return facts.guaranteedTerminal() ? Math.max(0, Math.min(value, facts.immediate() / SCORE_SCALE)) : value;
    }
    public double loss() { return online14 != null ? online14.meanAbsoluteError() : loss; }
    public double epsilon() { if (online14 != null) return 0; return exploration == null ? Math.max(outcomeLearning() ? .01 : .05, 1.0 - steps / 100_000.0) : exploration.probability(steps); }
    public void beginEpisode() { if (exploration != null) exploration.begin(steps); }
    public ExplorationSchedule.Report explorationReport() { return exploration == null ? ExplorationSchedule.Report.legacy() : exploration.report(); }
    public int replaySize() { return stable ? stableReplay.recentSize() : replay.size(); }
    public int lifetimeReplaySize() { return stable ? stableReplay.lifetimeSize() : 0; }
    public long experiencesSeen() { return stable ? stableReplay.seen() : steps; }

    public int trainingAction(Board board) {
        return trainingDecision(board).action();
    }
    public record Decision(int action, boolean exploratory, double prediction, boolean deviation) {
        public Decision(int action, boolean exploratory) { this(action, exploratory, Double.NaN, false); }
    }
    public Decision trainingDecision(Board board) {
        int mask = board.legalMask();
        if (mask == 0) return new Decision(-1, false);
        if (online14 != null) {
            // No deliberate exploration: new tiles already vary every game. Ties are broken randomly.
            double[] values = predict(board.cells(), false);
            int action = randomAction(bestMask(values, mask), random);
            return new Decision(action, false, values[action] * SCORE_SCALE, false);
        }
        if (modern) {
            double[] values = predict(board.cells(), false);
            boolean explore = exploration == null ? random.nextDouble() < epsilon() : exploration.explore(steps);
            int action = explore ? randomAction(mask, random) : select(values, mask, board.cells(), random);
            boolean deviation = explore && (bestMask(values, mask) & (1 << action)) == 0;
            if (exploration != null) exploration.selected(explore, deviation);
            return new Decision(action, explore, values[action] * SCORE_SCALE, deviation);
        }
        if (random.nextDouble() < epsilon()) return new Decision(randomAction(mask, random), true);
        return new Decision(action(board, random), false);
    }
    /** A frozen policy uses the caller's RNG; it never advances the learner's training RNG. */
    public int action(Board board, RandomSource choices) {
        int mask = board.legalMask();
        if (mask == 0) return -1;
        return select(predict(board.cells(), false), mask, board.cells(), choices);
    }
    public int bestMask(Board board) {
        int legal = board.legalMask();
        return legal == 0 ? 0 : bestMask(predict(board.cells(), false), legal);
    }
    private int select(double[] values, int mask, byte[] cells, RandomSource choices) {
        // Keep the original neural policy reproducible when loading historical neural checkpoints.
        return kind == Kind.NEURAL ? best(values, mask, Arrays.hashCode(cells)) : randomAction(bestMask(values, mask), choices);
    }
    private static int bestMask(double[] values, int legal) {
        double max = Double.NEGATIVE_INFINITY; int mask = 0;
        for (int a = 0; a < 4; a++) if ((legal & (1 << a)) != 0) {
            if (!Double.isFinite(values[a])) throw new IllegalStateException("Non-finite legal action value");
            if (values[a] > max) { max = values[a]; mask = 0; }
            if (values[a] == max) mask |= 1 << a;
        }
        return mask;
    }
    public double[] predictions(Board board) {
        double[] values = predict(board.cells(), false);
        for (int a = 0; a < 4; a++) values[a] *= SCORE_SCALE;
        return values;
    }
    public static int randomAction(int mask, RandomSource random) {
        if (mask == 0) throw new IllegalArgumentException("No legal actions");
        int selected = random.nextInt(Integer.bitCount(mask));
        for (int a = 0; a < 4; a++) if ((mask & (1 << a)) != 0 && selected-- == 0) return a;
        throw new AssertionError();
    }
    static int best(double[] values, int mask, int tieSeed) {
        double max = Double.NEGATIVE_INFINITY;
        int count = 0;
        int[] tied = new int[4];
        for (int a = 0; a < 4; a++) {
            if ((mask & (1 << a)) == 0) continue;
            if (values[a] > max) { max = values[a]; count = 0; }
            if (values[a] == max) tied[count++] = a;
        }
        if (count == 0) throw new IllegalStateException("No finite legal action value");
        return tied[Math.floorMod(tieSeed, count)];
    }

    /** V14: one update of (cells, action) toward points + best value on the next board (0 when the game is over). */
    private void observeOnline(byte[] cells, int action, long points, Board after) {
        double target = points / SCORE_SCALE;
        int legal = after.legalMask();
        if (legal != 0) {
            double[] next = predict(after.cells(), false); double best = Double.NEGATIVE_INFINITY;
            for (int a = 0; a < 4; a++) if ((legal & (1 << a)) != 0) best = Math.max(best, next[a]);
            target += best;
        }
        online14.update(cells, action, target - predict(cells, false)[action]);
        steps++;
    }
    /** Test hook: a v14 update with explicit points. */
    void observeForCheck(Board before, int action, long points, Board after) {
        if (online14 == null) throw new IllegalStateException("V14 only"); observeOnline(before.cells(), action, points, after);
    }
    public void observe(Board before, int action, Board after) {
        if (online14 != null) { observeOnline(before.cells(), action, after.score() - before.score(), after); return; }
        if (stable) { steps++; return; }
        replay.add(new ReplayBuffer.Experience(before.cells(), action,
                (after.score() - before.score()) / SCORE_SCALE, after.cells(), after.legalMask()));
        steps++;
        if (replay.size() < 256 || steps % 8 != 0) return;
        int batch = 16;
        byte[][] boards = new byte[batch][];
        int[] actions = new int[batch];
        double[] targets = new double[batch];
        for (int i = 0; i < batch; i++) {
            ReplayBuffer.Experience e = replay.sample(random);
            boards[i] = e.before();
            actions[i] = e.action();
            targets[i] = e.reward();
            if (e.nextMask() != 0) {
                int nextAction = select(predict(e.after(), false), e.nextMask(), e.after(), random);
                targets[i] += predict(e.after(), true)[nextAction];
            }
        }
        fit(boards, actions, targets, 1);
    }

    /**
     * Turns a completed trajectory into score transitions, then trains only on batches
     * mixed across recent games and a uniform lifetime reservoir.
     */
    public void completeEpisode(byte[][] boards, int[] actions, long[] scoresBefore, long finalScore, int game) {
        completeEpisode(boards, actions, scoresBefore, finalScore, game, null, null);
    }
    public void completeEpisode(byte[][] boards, int[] actions, long[] scoresBefore, long finalScore, int game,
                                boolean[] exploratory, double[] recordedPredictions) {
        if (!stable) throw new IllegalStateException("Completed trajectories belong to the stable learner");
        if (boards.length == 0 || actions.length != boards.length || scoresBefore.length != boards.length || game < 1)
            throw new IllegalArgumentException("Invalid completed trajectory");
        if (exploratory != null && exploratory.length != boards.length || recordedPredictions != null && recordedPredictions.length != boards.length)
            throw new IllegalArgumentException("Invalid trajectory observations");
        boolean clean = scoreFeedback != null && exploration != null && exploration.observedReturnEligible()
                && exploratory != null && recordedPredictions != null;
        if (clean) for (int i = 0; i < boards.length; i++) clean &= !exploratory[i] && Double.isFinite(recordedPredictions[i]);
        int[] starts = scoreFeedback == null ? null : new int[boards.length];
        int boundaries = 0;
        if (starts != null) for (int i = 0; i < boards.length; i++) {
            // Missing provenance is treated conservatively: only one-step sequences are usable.
            boolean boundary = exploratory == null || exploratory[i];
            starts[i] = boundary ? i : i == 0 ? 0 : starts[i - 1];
            if (boundary && i > 0) boundaries++;
        }
        long previous = -1;
        var trajectory = outcomeReplay == null && events == null ? null : new StableReplayBuffer.Experience[boards.length];
        for (int t = 0; t < boards.length; t++) {
            if (scoresBefore[t] < previous || scoresBefore[t] > finalScore)
                throw new IllegalArgumentException("Invalid trajectory scores");
            int legal = Board.fromCells(boards[t]).legalMask();
            if ((legal & (1 << actions[t])) == 0) throw new IllegalArgumentException("Invalid trajectory action");
            previous = scoresBefore[t];
            int end = t + 1;
            long endScore = end == boards.length ? finalScore : scoresBefore[end];
            byte[] after = end == boards.length ? boards[boards.length - 1] : boards[end];
            int nextMask = end == boards.length ? 0 : Board.fromCells(after).legalMask();
            var experience = new StableReplayBuffer.Experience(game, boards[t], actions[t],
                    (endScore - scoresBefore[t]) / SCORE_SCALE, after, nextMask);
            stableReplay.add(experience);
            if (trajectory != null) trajectory[t] = experience;
        }
        if (outcomeReplay != null && scoreFeedback == null) outcomeReplay.add(finalScore, trajectory);
        if (events != null) collectEvents(trajectory, starts);
        if (scoreFeedback != null) scoreFeedback.separated(boundaries);
        if (clean) scoreFeedback.record(game, scoresBefore, finalScore, recordedPredictions);
        ObservedGame observed = clean && scoreFeedback.observedReturns ? new ObservedGame(trajectory, scoresBefore, finalScore) : null;
        int batches = Math.max(1, (boards.length + UPDATES_PER_MOVES - 1) / UPDATES_PER_MOVES);
        for (int i = 0; i < batches; i++)
            trainStableBatch(observed != null && scoreFeedback.includeReturns(i, batches) ? observed : null);
        if (exploration != null) exploration.finish(boards.length);
    }

    private double transitionTarget(StableReplayBuffer.Experience move) {
        if (move.nextMask() == 0) return move.reward();
        int next = best(predict(move.after(), false), move.nextMask(), Arrays.hashCode(move.after()));
        return move.reward() + predict(move.after(), true)[next];
    }
    private void collectEvents(StableReplayBuffer.Experience[] trajectory, int[] starts) {
        if (starts == null) events.addRecent(trajectory); else events.addRecent(trajectory, starts);
        // Only a bounded set gets extra evaluation: score peaks and evenly spaced actual decisions.
        PriorityQueue<Integer> rewards = new PriorityQueue<>(Comparator.comparingDouble(i -> trajectory[i].reward()));
        for (int i = 0; i < trajectory.length; i++) if (trajectory[i].reward() > 0) { rewards.add(i); if (rewards.size() > 4) rewards.remove(); }
        List<Integer> peaks = new ArrayList<>(rewards); peaks.sort(Comparator.comparingDouble((Integer i) -> trajectory[i].reward()).reversed());
        for (int index : peaks) {
            var move = trajectory[index]; double error = transitionTarget(move) - predict(move.before(), false)[move.action()];
            events.addEvent(trajectory, index, error, true, starts == null ? 0 : starts[index]);
        }
        record Candidate(int index, double error) {}
        List<Candidate> candidates = new ArrayList<>();
        int count = Math.min(32, trajectory.length);
        for (int i = 0; i < count; i++) {
            int index = count == 1 ? 0 : (int) ((long) i * (trajectory.length - 1) / (count - 1));
            var move = trajectory[index]; candidates.add(new Candidate(index, transitionTarget(move) - predict(move.before(), false)[move.action()]));
        }
        candidates.sort(Comparator.comparingDouble((Candidate c) -> Math.abs(c.error)).reversed());
        int positive = 0, negative = 0;
        for (Candidate candidate : candidates) {
            if (candidate.error > 0 && positive++ < 2 || candidate.error < 0 && negative++ < 2)
                events.addEvent(trajectory, candidate.index, candidate.error, false, starts == null ? 0 : starts[candidate.index]);
        }
    }

    private record ObservedGame(StableReplayBuffer.Experience[] moves, long[] scoresBefore, long finalScore) {}
    private void trainStableBatch(ObservedGame observed) {
        int batch = Math.min(STABLE_BATCH, stableReplay.recentSize());
        if (batch == 0) return;
        byte[][] boards = new byte[batch][];
        int[] actions = new int[batch];
        double[] targets = new double[batch];
        double[] importance = new double[batch]; Arrays.fill(importance, 1);
        EventReplay.Sample[] eventSamples = modern ? new EventReplay.Sample[batch] : null;
        boolean[] terminals = modern ? new boolean[batch] : null;
        Map<Integer, Integer> perGame = new HashMap<>();
        int returnCount = observed == null ? 0 : Math.min(observed.moves.length, Math.min(ScoreFeedback.RETURN_SAMPLES, batch / 4));
        for (int i = 0; i < batch; i++) {
            if (i < returnCount) {
                // Stratify over the just-completed NONE game; actual score targets expire at this boundary.
                int lo = (int) ((long) i * observed.moves.length / returnCount);
                int hi = (int) ((long) (i + 1) * observed.moves.length / returnCount);
                int index = lo + random.nextInt(hi - lo); var move = observed.moves[index];
                boards[i] = move.before(); actions[i] = move.action();
                targets[i] = (observed.finalScore - observed.scoresBefore[index]) / SCORE_SCALE;
                terminals[i] = move.nextMask() == 0; scoreFeedback.sampledReturn(); continue;
            }
            if (events != null && events.available() && i >= batch - Math.min(2, batch / 4)) {
                boolean direct = scoreFeedback != null && scoreFeedback.eventAnchors && i == batch - Math.min(2, batch / 4);
                var sample = events.sample(random, direct); var move = sample.moves()[sample.index()];
                if (direct && sample.bucket() >= 0) scoreFeedback.sampledAnchor();
                boards[i] = move.before(); actions[i] = move.action(); targets[i] = sequenceTarget(sample.moves(), sample.index());
                importance[i] = sample.importance(); eventSamples[i] = sample; terminals[i] = move.nextMask() == 0; continue;
            }
            // Keep most of each batch anchored in recent and lifetime one-step experience.
            if (scoreFeedback == null && outcomeReplay != null && outcomeReplay.size() > 0 && i >= batch - Math.min(2, batch / 4)) {
                var sample = outcomeReplay.sample(random);
                var selected = sample.episode().moves()[sample.index()];
                boards[i] = selected.before(); actions[i] = selected.action();
                targets[i] = sequenceTarget(sample.episode().moves(), sample.index());
                importance[i] = sample.importance();
                continue;
            }
            StableReplayBuffer.Experience selected = null;
            for (int attempt = 0; attempt < 16; attempt++) {
                boolean lifetime = stableReplay.lifetimeSize() > 0 && (i & 1) == 0;
                StableReplayBuffer.Experience candidate = lifetime
                        ? stableReplay.sampleLifetime(random) : stableReplay.sampleRecent(random);
                if (candidate == null) candidate = lifetime
                        ? stableReplay.sampleRecent(random) : stableReplay.sampleLifetime(random);
                selected = candidate;
                if (perGame.getOrDefault(candidate.game(), 0) < 2) break;
            }
            perGame.merge(selected.game(), 1, Integer::sum);
            boards[i] = selected.before(); actions[i] = selected.action(); targets[i] = selected.reward();
            if (modern) terminals[i] = selected.nextMask() == 0;
            if (selected.nextMask() != 0) {
                int nextAction = best(predict(selected.after(), false), selected.nextMask(), Arrays.hashCode(selected.after()));
                targets[i] += predict(selected.after(), true)[nextAction];
            }
        }
        double[] residuals = modern ? new double[batch] : null;
        double batchLoss = relative != null ? relative.fit(boards, actions, targets, importance, residuals)
                : relations == null ? additive.fitStable(boards, actions, targets)
                : additive.fitContextual(boards, actions, targets, relations, importance, preview, residuals);
        if (modern) for (int i = 0; i < batch; i++) {
            if (eventSamples[i] != null) events.refresh(eventSamples[i], residuals[i]);
            double error = residuals[i]; measuredErrors++;
            if (error > 0) positiveErrors++; if (error < 0) negativeErrors++;
            meanAbsoluteError = measuredErrors == 1 ? Math.abs(error) : meanAbsoluteError * .999 + Math.abs(error) * .001;
            if (terminals[i]) terminalAbsoluteError = terminalAbsoluteError * .99 + Math.abs(error) * .01;
        }
        loss = updates() == 1 ? batchLoss : loss * .99 + batchLoss * .01;
        if (relative != null) {
            if (updates() == 1 || updates() % 128 == 0) relativeTarget.copyWeightsFrom(relative);
        } else if (relations != null) {
            if (updates() == 1 || updates() % 128 == 0) {
                additiveTarget.copyWeightsFrom(additive); relationsTarget.copyWeightsFrom(relations);
                if (preview != null) previewTarget.copyWeightsFrom(preview);
            }
        } else if (updates() == 1) {
            additiveTarget.copyWeightsFrom(additive);
        } else {
            additiveTarget.blendWeightsFrom(additive, TARGET_BLEND);
        }
    }
    /** A bounded score backup. Cut the trace when recorded play disagrees with today's greedy policy. */
    double sequenceTarget(StableReplayBuffer.Experience[] moves, int start) {
        int end = Math.min(moves.length, start + OutcomeReplay.HORIZON);
        double value = 0, trace = 1;
        for (int t = start; t < end; t++) {
            var move = moves[t];
            value += trace * move.reward();
            if (move.nextMask() == 0) break;
            double[] policy = predict(move.after(), false), delayed = predict(move.after(), true);
            int greedy = best(policy, move.nextMask(), Arrays.hashCode(move.after()));
            value += trace * delayed[greedy];
            if (t + 1 == end || (bestMask(policy, move.nextMask()) & (1 << moves[t + 1].action())) == 0) break;
            trace *= .9;
            value -= trace * delayed[moves[t + 1].action()];
        }
        return value;
    }
    /** Compatibility hook for checkpoints that used completed-game return targets. */
    public void learnReturns(byte[][] boards, int[] actions, double[] remainingScores, double weight) {
        if (stable) throw new IllegalStateException("Stable learners use score transitions only");
        if (boards.length == 0 || actions.length != boards.length || remainingScores.length != boards.length)
            throw new IllegalArgumentException("Invalid return batch");
        double[] targets = remainingScores.clone();
        for (int i = 0; i < targets.length; i++) {
            if (!Double.isFinite(targets[i]) || targets[i] < 0) throw new IllegalArgumentException("Invalid remaining score");
            targets[i] /= SCORE_SCALE;
        }
        fit(boards, actions, targets, weight);
    }
    private void fit(byte[][] boards, int[] actions, double[] targets, double weight) {
        double batchLoss = kind == Kind.NEURAL ? online.fit(boards, actions, targets, weight) : additive.fit(boards, actions, targets, weight);
        loss = updates() == 1 ? batchLoss : loss * 0.99 + batchLoss * 0.01;
        if (updates() % 250 == 0) {
            if (kind == Kind.NEURAL) target.copyWeightsFrom(online); else additiveTarget.copyWeightsFrom(additive);
        }
    }

    public void write(DataOutputStream out) throws IOException {
        if (online14 != null) { writeOnline(out); return; }
        if (relative != null) { writeRelative(out); return; }
        out.writeInt(kind.ordinal());
        out.writeBoolean(stable);
        out.writeBoolean(relations != null);
        out.writeBoolean(outcomeReplay != null);
        out.writeLong(random.state());
        out.writeLong(steps);
        out.writeDouble(loss);
        if (kind == Kind.NEURAL) { online.write(out); target.write(out); }
        else {
            additive.write(out, stable); additiveTarget.write(out, false);
            if (relations != null) { relations.write(out); relationsTarget.write(out); }
        }
        if (stable) stableReplay.write(out); else replay.write(out);
        if (outcomeReplay != null) outcomeReplay.write(out);
        out.writeBoolean(modern);
        if (modern) {
            out.writeBoolean(knownTerminalBound); out.writeBoolean(preview != null);
            if (preview != null) { preview.write(out); previewTarget.write(out); }
            out.writeBoolean(events != null); if (events != null) events.write(out);
            out.writeBoolean(exploration != null); if (exploration != null) exploration.write(out);
            out.writeLong(measuredErrors); out.writeLong(positiveErrors); out.writeLong(negativeErrors);
            out.writeDouble(meanAbsoluteError); out.writeDouble(terminalAbsoluteError);
            out.writeBoolean(scoreFeedback != null); if (scoreFeedback != null) scoreFeedback.write(out);
        }
    }
    /** Test/compatibility writer for checkpoint formats 1-4. */
    public void writeLegacy(DataOutputStream out) throws IOException {
        if (stable) throw new IllegalStateException("Stable learners require checkpoint format 5");
        out.writeInt(kind.ordinal());
        out.writeLong(random.state());
        out.writeLong(steps);
        out.writeDouble(loss);
        if (kind == Kind.NEURAL) { online.write(out); target.write(out); }
        else { additive.write(out); additiveTarget.write(out); }
        replay.write(out);
    }
    public static Learner read(DataInputStream in) throws IOException {
        return read(in, 14);
    }
    public static Learner read(DataInputStream in, int checkpointVersion) throws IOException {
        int kind = in.readInt();
        if ((kind == 3 || kind == 4) && checkpointVersion >= 14) return readOnline(in, kind == 3);
        if (kind == 2 && checkpointVersion >= 12) {
            var learner=readRelative(in);
            if(learner.sizeAwareLearning()&&checkpointVersion<13)throw new IOException("Size-aware vocabulary requires checkpoint version 13");
            return learner;
        }
        if (kind < 0 || kind >= Kind.values().length) throw new IOException("Unknown learner kind");
        if (kind == Kind.INTERPRETABLE.ordinal() && checkpointVersion < 3)
            throw new IOException("This checkpoint uses the old immediate-score policy. Start a new interpretable run; its weights cannot be resumed under the fully learned policy.");
        boolean stable = checkpointVersion >= 5 && in.readBoolean();
        boolean relational = checkpointVersion >= 6 && in.readBoolean();
        boolean outcome = checkpointVersion >= 7 && in.readBoolean();
        if (stable && kind != Kind.INTERPRETABLE.ordinal()) throw new IOException("Only interpretable models support stable learning");
        if (relational && !stable) throw new IOException("Relational models require stable replay");
        if (outcome && !relational) throw new IOException("Outcome replay requires relational learning");
        Learner learner = read(in, Kind.values()[kind], stable, relational);
        if (outcome) learner.outcomeReplay = OutcomeReplay.read(in);
        if (checkpointVersion >= 8 && in.readBoolean()) {
            if (!relational) throw new IOException("Version 8 requires relational learning");
            learner.modern = true; learner.knownTerminalBound = in.readBoolean();
            if (in.readBoolean()) { var cache = new PreviewModel.Cache(); learner.preview = PreviewModel.read(in, cache); learner.previewTarget = PreviewModel.read(in, cache); }
            if (in.readBoolean()) learner.events = EventReplay.read(in);
            if (learner.events != null && learner.outcomeReplay != null || learner.events == null && learner.outcomeReplay == null) throw new IOException("Invalid replay configuration");
            if (in.readBoolean()) learner.exploration = ExplorationSchedule.read(in, checkpointVersion);
            learner.measuredErrors = in.readLong(); learner.positiveErrors = in.readLong(); learner.negativeErrors = in.readLong();
            learner.meanAbsoluteError = in.readDouble(); learner.terminalAbsoluteError = in.readDouble();
            if (checkpointVersion >= 10 && in.readBoolean()) learner.scoreFeedback = ScoreFeedback.read(in, checkpointVersion);
            if (learner.measuredErrors < 0 || learner.positiveErrors < 0 || learner.negativeErrors < 0 || learner.positiveErrors + learner.negativeErrors > learner.measuredErrors
                    || !Double.isFinite(learner.meanAbsoluteError) || learner.meanAbsoluteError < 0 || !Double.isFinite(learner.terminalAbsoluteError) || learner.terminalAbsoluteError < 0) throw new IOException("Invalid error measurements");
        }
        return learner;
    }
    private void writeOnline(DataOutputStream out) throws IOException {
        out.writeInt(preview != null ? 3 : 4); // v14 payload: 3 = early v14 with preview, 4 = v14 without preview
        out.writeLong(random.state()); out.writeLong(steps);
        additive.write(out, false); relations.write(out); if (preview != null) preview.write(out); online14.write(out);
    }
    private static Learner readOnline(DataInputStream in, boolean withPreview) throws IOException {
        Learner learner = new Learner(); learner.kind = Kind.INTERPRETABLE;
        learner.random = new RandomSource(in.readLong()); learner.steps = in.readLong();
        if (learner.steps < 0) throw new IOException("Invalid v14 learner state");
        learner.factCache14 = new BoardFacts.Cache();
        learner.additive = AdditiveModel.read(in, learner.factCache14, false);
        learner.relations = RelationalModel.read(in, new RelationalModel.Cache(true));
        learner.preview = withPreview ? PreviewModel.read(in, new PreviewModel.Cache()) : null;
        learner.replay = new ReplayBuffer();
        learner.online14 = new OnlineTraining(learner.additive, learner.factCache14, learner.relations, learner.preview);
        learner.online14.read(in);
        return learner;
    }
    private void writeRelative(DataOutputStream out) throws IOException {
        out.writeInt(2); // New model payload; legacy payloads retain their exact layout.
        out.writeLong(random.state());out.writeLong(steps);out.writeDouble(loss);
        relative.write(out);relativeTarget.write(out);stableReplay.write(out);
        out.writeBoolean(events!=null);if(events!=null) events.write(out);
        out.writeBoolean(exploration!=null);if(exploration!=null) exploration.write(out);
        scoreFeedback.write(out);
        out.writeLong(measuredErrors);out.writeLong(positiveErrors);out.writeLong(negativeErrors);
        out.writeDouble(meanAbsoluteError);out.writeDouble(terminalAbsoluteError);
    }
    private static Learner readRelative(DataInputStream in) throws IOException {
        Learner learner=new Learner();learner.kind=Kind.INTERPRETABLE;learner.stable=true;learner.modern=true;
        learner.random=new RandomSource(in.readLong());learner.steps=in.readLong();learner.loss=in.readDouble();
        var cache=new RelativeFeatures.Cache();learner.relative=RelativeModel.read(in,cache);learner.relativeTarget=RelativeModel.read(in,learner.relative.cache());
        if(learner.relative.cache().vocabulary!=learner.relativeTarget.cache().vocabulary)throw new IOException("Inconsistent relative vocabularies");
        if(learner.relative.previewEnabled()!=learner.relativeTarget.previewEnabled()) throw new IOException("Inconsistent preview options");
        learner.stableReplay=StableReplayBuffer.read(in);
        if(in.readBoolean()) learner.events=EventReplay.read(in);
        if(in.readBoolean()) learner.exploration=ExplorationSchedule.read(in,12);
        learner.scoreFeedback=ScoreFeedback.read(in,12);
        learner.measuredErrors=in.readLong();learner.positiveErrors=in.readLong();learner.negativeErrors=in.readLong();
        learner.meanAbsoluteError=in.readDouble();learner.terminalAbsoluteError=in.readDouble();
        if(learner.steps<0||!Double.isFinite(learner.loss)||learner.loss<0||learner.scoreFeedback.observedReturns
                ||learner.measuredErrors<0||learner.positiveErrors<0||learner.negativeErrors<0||learner.positiveErrors+learner.negativeErrors>learner.measuredErrors
                ||!Double.isFinite(learner.meanAbsoluteError)||learner.meanAbsoluteError<0||!Double.isFinite(learner.terminalAbsoluteError)||learner.terminalAbsoluteError<0)
            throw new IOException("Invalid relative learner state");
        return learner;
    }
    public static Learner readLegacy(DataInputStream in) throws IOException { return read(in, Kind.NEURAL, false, false); }
    private static Learner read(DataInputStream in, Kind kind, boolean stable, boolean relational) throws IOException {
        Learner learner = new Learner();
        learner.kind = kind;
        learner.stable = stable;
        learner.random = new RandomSource(in.readLong());
        learner.steps = in.readLong();
        learner.loss = in.readDouble();
        if (learner.steps < 0 || !Double.isFinite(learner.loss) || learner.loss < 0) throw new IOException("Invalid learner state");
        if (kind == Kind.NEURAL) { learner.online = Network.read(in); learner.target = Network.read(in); }
        else {
            BoardFacts.Cache cache = new BoardFacts.Cache();
            learner.additive = AdditiveModel.read(in, cache, stable);
            learner.additiveTarget = AdditiveModel.read(in, cache);
            if (relational) {
                RelationalModel.Cache relationalCache = new RelationalModel.Cache();
                learner.relations = RelationalModel.read(in, relationalCache);
                learner.relationsTarget = RelationalModel.read(in, relationalCache);
            }
        }
        if (stable) learner.stableReplay = StableReplayBuffer.read(in);
        else learner.replay = ReplayBuffer.read(in);
        return learner;
    }
}
