package learning;

import game.RandomSource;
import training.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Independent fresh roots; outputs are isolated from user runs. */
public final class FreshPreviewExperiment {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]); Files.createDirectories(output);
        StringBuilder csv = new StringBuilder("seed,version,games,moves,active_ms,ms_per_move,frozen_mean,margin95,random_mean\n");
        for (long seed : new long[]{202609041, 202609042}) for (int version : seed % 2 == 0 ? new int[]{8,7} : new int[]{7,8}) {
            TrainingState state = new TrainingState(seed, 200, 32);
            if (version == 7) state.learner = Learner.version7ForCompatibility(seed ^ 0x4c4541524eL);
            Path directory = output.resolve(seed + "-v" + version);
            Trainer.run(state, directory, 200, new AtomicBoolean(), progress -> {
                if (progress.completed() % 100 == 0) System.out.println(seed + " v" + version + " " + progress.completed() + " " + progress.status());
            });
            long[] scores = Trainer.evaluateAgent(state.learner, 100, 2026090488L);
            long[] random = Trainer.evaluateAgent(null, 100, 2026090488L);
            var evaluation = new TrainingState.Evaluation(200, scores, random);
            String row = String.format(Locale.ROOT, "%d,%d,200,%d,%d,%.6f,%.3f,%.3f,%.3f%n", seed, version, state.learner.steps(), state.trainingMillis,
                    state.trainingMillis / (double) state.learner.steps(), evaluation.mean(), evaluation.margin95(), evaluation.baseline());
            csv.append(row); System.out.print(row); Files.writeString(output.resolve("results.csv"), csv.toString());
        }
    }
}
