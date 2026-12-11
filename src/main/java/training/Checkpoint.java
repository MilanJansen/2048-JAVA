package training;

import game.RandomSource;
import learning.Learner;
import learning.ExplorationSchedule;
import java.io.*;
import java.nio.file.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Versioned, bounded data format (no Java object deserialization). Atomic replacement. */
public final class Checkpoint {
    private static final int MAGIC = 0x32303438, VERSION = 14;
    private Checkpoint() {}

    public static void save(Path path, TrainingState state) throws IOException {
        Path absolute = path.toAbsolutePath();
        Files.createDirectories(absolute.getParent());
        Path temp = Files.createTempFile(absolute.getParent(), ".checkpoint-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                    new GZIPOutputStream(Files.newOutputStream(temp))))) {
                out.writeInt(MAGIC);
                out.writeInt(state.learner.onlineLearning() ? VERSION : state.learner.sizeAwareLearning() ? 13 : state.learner.relativeLearning() ? 12 : 11);
                out.writeLong(state.seed);
                out.writeInt(state.evaluateEvery);
                out.writeInt(state.evaluationGames);
                out.writeLong(state.gameRandom.state());
                out.writeInt(state.session);
                out.writeLong(state.trainingMillis);
                out.writeDouble(state.bestEvaluation);
                state.learner.write(out);
                out.writeInt(state.games.size());
                for (TrainingState.GameResult game : state.games) {
                    out.writeInt(game.game()); out.writeInt(game.session()); out.writeLong(game.seed());
                    out.writeLong(game.score()); out.writeLong(game.maxTile()); out.writeInt(game.moves());
                    out.writeDouble(game.epsilon()); out.writeDouble(game.loss());
                    var report = game.explorationReport();
                    out.writeInt(report.group().ordinal()); out.writeInt(report.activation()); out.writeInt(report.budget());
                    out.writeInt(report.selections()); out.writeInt(report.deviations());
                }
                out.writeInt(state.evaluations.size());
                for (TrainingState.Evaluation evaluation : state.evaluations) {
                    out.writeInt(evaluation.game());
                    for (long[] scores : new long[][] {evaluation.scores(), evaluation.randomScores()}) {
                        out.writeInt(scores.length);
                        for (long score : scores) out.writeLong(score);
                    }
                }
                LearningInsights.write(out, state.insights);
                out.writeBoolean(state.reviewEnabled);
                state.reviews.write(out);
            }
            replace(temp, absolute);
        } finally { Files.deleteIfExists(temp); }
    }

    public static TrainingState load(Path path) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(path))))) {
            if (in.readInt() != MAGIC) throw new IOException("Not a 2048 Lab checkpoint");
            int version = in.readInt();
            if (version < 1 || version > VERSION)
                throw new IOException("Unsupported checkpoint format. Expected 2048 Lab version " + VERSION);
            long seed = in.readLong();
            int every = bounded(in.readInt(), 1, 1_000_000, "evaluation interval");
            int count = bounded(in.readInt(), 1, 10_000, "evaluation games");
            long rng = in.readLong();
            int session = bounded(in.readInt(), 0, 1_000_000, "session");
            long millis = nonnegative(in.readLong());
            double best = in.readDouble();
            if (!Double.isFinite(best) || best < -1) throw new IOException("Invalid best evaluation");
            TrainingState state = new TrainingState(seed, every, count, version == 1 ? Learner.readLegacy(in) : Learner.read(in, version));
            state.gameRandom = new RandomSource(rng);
            state.session = session;
            state.trainingMillis = millis;
            state.bestEvaluation = best;
            int games = bounded(in.readInt(), 0, 2_000_000, "history size");
            for (int i = 0; i < games; i++) {
                int index = bounded(in.readInt(), i + 1, i + 1, "game index");
                int run = bounded(in.readInt(), 1, session, "game session");
                long gameSeed = in.readLong(), score = nonnegative(in.readLong()), tile = nonnegative(in.readLong());
                int moves = bounded(in.readInt(), 0, Integer.MAX_VALUE, "move count");
                double epsilon = in.readDouble(), loss = in.readDouble();
                if (!Double.isFinite(epsilon) || epsilon < 0 || epsilon > 1 || !Double.isFinite(loss) || loss < 0)
                    throw new IOException("Invalid training metrics");
                var report = ExplorationSchedule.Report.legacy();
                if (version >= 8) {
                    var group = ExplorationSchedule.Group.values()[bounded(in.readInt(), 0, ExplorationSchedule.Group.values().length - 1, "exploration group")];
                    int activation = bounded(in.readInt(), 0, Integer.MAX_VALUE, "exploration activation");
                    int budget = bounded(in.readInt(), 0, Integer.MAX_VALUE, "exploration budget");
                    int selections = bounded(in.readInt(), 0, Math.min(budget, moves), "exploration selections");
                    int deviations = bounded(in.readInt(), 0, selections, "exploration deviations");
                    report = new ExplorationSchedule.Report(group, activation, budget, selections, deviations);
                }
                state.games.add(new TrainingState.GameResult(index, run, gameSeed, score, tile, moves, epsilon, loss, report));
            }
            int evaluations = bounded(in.readInt(), 0, games + 1, "evaluation history");
            int previous = -1;
            for (int i = 0; i < evaluations; i++) {
                int game = bounded(in.readInt(), previous + 1, games, "evaluation game");
                previous = game;
                long[][] scores = new long[2][];
                for (int j = 0; j < 2; j++) {
                    bounded(in.readInt(), count, count, "evaluation sample size");
                    scores[j] = new long[count];
                    for (int k = 0; k < count; k++) scores[j][k] = nonnegative(in.readLong());
                }
                state.evaluations.add(new TrainingState.Evaluation(game, scores[0], scores[1]));
            }
            if (version >= 2) state.insights.addAll(LearningInsights.read(in, games, evaluations, version));
            if (state.learner.kind() == Learner.Kind.NEURAL && !state.insights.isEmpty()) throw new IOException("Unexpected neural insight data");
            state.reviewEnabled = version >= 4 && in.readBoolean();
            if (version >= 4) state.reviews = OutcomeReview.read(in, state.games);
            if (in.read() != -1) throw new IOException("Unexpected trailing checkpoint data");
            return state;
        } catch (EOFException e) { throw new IOException("Checkpoint is incomplete or damaged", e); }
    }
    private static int bounded(int value, int min, int max, String what) throws IOException {
        if (value < min || value > max) throw new IOException("Invalid " + what);
        return value;
    }
    private static long nonnegative(long value) throws IOException {
        if (value < 0) throw new IOException("Negative checkpoint metric");
        return value;
    }
    public static void replace(Path temp, Path destination) throws IOException {
        try { Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException e) { Files.move(temp, destination, StandardCopyOption.REPLACE_EXISTING); }
    }
}
