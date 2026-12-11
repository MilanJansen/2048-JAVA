package analysis;

import learning.Learner;
import training.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Step 1 of the v14 plan: train a fresh v8 learner for N games from a fixed seed, then score it on the
 * 200 TableAblation seeds. Run once normally and once with -Dlab.lean=true (same seed) to compare.
 * Usage: java [-Dlab.lean=true] -cp target/classes:target/analysis analysis.LeanV8Experiment newRunDir games seed
 */
public final class LeanV8Experiment {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]); int games = Integer.parseInt(args[1]); long seed = Long.parseLong(args[2]);
        Trainer.requireNewDirectory(dir);
        TrainingState state = new TrainingState(seed, 100, 32);
        state.learner = Learner.version8ForCompatibility(seed ^ 0x4c4541524eL);
        long start = System.nanoTime();
        Trainer.run(state, dir, games, new AtomicBoolean(), s -> {});
        double seconds = (System.nanoTime() - start) / 1e9;
        long moves = state.games.stream().mapToLong(g -> g.moves()).sum();
        long[] scores = Trainer.evaluateAgent(state.learner, 200, 202612081946L);
        double mean = java.util.Arrays.stream(scores).average().orElseThrow(), ss = 0;
        for (long x : scores) ss += (x - mean) * (x - mean);
        System.out.printf(java.util.Locale.ROOT, "lean=%s games=%d trainSeconds=%.0f moves=%d msPerMove=%.4f entries=%d holdoutMean=%.0f +/- %.0f%n",
                Boolean.getBoolean("lab.lean"), games, seconds, moves, seconds * 1000 / moves, state.learner.relationalParameters(),
                mean, 1.972 * Math.sqrt(ss / 199 / 200));
        StringBuilder csv = new StringBuilder("seed_index,score\n");
        for (int i = 0; i < 200; i++) csv.append(i + 1).append(',').append(scores[i]).append('\n');
        Files.writeString(dir.resolve("holdout-scores.csv"), csv);
    }
}
