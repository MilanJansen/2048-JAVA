package analysis;

import learning.Learner;
import training.*;
import java.nio.file.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Do the dips in the training chart show real regressions? Trains a new default learner in chunks and
 * scores each chunk's model on the same 200 TableAblation seeds, so only the model changes between points.
 * Usage: java -cp target/classes:target/analysis analysis.DipCheck newRunDir totalGames chunk seed
 */
public final class DipCheck {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]); int total = Integer.parseInt(args[1]), chunk = Integer.parseInt(args[2]);
        long seed = Long.parseLong(args[3]);
        Trainer.requireNewDirectory(dir);
        TrainingState state = new TrainingState(seed, 100, 32);
        StringBuilder csv = new StringBuilder("after_game,holdout_mean,margin95,train_chunk_mean\n");
        for (int done = 0; done < total; done += chunk) {
            Trainer.run(state, dir, chunk, new AtomicBoolean(), s -> {});
            long[] scores = Trainer.evaluateAgent(state.learner, 200, 202612081946L);
            double mean = java.util.Arrays.stream(scores).average().orElseThrow(), ss = 0;
            for (long x : scores) ss += (x - mean) * (x - mean);
            double train = state.games.stream().skip(state.games.size() - chunk).mapToLong(g -> g.score()).average().orElse(0);
            String row = String.format(Locale.ROOT, "%d,%.0f,%.0f,%.0f", state.games.size(), mean, 1.972 * Math.sqrt(ss / 199 / 200), train);
            System.out.println(row); csv.append(row).append('\n');
            Files.writeString(dir.resolve("holdout-by-chunk.csv"), csv);
        }
    }
}
