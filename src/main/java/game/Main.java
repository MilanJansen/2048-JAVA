package game;

import training.*;
import learning.*;
import ui.Workbench;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Main {
    private Main() {}
    public static void main(String[] args) {
        try { execute(args); }
        catch (Exception e) { System.err.println("Error: " + e.getMessage()); System.exit(1); }
    }
    private static void execute(String[] args) throws Exception {
        String command = args.length == 0 ? "gui" : args[0];
        if (command.equals("--help") || command.equals("help")) { help(); return; }
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i += 2) {
            if (!args[i].startsWith("--") || i + 1 == args.length || args[i + 1].startsWith("--"))
                throw new IllegalArgumentException("Expected --option value; use --help for examples");
            if (options.put(args[i], args[i + 1]) != null) throw new IllegalArgumentException("Repeated option " + args[i]);
        }
        switch (command) {
            case "gui", "play" -> {
                allowed(options, "--model");
                if (GraphicsEnvironment.isHeadless()) throw new IllegalArgumentException("No display available. Use train, evaluate, baseline, or report");
                Path model = options.containsKey("--model") ? Path.of(options.get("--model")) : null;
                if (command.equals("play") && model == null) throw new IllegalArgumentException("play requires --model");
                SwingUtilities.invokeLater(() -> Workbench.show(model));
            }
            case "train" -> train(options);
            case "rankings" -> {
                allowed(options,"--model","--output");
                Path model = Path.of(required(options,"--model")), output = Path.of(required(options,"--output"));
                TrainingState state = Checkpoint.load(model);
                if (state.learner.kind() != Learner.Kind.INTERPRETABLE) throw new IllegalArgumentException("Rankings require an interpretable model");
                RankingReport.write(output,state.learner.rankings(),"Model: " + model.toAbsolutePath() + "\n\nSnapshot after " + state.games.size() + " games.");
                System.out.println("Saved learned-factor overview to " + output.toAbsolutePath());
            }
            case "upgrade" -> {
                allowed(options, "--model", "--output", "--preview", "--events", "--exploration-groups", "--terminal-bound");
                Path output = Path.of(required(options, "--output"));
                TrainingState state = Trainer.upgrade(Path.of(required(options, "--model")), output, currentOptions(options));
                System.out.println("Upgraded " + state.games.size() + " games of knowledge to " + output.toAbsolutePath().resolve("latest.model"));
                System.out.println(state.learner.outcomeStatus());
            }
            case "upgrade-events" -> {
                allowed(options, "--model", "--output", "--review");
                Path output = Path.of(required(options, "--output"));
                TrainingState state = Trainer.upgradeEventReplay(Path.of(required(options, "--model")), output,
                        reviewOption(options.getOrDefault("--review", "on")));
                System.out.println("Forked " + state.games.size() + " games of v8 knowledge into the direct-event revision at "
                        + output.toAbsolutePath().resolve("latest.model"));
                System.out.println(state.learner.outcomeStatus());
            }
            case "explain" -> {
                allowed(options, "--model", "--board", "--move", "--compare", "--seed");
                Learner learner = Checkpoint.load(Path.of(required(options, "--model"))).learner;
                Board board = Board.of(Arrays.stream(required(options, "--board").trim().split("[,\\s]+"))
                        .mapToLong(Long::parseLong).toArray());
                if (board.gameOver()) { System.out.println("Game over: no legal moves."); return; }
                int preferred = learner.action(board, new RandomSource(Long.parseLong(options.getOrDefault("--seed", "0"))));
                Direction chosen = options.containsKey("--move") ? Direction.valueOf(options.get("--move").toUpperCase(Locale.ROOT)) : Direction.at(preferred);
                int alternative = MoveExplanation.alternative(learner, board, chosen.ordinal());
                if (alternative < 0) { System.out.println("Only one legal move: " + chosen); return; }
                Direction compared = options.containsKey("--compare") ? Direction.valueOf(options.get("--compare").toUpperCase(Locale.ROOT)) : Direction.at(alternative);
                var explanation = MoveExplanation.compare(learner, board, chosen, compared);
                int tied = learner.bestMask(board);
                System.out.println("Selected move: " + Direction.at(preferred) +
                        (learner.kind() == Learner.Kind.INTERPRETABLE && Integer.bitCount(tied) > 1
                                ? " (random tie among " + BoardFacts.directions(tied) + ")" : ""));
                System.out.println(explanation.narrative());
                System.out.printf(Locale.ROOT, "Estimates: %s %.3f | %s %.3f%n", chosen, explanation.chosenEstimate(), compared, explanation.alternativeEstimate());
                double shown = 0; int n = 0;
                for (var reason : explanation.reasons()) if (Math.abs(reason.advantage()) > 1e-7 && n++ < 12) {
                    shown += reason.advantage();
                    System.out.printf(Locale.ROOT, "%+10.3f  %s [%s -> %s]%n", reason.advantage(), reason.name(), reason.alternativeFact(), reason.chosenFact());
                }
                System.out.printf(Locale.ROOT, "%+10.3f  All other contributions%n%+10.3f  Total estimated advantage%n", explanation.advantage() - shown, explanation.advantage());
                System.out.println("Spatial facts describe the slide before spawning; spawn facts enumerate the next tile. Estimates are learned preferences, not guarantees.");
            }
            case "evaluate", "baseline" -> {
                allowed(options, "--model", "--games", "--seed");
                if (command.equals("baseline") && options.containsKey("--model")) throw new IllegalArgumentException("baseline does not use a model");
                var learner = command.equals("baseline") ? null : Checkpoint.load(Path.of(required(options, "--model"))).learner;
                int count = positive(options, "--games", 100);
                long seed = Long.parseLong(options.getOrDefault("--seed", "20260903"));
                long[] scores = Trainer.evaluateAgent(learner, count, seed);
                printScores(command, scores, seed);
                if (learner != null) printScores("random baseline", Trainer.evaluateAgent(null, count, seed), seed);
            }
            case "reviews" -> {
                allowed(options, "--model", "--game");
                TrainingState state = Checkpoint.load(Path.of(required(options, "--model")));
                var history = state.reviews.summaries();
                if (history.isEmpty()) { System.out.println("No after-game reviews in this checkpoint."); return; }
                int game = positive(options, "--game", history.get(history.size() - 1).game());
                var review = history.stream().filter(r -> r.game() == game).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("No review recorded for game " + game));
                System.out.printf(Locale.ROOT, "Game %d | score %d | previous %d mean %.1f | deviation %+.1f | priority %.2f%n",
                        game, review.score(), review.baselineCount(), review.baseline(), review.deviation(), review.priority());
                for (var m : review.highlights()) System.out.printf(Locale.ROOT,
                        "Move %d %s | actual remaining %d | estimate before %.2f -> after %.2f | change %+.2f | exploration %s%n",
                        m.number(), Direction.at(m.step().action()), m.remaining(), m.before(), m.after(), m.change(), m.step().exploratory());
                System.out.println(state.learner.stableLearning()
                        ? "Saved examples compare the board-specific prediction with the outcome. Moves train through mixed recent/lifetime replay; these are not proven causes."
                        : "Saved examples of outcome errors; every move was reviewed. These are statistical updates, not proven causes.");
                System.out.println(state.learner.outcomeStatus());
            }
            case "report" -> {
                allowed(options, "--model");
                TrainingState state = Checkpoint.load(Path.of(required(options, "--model")));
                System.out.println("Learner: " + state.learner.kind() + " | " + state.learner.learningMethod()
                        + " | explanation milestones: " + state.insights.size());
                System.out.println(state.learner.outcomeStatus());
                System.out.println("Completed-game review records: " + (state.reviewEnabled ? "on" : "off") + " | reviewed games: "
                        + state.reviews.summaries().size() + " | review updates: " + state.reviews.updates());
                if (state.learner.stableLearning()) System.out.printf(Locale.ROOT,
                        "Replay: %,d recent | %,d lifetime | %,d transitions considered%n",
                        state.learner.replaySize(), state.learner.lifetimeReplaySize(), state.learner.experiencesSeen());
                System.out.printf(Locale.ROOT, "Recorded training time: %.1f seconds%n", state.trainingMillis / 1000.0);
                if (state.learner.relativeLearning()) System.out.printf(Locale.ROOT,"Relative vocabulary: shared board/transition tables and bounded preview trust, %,d parameters%n",state.learner.relationalParameters());
                else if (state.learner.kind() == Learner.Kind.INTERPRETABLE) System.out.printf(Locale.ROOT,
                        "Vocabulary: %d measurements, %d interactions, %,d parameters per estimator%n",
                        BoardFacts.DEFINITIONS.size(), BoardFacts.INTERACTIONS.size(), AdditiveModel.parameters());
                if (state.learner.relationalLearning() && !state.learner.relativeLearning()) System.out.printf(Locale.ROOT,
                        "Additional relational vocabulary: 8 shared table families, %,d learned entries%n", state.learner.relationalParameters());
                System.out.printf(Locale.ROOT, "Games: %,d | sessions: %d | observed moves: %,d | updates: %,d%n",
                        state.games.size(), state.session, state.learner.steps(), state.learner.updates());
                for (var e : state.evaluations) System.out.printf(Locale.ROOT,
                        "After %,7d games: model %8.1f +/- %6.1f | random %7.1f | n=%d%n",
                        e.game(), e.mean(), e.margin95(), e.baseline(), e.scores().length);
            }
            default -> throw new IllegalArgumentException("Unknown command: " + command + ". Use --help");
        }
    }
    private static void train(Map<String, String> options) throws Exception {
        allowed(options, "--games", "--output", "--seed", "--resume", "--eval-every", "--eval-games", "--learner", "--review", "--preview", "--events", "--exploration-groups", "--terminal-bound");
        int count = positive(options, "--games", 1000);
        Path output;
        TrainingState state;
        if (options.containsKey("--resume")) {
            for (String flag : new String[]{"--seed", "--eval-every", "--eval-games", "--learner", "--preview", "--events", "--exploration-groups", "--terminal-bound"})
                if (options.containsKey(flag)) throw new IllegalArgumentException(flag + " is restored from the checkpoint when resuming");
            Path model = Path.of(options.get("--resume")).toAbsolutePath().normalize();
            Path original = Trainer.directoryOf(model);
            output = options.containsKey("--output") ? Path.of(options.get("--output")).toAbsolutePath().normalize() : original;
            if (output.equals(original)) {
                if (!model.equals(original.resolve("latest.model")))
                    throw new IllegalArgumentException("Resume latest.model, or use --output with a new folder to fork an older checkpoint");
            } else Trainer.requireNewDirectory(output);
            state = Checkpoint.load(model);
            if (options.containsKey("--review")) {
                boolean enabled = reviewOption(options.get("--review"));
                if (enabled != state.reviewEnabled && output.equals(original))
                    throw new IllegalArgumentException("Changing completed-game review records requires --output with a new folder; the original run is preserved");
                state.reviewEnabled = enabled;
            }
        } else {
            output = Path.of(required(options, "--output")).toAbsolutePath().normalize();
            String requestedSeed = options.getOrDefault("--seed", "random");
            long seed = requestedSeed.equalsIgnoreCase("random") ? RandomSource.freshSeed() : Long.parseLong(requestedSeed);
            state = new TrainingState(seed, positive(options, "--eval-every", 100), positive(options, "--eval-games", 32),
                    Learner.Kind.parse(options.getOrDefault("--learner", "interpretable")));
            if (state.learner.currentLearning()) state.learner.configureCurrent(currentOptions(options));
            else for (String flag : new String[]{"--preview", "--events", "--exploration-groups", "--terminal-bound"})
                if (options.containsKey(flag)) throw new IllegalArgumentException(flag + " requires the interpretable learner");
            Trainer.requireNewDirectory(output);
            state.reviewEnabled = reviewOption(options.getOrDefault("--review", "on"));
        }
        AtomicBoolean stop = new AtomicBoolean();
        Thread owner = Thread.currentThread();
        Thread hook = new Thread(() -> {
            stop.set(true);
            System.err.println("Finishing the current game and saving...");
            try { owner.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }, "checkpoint-on-exit");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            System.out.println("Training output: " + output);
            System.out.println("Learner: " + state.learner.kind() + " | " + state.learner.learningMethod());
            System.out.println("Completed-game review records: " + (state.reviewEnabled ? "on" : "off"));
            System.out.println("Run seed: " + state.seed + " (each training game receives a different seed)");
            Trainer.run(state, output, count, stop, snapshot -> {
                if (snapshot.completed() % 100 == 0 || !snapshot.status().equals("Training")) {
                    double evaluation = snapshot.evaluations().isEmpty() ? 0 : snapshot.evaluations().get(snapshot.evaluations().size() - 1).mean();
                    System.out.printf(Locale.ROOT, "%s | %d/%d this session | total %d | mean(100) %.0f | evaluation %.0f | exploration %.0f%%%n",
                            snapshot.status(), snapshot.completed(), snapshot.requested(), snapshot.total(), snapshot.recentAverage(), evaluation, snapshot.epsilon() * 100);
                }
            });
        } finally {
            try { Runtime.getRuntime().removeShutdownHook(hook); }
            catch (IllegalStateException shuttingDown) { /* The hook is already waiting for this thread. */ }
        }
        System.out.println("Saved: " + output.resolve("latest.model"));
    }
    private static void printScores(String label, long[] scores, long seed) {
        long[] ordered = scores.clone(); Arrays.sort(ordered);
        double median = (ordered[(ordered.length - 1) / 2] + (double) ordered[ordered.length / 2]) / 2;
        var evaluation = new TrainingState.Evaluation(0, scores, scores);
        System.out.printf(Locale.ROOT, "%s | seed %d | n=%d | mean %.1f +/- %.1f | median %.1f | min %d | max %d%n",
                label, seed, scores.length, evaluation.mean(), evaluation.margin95(), median, ordered[0], ordered[ordered.length - 1]);
    }
    private static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + name);
        return value;
    }
    private static Learner.Options currentOptions(Map<String, String> options) {
        return new Learner.Options(reviewOption(options.getOrDefault("--preview", "on")), reviewOption(options.getOrDefault("--events", "on")),
                reviewOption(options.getOrDefault("--exploration-groups", "on")), reviewOption(options.getOrDefault("--terminal-bound", "off")));
    }
    private static boolean reviewOption(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "on" -> true;
            case "off" -> false;
            default -> throw new IllegalArgumentException("Expected on or off, got: " + value);
        };
    }
    private static int positive(Map<String, String> options, String name, int fallback) {
        int value = Integer.parseInt(options.getOrDefault(name, String.valueOf(fallback)));
        if (value < 1 || value > 1_000_000) throw new IllegalArgumentException(name + " must be 1..1000000");
        return value;
    }
    private static void allowed(Map<String, String> options, String... names) {
        Set<String> allowed = Set.of(names);
        for (String option : options.keySet()) if (!allowed.contains(option)) throw new IllegalArgumentException("Unknown option " + option);
    }
    private static void help() {
        System.out.println("""
                2048 Learning Lab - Java 17+, no external runtime dependencies

                gui                                      Open training and playback dashboard
                train --games 1000 --output runs/demo
                      [--seed random|NUMBER --eval-every 100 --eval-games 32 --learner interpretable|neural --review on|off]
                train --games 1000 --resume runs/demo/latest.model
                      [--output runs/fork --review on|off] Continue or fork a saved run
                play --model runs/demo/best.model          Watch a saved agent
                upgrade --model runs/v7/latest.model --output runs/v8  Preserve knowledge in a new v8 run
                upgrade-events --model runs/v8/latest.model --output runs/v11  Preserve v8 knowledge; enable direct events and exploration boundaries
                evaluate --model runs/demo/best.model --games 100 --seed 9876
                baseline --games 100 --seed 9876           Random legal moves
                report --model runs/demo/latest.model     Print evaluation history
                rankings --model runs/demo/latest.model --output learned-rankings.md  Export learned factors (new file)
                reviews --model runs/demo/latest.model [--game 100]  Inspect a saved game review
                explain --model runs/demo/latest.model --board "2,2,2,4,0,4,0,0,0,0,8,0,0,0,0,0"
                      [--move right --compare left --seed 0] Explain a board; seed controls tied choices

                Training is headless. Games continue beyond 2048 until no moves remain.
                New training runs choose a fresh random seed by default; use --seed 42 to reproduce a run.
                Each training game has its own seed. Resuming continues the saved sequence.
                New runs use interpretable ranking; legacy neural checkpoints remain usable.
                Interpretable values start at zero; tied best moves are selected randomly.
                The whole move value is learned. Old immediate-score-policy runs require a fresh start.
                New interpretable runs learn from mixed recent and lifetime evidence at each game boundary.
                Fresh interpretable runs use version 14: named board facts and exact-value row/column/2x2 patterns (no preview),
                learning after every move with per-value step sizes. No replay, exploration, return targets or terminal penalties.
                Preview and exploration groups remain enabled. Existing older runs retain their saved learning method.
                New runs/upgrades accept --preview on|off, --events on|off, --exploration-groups on|off,
                and legacy upgrades accept --terminal-bound on|off. Defaults: on, on, on, off. Relative models require terminal-bound off.
                Resume restores saved settings.
                --review controls saved review details; stable learning remains active when details are off.
                Older checkpoints retain their original learner and review behavior.
                Checkpoints include optimizer, replay, RNGs, and history. Ctrl+C saves at
                the next episode boundary. Evaluation is frozen and uses separate seeds.
                """);
    }
}
