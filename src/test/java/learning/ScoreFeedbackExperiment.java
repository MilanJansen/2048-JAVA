package learning;

import game.*;
import training.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Fresh-run comparison, with frozen score and value-accuracy measurements. Writes only the chosen output. */
public final class ScoreFeedbackExperiment {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]); Files.createDirectories(output);
        int games = args.length > 1 ? Integer.parseInt(args[1]) : 800;
        StringBuilder csv = new StringBuilder("seed,mode,games,moves,active_ms,ms_per_move,score,margin95,opening_estimate,final_move_estimate,final_move_reward,below5000,reached2048\n");
        for (long seed : new long[]{2026090451L, 2026090452L}) {
            String[] modes = seed % 2 == 1 ? new String[]{"v8", "events", "v9"} : new String[]{"v9", "v8"};
            for (String mode : modes) {
                TrainingState state = new TrainingState(seed, 200, 16);
                if (mode.equals("v8")) state.learner = Learner.version8ForCompatibility(seed ^ 0x4c4541524eL);
                else { state.learner = Learner.version9ForCompatibility(seed ^ 0x4c4541524eL);
                    if (mode.equals("events")) { var f = Learner.class.getDeclaredField("scoreFeedback"); f.setAccessible(true); f.set(state.learner, new ScoreFeedback(true, false, false)); }
                }
                state.reviewEnabled = false;
                Path directory = output.resolve(seed + "-" + mode);
                Trainer.requireNewDirectory(directory);
                Trainer.run(state, directory, games, new AtomicBoolean(), p -> {
                    if (p.completed() % 100 == 0) System.out.println(seed + " " + mode + " " + p.completed() + "/" + games + " " + p.status());
                });
                long[] scores = new long[64]; double opening = 0, ending = 0, reward = 0; int reached = 0;
                RandomSource seeds = new RandomSource(2026090459L);
                StringBuilder details = new StringBuilder("game,score,max_tile,opening_estimate,final_estimate,final_reward\n");
                for (int i = 0; i < scores.length; i++) {
                    long gameSeed = seeds.nextLong(); RandomSource spawn = new RandomSource(gameSeed), choices = new RandomSource(gameSeed ^ 0x414354494f4eL);
                    Board b = Board.start(spawn); double first = 0, last = 0; long gain = 0;
                    while (!b.gameOver()) {
                        int a = state.learner.action(b, choices); double estimate = state.learner.predictions(b)[a];
                        if (b.moves() == 0) first = estimate;
                        Board next = b.step(Direction.at(a), spawn);
                        if (next.gameOver()) { last = estimate; gain = next.score() - b.score(); }
                        b = next;
                    }
                    scores[i] = b.score(); opening += first; ending += last; reward += gain;
                    if (b.maxTile() >= 2048) reached++;
                    details.append(String.format(Locale.ROOT, "%d,%d,%d,%.6f,%.6f,%d%n", i + 1, b.score(), b.maxTile(), first, last, gain));
                }
                var evaluation = new TrainingState.Evaluation(games, scores, scores);
                String row = String.format(Locale.ROOT, "%d,%s,%d,%d,%d,%.6f,%.3f,%.3f,%.3f,%.3f,%.3f,%d,%d%n", seed, mode, games,
                        state.learner.steps(), state.trainingMillis, state.trainingMillis / (double) state.learner.steps(), evaluation.mean(), evaluation.margin95(),
                        opening / scores.length, ending / scores.length, reward / scores.length, Arrays.stream(scores).filter(x -> x < 5000).count(), reached);
                csv.append(row); Files.writeString(directory.resolve("independent-evaluation.csv"), details);
                Files.writeString(output.resolve("results.csv"), csv); System.out.print(row); System.out.println(state.learner.scoreFeedbackStatus());
            }
        }
    }
}
