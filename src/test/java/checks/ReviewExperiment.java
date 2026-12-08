package checks;

import training.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in bounded comparison, outside the regression suite. Never writes to the source run. */
public final class ReviewExperiment {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Source checkpoint, empty output folder, additional game count required");
        Path source = Path.of(args[0]), root = Path.of(args[1]); int games = Integer.parseInt(args[2]);
        if (games < 1 || games > 1000) throw new IllegalArgumentException("Use 1..1000 comparison games");
        Trainer.requireNewDirectory(root);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source));
        TrainingState reviewed = Checkpoint.load(source), control = Checkpoint.load(source);
        if (control.reviewEnabled) throw new IllegalArgumentException("Choose a checkpoint from before after-game learning");
        reviewed.reviewEnabled = true;
        long seed = 20260905;
        StringBuilder results = new StringBuilder("variant,additional_games,training_seconds,evaluation_games,mean,margin95,median,below_5000,min,max\n");
        measure("starting-model", control, 0, 0, seed, root, results);
        long timer = System.nanoTime();
        Trainer.run(reviewed, root.resolve("reviews"), games, new AtomicBoolean(), s -> progress("reviews", s));
        double reviewSeconds = (System.nanoTime() - timer) / 1e9;
        measure("reviews-equal-games", reviewed, games, reviewSeconds, seed, root, results);
        timer = System.nanoTime();
        Trainer.run(control, root.resolve("control"), games, new AtomicBoolean(), s -> progress("control", s));
        double controlSeconds = (System.nanoTime() - timer) / 1e9;
        measure("control-equal-games", control, games, controlSeconds, seed, root, results);
        if (controlSeconds < reviewSeconds) {
            long timeStart = System.nanoTime(); double remainingSeconds = reviewSeconds - controlSeconds;
            AtomicBoolean stop = new AtomicBoolean(); int before = control.games.size();
            Trainer.run(control, root.resolve("control"), Math.min(1000, games * 3), stop, s -> {
                progress("control-time-budget", s);
                if ((System.nanoTime() - timeStart) / 1e9 >= remainingSeconds) stop.set(true);
            });
            controlSeconds += (System.nanoTime() - timeStart) / 1e9;
            measure("control-similar-time", control, games + control.games.size() - before, controlSeconds, seed, root, results);
        }
        Files.writeString(root.resolve("comparison.csv"), results);
        byte[] after = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source));
        if (!Arrays.equals(digest, after)) throw new AssertionError("Source checkpoint changed during comparison");
        Files.writeString(root.resolve("source.txt"), source.toAbsolutePath() + "\nSHA-256: " + HexFormat.of().formatHex(digest)
                + "\nEvaluation seed: " + seed + "\nTime includes saves and scheduled validation, excludes separate 200-game evaluations.\n"
                + "Similar-time control stops at progress/game boundaries; it may overshoot the budget. One training continuation, not independent replications.\n");
        System.out.println(results);
    }
    private static void progress(String variant, Trainer.Snapshot s) {
        if (s.completed() % 100 == 0 || s.status().equals("Complete") || s.status().startsWith("Stopped"))
            System.out.println(variant + ": " + s.status() + " " + s.completed() + "/" + s.requested());
    }
    private static void measure(String name, TrainingState state, int games, double seconds, long seed,
                                Path root, StringBuilder results) throws Exception {
        long[] scores = Trainer.evaluateAgent(state.learner, 200, seed), sorted = scores.clone(); Arrays.sort(sorted);
        var stats = new TrainingState.Evaluation(0, scores, scores);
        double median = (sorted[99] + (double) sorted[100]) / 2;
        long low = Arrays.stream(scores).filter(s -> s < 5000).count();
        String line = String.format(Locale.ROOT, "%s,%d,%.3f,200,%.3f,%.3f,%.1f,%d,%d,%d%n",
                name, games, seconds, stats.mean(), stats.margin95(), median, low, sorted[0], sorted[199]);
        results.append(line); Files.writeString(root.resolve("comparison.csv"), results);
        StringBuilder detail = new StringBuilder("game,score\n");
        for (int i = 0; i < scores.length; i++) detail.append(i + 1).append(',').append(scores[i]).append('\n');
        Files.writeString(root.resolve(name + "-scores.csv"), detail);
        System.out.print(line);
    }
}
