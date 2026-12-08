package learning;

import game.*;
import training.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Isolated evaluation/continuation experiment; never writes the source checkpoint. */
public final class PreviewExperiment {
    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]), output = Path.of(args[1]); Files.createDirectories(output);
        int games = args.length > 2 ? Integer.parseInt(args[2]) : 60;
        StringBuilder csv = new StringBuilder("mode,training_games,training_moves,active_ms,ms_per_move,evaluation_mean,below5000,reached4096\n");
        for (String mode : new String[]{"v7", "v8", "v8-bound-control"}) {
            TrainingState state = Checkpoint.load(source);
            if (!mode.equals("v7")) state.learner.upgradeCurrent(state.games.stream().mapToInt(TrainingState.GameResult::moves).toArray(),
                    state.games.stream().mapToLong(TrainingState.GameResult::score).toArray(), new Learner.Options(true, true, true, mode.endsWith("control")));
            state.gameRandom = new RandomSource(2026090417); state.evaluations.clear(); state.insights.clear(); state.bestEvaluation = -1;
            long[] initial = Trainer.evaluateAgent(state.learner, 80, 2026090401L);
            System.out.printf(Locale.ROOT, "%s initial frozen80 mean=%.1f below5000=%d%n", mode, TrainingState.meanOf(initial), Arrays.stream(initial).filter(s -> s < 5000).count());
            csv.append(mode + "-initial,0,0,0,0," + TrainingState.meanOf(initial) + "," + Arrays.stream(initial).filter(s -> s < 5000).count() + ",0\n");
            long startMoves = state.learner.steps(), startMillis = state.trainingMillis; int start = state.games.size();
            Trainer.run(state, output.resolve(mode), games, new AtomicBoolean(), snapshot -> {
                if (snapshot.completed() % 20 == 0) System.out.println(mode + " " + snapshot.completed() + "/" + games + " " + snapshot.status());
            });
            long[] evaluated = Trainer.evaluateAgent(state.learner, 80, 2026090401L);
            long moves = state.learner.steps() - startMoves, millis = state.trainingMillis - startMillis;
            long high = state.games.subList(start, state.games.size()).stream().filter(g -> g.maxTile() >= 4096).count();
            String row = String.format(Locale.ROOT, "%s,%d,%d,%d,%.6f,%.3f,%d,%d%n", mode, games, moves, millis, millis / (double) moves,
                    TrainingState.meanOf(evaluated), Arrays.stream(evaluated).filter(s -> s < 5000).count(), high);
            csv.append(row); System.out.print(row); Files.writeString(output.resolve("results.csv"), csv.toString());
        }
    }
}
