package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** V14 contracts: neutral start, lean vocabulary, one update per real move, step-size behaviour, exact persistence. */
public final class OnlineChecks {
    private static int checks;
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); checks++; }
    private static byte[] bytes(Learner learner) throws Exception {
        var out = new ByteArrayOutputStream(); learner.write(new DataOutputStream(out)); return out.toByteArray();
    }
    public static int run(Path root) throws Exception {
        checks = 0;
        Learner fresh = new Learner(77);
        check(fresh.onlineLearning() && fresh.learningMethod().contains("v14"), "Fresh interpretable learners are v14");
        check(!fresh.stableLearning() && !fresh.currentLearning() && fresh.epsilon() == 0, "V14 has no replay or deliberate exploration");
        check(!fresh.previewLearning() && !fresh.learningMethod().contains("preview"), "New v14 runs have no preview");
        for (var c : fresh.explain(Board.start(new game.RandomSource(3)), Direction.at(Integer.numberOfTrailingZeros(Board.start(new game.RandomSource(3)).legalMask()))).contributions())
            check(c.group() != BoardFacts.Group.PREVIEW, "New v14 explanations list no preview rows");
        Board start = Board.start(new RandomSource(5));
        for (double v : fresh.predictions(start)) check(v == 0 || v == Double.NEGATIVE_INFINITY * Learner.SCORE_SCALE, "Untrained values are exactly zero");

        // Lean vocabulary: no neighbour rings, movement, neighbour changes or relative lines.
        var lean = new RelationalModel.Cache(true); var full = new RelationalModel.Cache(false);
        byte[] cells = start.cells(); int legal = start.legalMask(), action = Integer.numberOfTrailingZeros(legal);
        for (long key : lean.get(cells, action).keys) check(!RelationalModel.leanFamily((int) (key >>> 56)), "Lean features omit removed families");
        long kept = Arrays.stream(full.get(cells, action).keys).filter(k -> !RelationalModel.leanFamily((int) (k >>> 56))).count();
        check(kept == lean.get(cells, action).keys.length, "Lean features keep every other family unchanged");

        // One update per real move, toward points + best next value.
        Board after = start.step(Direction.at(action), new RandomSource(9));
        long before = fresh.updates();
        fresh.observe(start, action, after);
        check(fresh.updates() == before + 1 && fresh.steps() == 1, "Each real move produces exactly one update");
        Board row = Board.of(2, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        Learner learner = new Learner(3); int left = Direction.LEFT.ordinal();
        Board merged = row.slide(Direction.LEFT);
        double first = learner.predictions(row)[left];
        learner.observe(row, left, row.step(Direction.LEFT, new RandomSource(1)));
        double second = learner.predictions(row)[left];
        check(first == 0 && second > 0 && second <= 4 + 1e-9, "A merge's points raise that move's value without overshooting: " + second);
        check(merged.score() == 4, "Fixture merge earns 4 points");

        // Temporal coherence: errors that keep cancelling shrink the effective step.
        Learner oscillating = new Learner(4); double[] changes = new double[40];
        Board terminalAfter = Board.of(4, 8, 4, 8, 8, 4, 8, 4, 4, 8, 4, 8, 8, 4, 8, 16);
        check(terminalAfter.legalMask() == 0, "Fixture next board has no legal moves");
        for (int i = 0; i < 40; i++) {
            double v0 = oscillating.predictions(row)[left];
            // Alternate between two ends: +points and no points, same position.
            Board next = i % 2 == 0 ? terminalAfter : Board.of(new long[16]);
            oscillating.observeForCheck(row, left, i % 2 == 0 ? 4 : 0, next);
            changes[i] = Math.abs(oscillating.predictions(row)[left] - v0);
        }
        check(changes[39] < changes[1] * .5, "Opposing corrections shrink the step size: " + changes[1] + " -> " + changes[39]);

        // Exact persistence and training through the normal trainer.
        TrainingState state = new TrainingState(31, 2, 2);
        Trainer.run(state, root.resolve("v14"), 3, new java.util.concurrent.atomic.AtomicBoolean(), ignored -> {});
        check(state.learner.onlineLearning() && state.learner.updates() == state.learner.steps(), "Training updates once per observed move");
        var loaded = Checkpoint.load(root.resolve("v14/latest.model"));
        check(loaded.learner.onlineLearning() && Arrays.equals(bytes(state.learner), bytes(loaded.learner)), "V14 checkpoints round-trip exactly");
        check(!loaded.learner.rankings().factors().isEmpty(), "V14 exposes named learned factors");
        check(loaded.learner.rankings().factors().stream().noneMatch(f -> f.name().startsWith("Tile movements") || f.name().startsWith("Neighbour changes")),
                "V14 overview omits tables it does not use");
        var explanation = loaded.learner.explain(start, Direction.at(action));
        double sum = explanation.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum();
        check(Math.abs(sum - loaded.learner.predictions(start)[action]) < 1e-6, "Explanation contributions add up to the move's value");
        return checks;
    }
}
