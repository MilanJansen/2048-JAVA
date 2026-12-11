package training;

import game.Board;
import game.RandomSource;
import learning.Learner;
import java.io.*;
import java.util.*;

/** Completed-game diagnostics. Stable runs feed one-step score evidence into diversified replay. */
public final class OutcomeReview {
    public static final int RECENT_GAMES = 32, MAX_STORED_MOVES = 65_536;
    public static final double STRENGTH = .25;
    private static final int BATCH = 16, HIGHLIGHTS = 6;
    public record Step(byte[] cells, int action, long scoreBefore, double prediction, boolean exploratory) {
        public Step { cells = cells.clone(); }
        @Override public byte[] cells() { return cells.clone(); }
        public Board board() { return Board.fromCells(cells); }
    }
    public record Move(int number, Step step, long remaining, double before, double after) {
        public double error() { return remaining - before; }
        public double change() { return after - before; }
    }
    public record Summary(int game, long score, int baselineCount, double baseline, double spread,
                          double priority, int moves, int exploratory, int updates, int replayedGame,
                          double meanError, double meanChange, List<Move> highlights) {
        public Summary { highlights = List.copyOf(highlights); }
        public double deviation() { return score - baseline; }
    }
    private record Episode(int game, long score, double priority, List<Step> steps) {
        private Episode { steps = List.copyOf(steps); }
    }
    private final List<Summary> summaries = new ArrayList<>();
    private final List<Episode> recent = new ArrayList<>();
    private RandomSource random;
    private long updates;
    public OutcomeReview(long seed) { random = new RandomSource(seed ^ 0x524556494557L); }
    public List<Summary> summaries() { return List.copyOf(summaries); }
    public long updates() { return updates; }
    public int retainedGames() { return recent.size(); }

    /** History excludes the just-finished game, so it cannot change its own comparison baseline. */
    public Summary finish(Learner learner, List<Step> steps, long score, List<TrainingState.GameResult> history) {
        if (steps.isEmpty()) throw new IllegalArgumentException("A review needs a completed game");
        int count = Math.min(100, history.size());
        double mean = 0, spread = 0;
        for (int i = history.size() - count; i < history.size(); i++) mean += history.get(i).score();
        if (count > 0) mean /= count;
        for (int i = history.size() - count; i < history.size(); i++) spread += Math.pow(history.get(i).score() - mean, 2);
        spread = count > 1 ? Math.sqrt(spread / (count - 1)) : 0;
        double priority = priority(score, count, mean, spread);
        Episode episode = new Episode(history.size() + 1, score, priority, steps);
        double[] before = new double[steps.size()];
        int explored = 0;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            if (step.scoreBefore() > score) throw new IllegalArgumentException("Score decreased during a game");
            before[i] = learner.scoreFeedbackLearning() && Double.isFinite(step.prediction()) ? step.prediction() : learner.predictions(step.board())[step.action()];
            if (step.exploratory()) explored++;
        }
        long startUpdates = learner.updates();
        int replayed = 0;
        if (learner.stableLearning()) {
            byte[][] boards = new byte[steps.size()][];
            int[] actions = new int[steps.size()];
            long[] scores = new long[steps.size()];
            boolean[] exploratory = new boolean[steps.size()]; double[] predictions = new double[steps.size()];
            for (int i = 0; i < steps.size(); i++) {
                boards[i] = steps.get(i).cells(); actions[i] = steps.get(i).action(); scores[i] = steps.get(i).scoreBefore();
                exploratory[i] = steps.get(i).exploratory(); predictions[i] = steps.get(i).prediction();
            }
            learner.completeEpisode(boards, actions, scores, score, episode.game(), exploratory, predictions);
        } else if (!learner.onlineLearning()) {
            // Legacy checkpoints retain their original full-return update path exactly.
            train(learner, episode, STRENGTH);
            if (steps.size() <= MAX_STORED_MOVES) {
                recent.add(episode);
                int stored = recent.stream().mapToInt(e -> e.steps().size()).sum();
                while (recent.size() > RECENT_GAMES || stored > MAX_STORED_MOVES) stored -= recent.remove(0).steps().size();
            }
            if (recent.size() > 1) {
                double total = recent.stream().mapToDouble(Episode::priority).sum();
                double draw = random.nextDouble(), cumulative = 0;
                Episode selected = recent.get(recent.size() - 1);
                for (Episode candidate : recent) {
                    cumulative += probability(candidate.priority(), recent.size(), total);
                    if (draw < cumulative) { selected = candidate; break; }
                }
                double probability = probability(selected.priority(), recent.size(), total);
                // Correct the extra sampling relative to uniform sampling of retained games.
                train(learner, selected, STRENGTH / (recent.size() * probability));
                replayed = selected.game();
            }
        }
        List<Move> moves = new ArrayList<>();
        double error = 0, change = 0;
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            Move move = new Move(i + 1, step, score - step.scoreBefore(), before[i], learner.predictions(step.board())[step.action()]);
            moves.add(move); error += move.error(); change += move.change();
        }
        // Keep examples from both ends of the prediction-error distribution, without duplicate rows.
        moves.sort(Comparator.comparingDouble(Move::error));
        Map<Integer, Move> highlights = new TreeMap<>();
        for (int i = 0; i < Math.min(HIGHLIGHTS / 2, moves.size()); i++) {
            Move low = moves.get(i), high = moves.get(moves.size() - 1 - i);
            highlights.put(low.number(), low); highlights.put(high.number(), high);
        }
        int performed = Math.toIntExact(learner.updates() - startUpdates);
        updates += performed;
        Summary summary = new Summary(episode.game(), score, count, mean, spread, priority, steps.size(), explored,
                performed, replayed, error / steps.size(), change / steps.size(), new ArrayList<>(highlights.values()));
        summaries.add(summary);
        return summary;
    }
    public static double priority(long score, int count, double mean, double spread) {
        return count < 10 ? 1 : 1 + Math.min(4, Math.abs(score - mean) / Math.max(1, spread));
    }
    public static double probability(double priority, int count, double totalPriority) {
        return .5 / count + .5 * priority / totalPriority;
    }
    private void train(Learner learner, Episode episode, double weight) {
        int[] order = new int[episode.steps().size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        for (int i = order.length - 1; i > 0; i--) {
            int j = random.nextInt(i + 1), value = order[i]; order[i] = order[j]; order[j] = value;
        }
        for (int offset = 0; offset < order.length; offset += BATCH) {
            int count = Math.min(BATCH, order.length - offset);
            byte[][] boards = new byte[count][]; int[] actions = new int[count]; double[] returns = new double[count];
            for (int i = 0; i < count; i++) {
                Step step = episode.steps().get(order[offset + i]);
                boards[i] = step.cells(); actions[i] = step.action(); returns[i] = episode.score() - step.scoreBefore();
            }
            // A short final batch contributes in proportion to its size.
            learner.learnReturns(boards, actions, returns, weight * count / BATCH);
        }
    }
    public void write(DataOutputStream out) throws IOException {
        out.writeLong(random.state()); out.writeLong(updates); out.writeInt(summaries.size());
        for (Summary s : summaries) {
            out.writeInt(s.game()); out.writeLong(s.score()); out.writeInt(s.baselineCount());
            out.writeDouble(s.baseline()); out.writeDouble(s.spread()); out.writeDouble(s.priority());
            out.writeInt(s.moves()); out.writeInt(s.exploratory()); out.writeInt(s.updates()); out.writeInt(s.replayedGame());
            out.writeDouble(s.meanError()); out.writeDouble(s.meanChange()); out.writeInt(s.highlights().size());
            for (Move m : s.highlights()) {
                out.writeInt(m.number()); writeStep(out, m.step()); out.writeLong(m.remaining());
                out.writeDouble(m.before()); out.writeDouble(m.after());
            }
        }
        out.writeInt(recent.size());
        for (Episode e : recent) {
            out.writeInt(e.game()); out.writeLong(e.score()); out.writeDouble(e.priority()); out.writeInt(e.steps().size());
            for (Step step : e.steps()) writeStep(out, step);
        }
    }
    public static OutcomeReview read(DataInputStream in, List<TrainingState.GameResult> games) throws IOException {
        OutcomeReview review = new OutcomeReview(0);
        review.random = new RandomSource(in.readLong()); review.updates = nonnegative(in.readLong());
        int count = bounded(in.readInt(), 0, games.size()), previous = 0;
        long updateSum = 0;
        Map<Integer, Summary> indexed = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int game = bounded(in.readInt(), previous + 1, games.size()); previous = game;
            var result = games.get(game - 1);
            long score = nonnegative(in.readLong()); int baselineCount = bounded(in.readInt(), 0, 100);
            double baseline = positive(in.readDouble()), spread = positive(in.readDouble()), priority = finite(in.readDouble());
            int moves = bounded(in.readInt(), 1, Integer.MAX_VALUE), explored = bounded(in.readInt(), 0, moves);
            int updates = bounded(in.readInt(), 0, Integer.MAX_VALUE), replayed = bounded(in.readInt(), 0, game); // v14 learns during play: 0 boundary updates
            double error = finite(in.readDouble()), change = finite(in.readDouble());
            int n = bounded(in.readInt(), 1, HIGHLIGHTS), last = 0;
            List<Move> highlights = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                int number = bounded(in.readInt(), last + 1, moves); last = number;
                Step step = readStep(in, score);
                long remaining = nonnegative(in.readLong());
                double before = finite(in.readDouble()), after = finite(in.readDouble());
                if (remaining != score - step.scoreBefore()) throw new IOException("Invalid reviewed return");
                highlights.add(new Move(number, step, remaining, before, after));
            }
            if (score != result.score() || moves != result.moves() || baselineCount != Math.min(100, game - 1)
                    || priority < 1 || priority > 5) throw new IOException("Review disagrees with game history");
            Summary summary = new Summary(game, score, baselineCount, baseline, spread, priority, moves, explored,
                    updates, replayed, error, change, highlights);
            review.summaries.add(summary); indexed.put(game, summary); updateSum += updates;
        }
        if (updateSum != review.updates) throw new IOException("Invalid review update count");
        int retained = bounded(in.readInt(), 0, RECENT_GAMES), stored = 0;
        previous = 0;
        for (int i = 0; i < retained; i++) {
            int game = bounded(in.readInt(), previous + 1, games.size()); previous = game;
            long score = nonnegative(in.readLong()); double priority = finite(in.readDouble());
            int moves = bounded(in.readInt(), 1, MAX_STORED_MOVES - stored); stored += moves;
            Summary summary = indexed.get(game);
            if (summary == null || summary.score() != score || summary.moves() != moves || summary.priority() != priority)
                throw new IOException("Invalid retained review game");
            List<Step> steps = new ArrayList<>(); long previousScore = 0;
            for (int j = 0; j < moves; j++) {
                Step step = readStep(in, score);
                if (step.scoreBefore() < previousScore) throw new IOException("Invalid review score sequence");
                previousScore = step.scoreBefore(); steps.add(step);
            }
            review.recent.add(new Episode(game, score, priority, steps));
        }
        return review;
    }
    private static void writeStep(DataOutputStream out, Step step) throws IOException {
        out.write(step.cells()); out.writeInt(step.action()); out.writeLong(step.scoreBefore());
        out.writeDouble(step.prediction()); out.writeBoolean(step.exploratory());
    }
    private static Step readStep(DataInputStream in, long score) throws IOException {
        byte[] cells = new byte[16]; in.readFully(cells);
        for (byte cell : cells) if (cell < 0 || cell > 62) throw new IOException("Invalid review board");
        int action = bounded(in.readInt(), 0, 3); long before = nonnegative(in.readLong());
        double prediction = finite(in.readDouble()); boolean exploratory = in.readBoolean();
        if (before > score || (Board.fromCells(cells).legalMask() & (1 << action)) == 0) throw new IOException("Invalid review move");
        return new Step(cells, action, before, prediction, exploratory);
    }
    private static int bounded(int n, int min, int max) throws IOException {
        if (n < min || n > max) throw new IOException("Invalid review count"); return n;
    }
    private static long nonnegative(long n) throws IOException {
        if (n < 0) throw new IOException("Invalid review score/count"); return n;
    }
    private static double finite(double n) throws IOException {
        if (!Double.isFinite(n)) throw new IOException("Invalid review value"); return n;
    }
    private static double positive(double n) throws IOException {
        if (finite(n) < 0) throw new IOException("Invalid review baseline"); return n;
    }
}
