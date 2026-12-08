package checks;

import training.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Optional controlled continuation; never writes to the source run. */
public final class OutcomeExperiment {
    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]), output = Path.of(args[1]);
        int count = Integer.parseInt(args[2]); boolean upgrade = Boolean.parseBoolean(args[3]);
        Trainer.requireNewDirectory(output);
        TrainingState state = upgrade ? Trainer.upgrade(source, output) : Checkpoint.load(source);
        evaluate(state, output, "before");
        long beforeMillis = state.trainingMillis, beforeMoves = state.learner.steps();
        Trainer.run(state, output, count, new AtomicBoolean(), snapshot -> {
            if (snapshot.completed() % 50 == 0) System.out.println(snapshot.completed() + "/" + count + " " + snapshot.status());
        });
        double millis = state.trainingMillis - beforeMillis; long moves = state.learner.steps() - beforeMoves;
        String timing = String.format(Locale.ROOT, "games=%d moves=%d seconds=%.3f ms_per_move=%.6f%n%s%n", count, moves, millis / 1000, millis / moves, state.learner.outcomeStatus());
        System.out.print(timing); Files.writeString(output.resolve("timing.txt"), timing);
        evaluate(state, output, "after");
    }
    private static void evaluate(TrainingState state, Path output, String label) throws Exception {
        long[] scores = Trainer.evaluateAgent(state.learner, 200, 20260917);
        var result = new TrainingState.Evaluation(state.games.size(), scores, scores);
        String stats = String.format(Locale.ROOT, "%s mean=%.3f margin95=%.3f below5000=%d n=%d%n", label, result.mean(), result.margin95(), Arrays.stream(scores).filter(s -> s < 5000).count(), scores.length);
        System.out.print(stats); Files.writeString(output.resolve(label + ".txt"), stats);
        StringBuilder csv = new StringBuilder("game,score\n");
        for (int i = 0; i < scores.length; i++) csv.append(i + 1).append(',').append(scores[i]).append('\n');
        Files.writeString(output.resolve(label + ".csv"), csv);
    }
}
