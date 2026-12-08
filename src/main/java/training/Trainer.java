package training;

import game.Board;
import game.Direction;
import game.RandomSource;
import learning.Learner;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class Trainer {
    public record Snapshot(int completed, int requested, int total, double epsilon, double loss,
                           double recentAverage, long millis, List<TrainingState.GameResult> games,
                           List<TrainingState.Evaluation> evaluations, List<LearningInsights.Snapshot> insights,
                           List<OutcomeReview.Summary> reviews, boolean reviewEnabled, Learner.Kind kind, String status, String outcomeStatus, long observedMoves) {}

    private Trainer() {}

    public static void requireNewDirectory(Path directory) throws IOException {
        if (Files.exists(directory)) {
            try (var entries = Files.list(directory)) {
                if (entries.findAny().isPresent()) throw new IOException("Choose an empty output folder, or resume its latest.model");
            }
        }
        Files.createDirectories(directory);
    }

    public static Path directoryOf(Path model) {
        Path parent = model.toAbsolutePath().normalize().getParent();
        return parent.getFileName().toString().equals("checkpoints") ? parent.getParent() : parent;
    }

    /** Preserve the source run and all learned parameters; measure the changed policy before continuing. */
    public static TrainingState upgrade(Path model, Path directory) throws IOException {
        return upgrade(model, directory, Learner.Options.defaults());
    }
    public static TrainingState upgrade(Path model, Path directory, Learner.Options options) throws IOException {
        TrainingState state = Checkpoint.load(model);
        state.learner.upgradeCurrent(state.games.stream().mapToInt(TrainingState.GameResult::moves).toArray(),
                state.games.stream().mapToLong(TrainingState.GameResult::score).toArray(), options);
        requireNewDirectory(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("training.lock"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Another trainer is using this output folder");
            int game = state.games.size();
            if (!state.evaluations.isEmpty() && state.evaluations.get(state.evaluations.size() - 1).game() == game)
                state.evaluations.remove(state.evaluations.size() - 1);
            if (!state.insights.isEmpty() && state.insights.get(state.insights.size() - 1).game() == game)
                state.insights.remove(state.insights.size() - 1);
            state.bestEvaluation = -1;
            evaluate(state);
            save(state, directory, true);
            Files.writeString(directory.resolve("upgrade.txt"), "Upgraded from " + model.toAbsolutePath().normalize()
                    + " after " + game + " games. Weights, optimizer, lifetime/recent replay, and training RNGs retained.\n"
                    + "Version 8 settings: " + options + ". New preview contributions start at zero.\n"
                    + "The upgrade-boundary evaluation measures the new policy; earlier evaluations use the original policy.\n"
                    + "Existing trajectory evidence is retained within the recent capacity; event windows build from subsequent games.\n");
            return state;
        }
    }

    /** Fork a v8 checkpoint without changing its weights, then improve which retained events are sampled. */
    public static TrainingState upgradeEventReplay(Path model, Path directory) throws IOException {
        return upgradeEventReplay(model, directory, true);
    }
    public static TrainingState upgradeEventReplay(Path model, Path directory, boolean reviewEnabled) throws IOException {
        TrainingState state = Checkpoint.load(model);
        state.learner.upgradeEventReplay();
        state.reviewEnabled = reviewEnabled;
        requireNewDirectory(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("training.lock"), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) throw new IOException("Another trainer is using this output folder");
            if (!state.evaluations.isEmpty()) state.bestEvaluation = state.evaluations.get(state.evaluations.size() - 1).mean();
            save(state, directory, true);
            Files.writeString(directory.resolve("event-upgrade.txt"), "Direct-event revision forked from "
                    + model.toAbsolutePath().normalize() + " after " + state.games.size() + " games.\n"
                    + "All weights, optimizer state, replay, histories, and RNGs were retained.\n"
                    + "One event slot now samples the actual retained event; the other samples preparation.\n"
                    + "Preparation sequences stop at recorded exploratory decisions.\n"
                    + "No complete-game return targets, strategy rewards, or terminal penalties were enabled.\n");
            return state;
        }
    }

    public static void run(TrainingState state, Path directory, int requested, AtomicBoolean stop,
                           Consumer<Snapshot> progress) throws IOException {
        if (requested < 1) throw new IllegalArgumentException("Games must be positive");
        if ((long) state.games.size() + requested > 2_000_000) throw new IllegalArgumentException("A run supports at most 2,000,000 games");
        Files.createDirectories(directory);
        try (FileChannel channel = FileChannel.open(directory.resolve("training.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            FileLock lock;
            try { lock = channel.tryLock(); }
            catch (java.nio.channels.OverlappingFileLockException e) { lock = null; }
            if (lock == null) throw new IOException("Another trainer is using this output folder");
            try (FileLock held = lock) {
                // Check after acquiring the lock: a previously loaded resume may now be stale.
                Path latest = directory.resolve("latest.model");
                if (Files.exists(latest)) {
                    TrainingState existing = Checkpoint.load(latest);
                    if (existing.learner.steps() != state.learner.steps() || existing.session != state.session
                            || existing.seed != state.seed || existing.games.size() != state.games.size()
                            || existing.learner.kind() != state.learner.kind() || existing.reviewEnabled != state.reviewEnabled
                            || !existing.learner.learningMethod().equals(state.learner.learningMethod())
                            || !existing.learner.options().equals(state.learner.options())
                            || existing.learner.updates() != state.learner.updates())
                        throw new IOException("Training folder changed. Reload latest.model before resuming");
                }
                int start = state.games.size();
                state.session++;
                long clock = System.nanoTime();
                long previousMillis = state.trainingMillis;
                if (state.evaluations.isEmpty()) {
                    emit(state, 0, requested, "Measuring the starting model and random baseline", progress);
                    boolean improved = evaluate(state);
                    save(state, directory, improved);
                } else if (!Files.exists(latest)) {
                    // A fork starts with this model as its first available candidate.
                    state.bestEvaluation = state.evaluations.get(state.evaluations.size() - 1).mean();
                    save(state, directory, true);
                }
                while (state.games.size() - start < requested && !stop.get()) {
                    long seed = state.gameRandom.nextLong();
                    RandomSource random = new RandomSource(seed);
                    Board board = Board.start(random);
                    state.learner.beginEpisode();
                    double epsilon = state.learner.epsilon();
                    int exploratorySelections = 0, exploratoryDeviations = 0;
                    List<OutcomeReview.Step> episode = new ArrayList<>();
                    boolean collectEpisode = state.reviewEnabled || state.learner.stableLearning();
                    while (!board.gameOver()) {
                        var decision = state.learner.trainingDecision(board);
                        int action = decision.action();
                        if (decision.exploratory()) exploratorySelections++;
                        if (decision.deviation()) exploratoryDeviations++;
                        if (collectEpisode) episode.add(new OutcomeReview.Step(board.cells(), action, board.score(),
                                Double.isFinite(decision.prediction()) ? decision.prediction() : state.learner.predictions(board)[action], decision.exploratory()));
                        Board next = board.step(Direction.at(action), random);
                        state.learner.observe(board, action, next);
                        board = next;
                    }
                    if (state.reviewEnabled) state.reviews.finish(state.learner, episode, board.score(), state.games);
                    else if (state.learner.stableLearning()) {
                        byte[][] boards = new byte[episode.size()][]; int[] actions = new int[episode.size()]; long[] scores = new long[episode.size()];
                        boolean[] exploratory = new boolean[episode.size()]; double[] predictions = new double[episode.size()];
                        for (int i = 0; i < episode.size(); i++) {
                            boards[i] = episode.get(i).cells(); actions[i] = episode.get(i).action(); scores[i] = episode.get(i).scoreBefore();
                            exploratory[i] = episode.get(i).exploratory(); predictions[i] = episode.get(i).prediction();
                        }
                        state.learner.completeEpisode(boards, actions, scores, board.score(), state.games.size() + 1, exploratory, predictions);
                    }
                    var explorationReport = state.learner.explorationReport();
                    if (state.learner.currentLearning() && !state.learner.options().explorationGroups())
                        explorationReport = new learning.ExplorationSchedule.Report(learning.ExplorationSchedule.Group.LEGACY, 0, Integer.MAX_VALUE, exploratorySelections, exploratoryDeviations);
                    state.games.add(new TrainingState.GameResult(state.games.size() + 1, state.session,
                            seed, board.score(), board.maxTile(), board.moves(), state.learner.currentLearning() ? exploratorySelections / (double) Math.max(1, board.moves()) : epsilon,
                            state.learner.loss(), explorationReport));
                    state.trainingMillis = previousMillis + (System.nanoTime() - clock) / 1_000_000;
                    int completed = state.games.size() - start;
                    if (state.games.size() % state.evaluateEvery == 0) {
                        emit(state, completed, requested, "Evaluating a frozen model and saving", progress);
                        boolean improved = evaluate(state);
                        save(state, directory, improved);
                    }
                    if (completed % 10 == 0 || completed == requested || stop.get())
                        emit(state, completed, requested, "Training", progress);
                }
                boolean improved = false;
                if (state.evaluations.get(state.evaluations.size() - 1).game() != state.games.size()) {
                    emit(state, state.games.size() - start, requested, "Final evaluation and checkpoint", progress);
                    improved = evaluate(state);
                }
                state.trainingMillis = previousMillis + (System.nanoTime() - clock) / 1_000_000;
                save(state, directory, improved);
                emit(state, state.games.size() - start, requested,
                        stop.get() ? "Stopped safely; completed games saved" : "Complete; checkpoint saved", progress);
            }
        }
    }

    private static void emit(TrainingState state, int completed, int requested, String status, Consumer<Snapshot> progress) {
        progress.accept(new Snapshot(completed, requested, state.games.size(), state.learner.epsilon(),
                state.learner.loss(), state.recentAverage(), state.trainingMillis,
                List.copyOf(state.games), List.copyOf(state.evaluations), List.copyOf(state.insights),
                state.reviews.summaries(), state.reviewEnabled, state.learner.kind(), status, state.learner.outcomeStatus(), state.learner.steps()));
    }

    private static boolean evaluate(TrainingState state) {
        long evaluationSeed = state.seed ^ 0x4556414c55415445L;
        long[] scores = evaluateAgent(state.learner, state.evaluationGames, evaluationSeed);
        long[] baseline = state.evaluations.isEmpty()
                ? evaluateAgent(null, state.evaluationGames, evaluationSeed)
                : state.evaluations.get(0).randomScores();
        TrainingState.Evaluation evaluation = new TrainingState.Evaluation(state.games.size(), scores, baseline);
        state.evaluations.add(evaluation);
        LearningInsights.Snapshot insight = LearningInsights.capture(state.games.size(), state.learner);
        if (insight != null) state.insights.add(insight);
        boolean improved = evaluation.mean() > state.bestEvaluation;
        if (improved) state.bestEvaluation = evaluation.mean();
        return improved;
    }

    /** Evaluation uses its own RNGs and never touches replay, training RNGs, or weights. */
    public static long[] evaluateAgent(Learner learner, int count, long seed) {
        if (count < 1 || count > 10000) throw new IllegalArgumentException("Evaluation games must be 1..10000");
        long[] scores = new long[count];
        RandomSource seeds = new RandomSource(seed);
        for (int i = 0; i < count; i++) scores[i] = evaluateGame(learner, seeds.nextLong());
        return scores;
    }

    private static long evaluateGame(Learner learner, long gameSeed) {
            RandomSource spawn = new RandomSource(gameSeed), actions = new RandomSource(gameSeed ^ 0x414354494f4eL);
            Board board = Board.start(spawn);
            int mask;
            while ((mask = board.legalMask()) != 0) {
                int action = learner == null ? Learner.randomAction(mask, actions) : learner.action(board, actions);
                board = board.step(Direction.at(action), spawn);
            }
            return board.score();
    }

    private static void save(TrainingState state, Path directory, boolean improved) throws IOException {
        Checkpoint.save(directory.resolve("latest.model"), state);
        Checkpoint.save(directory.resolve("checkpoints").resolve(String.format("game-%07d.model", state.games.size())), state);
        if (improved) Checkpoint.save(directory.resolve("best.model"), state);
        ResultsExport.write(directory, state);
    }
}
