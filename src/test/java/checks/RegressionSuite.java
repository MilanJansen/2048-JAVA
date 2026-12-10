package checks;

import game.*;
import learning.*;
import training.*;
import ui.Workbench;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Dependency-free regression suite. Throws on failure; can run with either launcher or Maven. */
public final class RegressionSuite {
    private static int checks;
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        if (args.length == 1) {
            Path output = Path.of("target/previews"); Files.createDirectories(output);
            rendering(Checkpoint.load(Path.of(args[0])), output);
            System.out.println("Rendered saved model to " + output.toAbsolutePath());
            return;
        }
        rules(); determinism(); networkLearns(); interpretableFacts(); untrainedPolicy();
        Path results = Path.of("target/test-results"); Files.createDirectories(results);
        Path root = Files.createTempDirectory(results, "regression-");
        checks += RelationalChecks.run(root);
        checks += OutcomeChecks.run(root);
        checks += PreviewChecks.run(root);
        checks += ScoreFeedbackChecks.run(root);
        checks += RankingChecks.run(root);
        checks += RelativeChecks.run(root);
        checks += ContextualNeighbourChecks.run(root);
        checks += SizedChecks.run(root);
        checks += OnlineChecks.run(root);
        legacyCheckpoint(root); checkpointPolicy(root); outcomeReviews(root);
        persistence(root.resolve("neural"), Learner.Kind.NEURAL);
        TrainingState state = persistence(root.resolve("interpretable"), Learner.Kind.INTERPRETABLE);
        desktopSelection(); desktopStepBack(); desktopRunSeeds(root); desktopStopAndSave(root);
        rendering(state, results);
        TrainingState fresh = new TrainingState(42, 100, 32);
        Path freshDirectory = results.resolve("untrained");
        Trainer.run(fresh, root.resolve("untrained"), 1, new AtomicBoolean(true), ignored -> {});
        Files.createDirectories(freshDirectory);
        Checkpoint.save(freshDirectory.resolve("latest.model"), fresh); ResultsExport.write(freshDirectory, fresh);
        rendering(fresh, freshDirectory);
        System.out.println("PASS: " + checks + " checks (rules, learning, evaluation isolation, exact resume, persistence, locks, desktop stop/save, and UI rendering)");
        System.out.println("UI previews: " + results.toAbsolutePath());
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
    private static Board row(long... values) {
        long[] board = new long[16]; System.arraycopy(values, 0, board, 0, 4); return Board.of(board);
    }
    private static void assertRow(Board board, long... expected) {
        for (int col = 0; col < 4; col++) check(board.tile(0, col) == expected[col], "Incorrect row at " + col);
    }
    private static void rules() {
        Board initial = row(2, 2, 2, 0);
        assertRow(initial.slide(Direction.RIGHT), 0, 0, 2, 4);
        assertRow(initial.slide(Direction.LEFT), 4, 2, 0, 0);
        assertRow(initial, 2, 2, 2, 0);
        Board four = row(2, 2, 2, 2).slide(Direction.LEFT);
        assertRow(four, 4, 4, 0, 0); check(four.score() == 8, "Each merge contributes once");
        assertRow(row(4, 2, 2, 0).slide(Direction.LEFT), 4, 4, 0, 0);
        Board vertical = Board.of(2,0,0,0, 2,0,0,0, 2,0,0,0, 0,0,0,0);
        Board down = vertical.slide(Direction.DOWN), up = vertical.slide(Direction.UP);
        check(down.tile(2, 0) == 2 && down.tile(3, 0) == 4, "Down merges from bottom");
        check(up.tile(0, 0) == 4 && up.tile(1, 0) == 2, "Up merges from top");
        Board verticalOnly = Board.of(2,4,8,16, 2,8,16,32, 4,16,32,64, 8,32,64,128);
        check(!verticalOnly.gameOver(), "Full board with vertical match is playable");
        check(verticalOnly.legalMask() == ((1 << Direction.UP.ordinal()) | (1 << Direction.DOWN.ordinal())), "Only vertical actions are legal");
        check(Board.of(2,4,2,4, 4,2,4,2, 2,4,2,4, 4,2,4,2).gameOver(), "Full checkerboard is terminal");
        Board beyond = row(1024, 1024, 2048, 0).slide(Direction.LEFT);
        check(!beyond.gameOver(), "2048 does not end the game");
        check(beyond.slide(Direction.LEFT).tile(0, 0) == 4096, "Can merge beyond 2048");
        RandomSource random = new RandomSource(42);
        Board noOp = row(2, 0, 0, 0);
        long rng = random.state();
        check(noOp.step(Direction.LEFT, random) == noOp && random.state() == rng, "No-op cannot spawn a tile or consume randomness");
        byte[] leaked = noOp.cells(); leaked[0] = 9;
        check(noOp.tile(0, 0) == 2, "Board snapshots are isolated");
        Board moved = noOp.step(Direction.RIGHT, random);
        check(nonempty(moved) == 2 && noOp.moves() == 0 && moved.moves() == 1, "Legal move spawns exactly one tile");
        check(moved.score() == 0, "Sliding alone earns no reward");
    }
    private static int nonempty(Board board) { int count = 0; for (byte cell : board.cells()) if (cell != 0) count++; return count; }
    private static long mass(Board board) { long sum = 0; for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) sum += board.tile(r,c); return sum; }
    private static void determinism() {
        RandomSource first = new RandomSource(515), second = new RandomSource(515), actions = new RandomSource(77);
        Board a = Board.start(first), b = Board.start(second);
        while (!a.gameOver()) {
            int action = Learner.randomAction(a.legalMask(), actions);
            long beforeMass = mass(a), beforeScore = a.score();
            a = a.step(Direction.at(action), first); b = b.step(Direction.at(action), second);
            check(Arrays.equals(a.cells(), b.cells()) && a.score() == b.score(), "Seeded games reproduce exactly");
            check(mass(a) - beforeMass == 2 || mass(a) - beforeMass == 4, "Tile mass changes only by spawning");
            check(a.score() >= beforeScore && (a.score() - beforeScore) % 4 == 0, "Score reflects legal merges");
        }
        check(b.gameOver(), "Both seeded games terminate together");
    }
    private static void networkLearns() {
        Network network = new Network(new RandomSource(37));
        byte[] board = row(2, 4, 8, 16).cells();
        double before = Math.abs(network.predict(board)[2] - 6.0);
        for (int i = 0; i < 180; i++) network.fit(new byte[][]{board}, new int[]{2}, new double[]{6.0});
        double after = Math.abs(network.predict(board)[2] - 6.0);
        check(after < before / 10, "Neural model must actually learn a score target");
    }
    private static byte[] learnerBytes(Learner learner) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { learner.write(out); }
        return bytes.toByteArray();
    }
    private static byte[] legacyLearnerBytes(Learner learner) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { learner.writeLegacy(out); }
        return bytes.toByteArray();
    }
    private static byte[] insightBytes(TrainingState state) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { LearningInsights.write(out, state.insights); }
        return bytes.toByteArray();
    }
    private static double fact(BoardFacts.Action facts, String name) {
        for (int i = 0; i < BoardFacts.DEFINITIONS.size(); i++) if (BoardFacts.DEFINITIONS.get(i).name().equals(name)) return facts.values()[i];
        throw new AssertionError("Missing vocabulary term " + name);
    }
    private static void near(double a, double b, String message) { check(Math.abs(a - b) <= 1e-8 * Math.max(1, Math.abs(b)), message + ": " + a + " / " + b); }
    private static void interpretableFacts() throws Exception {
        Board source = row(2,2,2,4);
        var left = BoardFacts.extract(source, Direction.LEFT); var right = BoardFacts.extract(source, Direction.RIGHT);
        near(left.immediate(), 4, "Only official immediate points"); near(right.immediate(), 4, "Equal points across moves");
        near(fact(left, "Next-slide merges before spawn: LEFT"), 0, "Separated 4 tiles cannot merge immediately");
        near(fact(right, "Next-slide merges before spawn: RIGHT"), 1, "New adjacent 4 tiles can merge next slide");
        near(fact(right, "New merged tile at r1c3"), 2, "Merge result records the correct destination and exponent");
        var trace = source.analyze(Direction.RIGHT);
        check(trace.tiles().size() == 4, "Trace includes every source tile exactly once");
        check(trace.tiles().stream().filter(Board.TileMotion::merged).count() == 2, "Trace marks both participants in a merge");
        check(Arrays.equals(trace.board().cells(), source.slide(Direction.RIGHT).cells()), "Trace uses the actual movement engine");
        Board risky = Board.of(2,4,2,4, 4,2,4,2, 2,4,2,4, 0,4,2,4);
        var risk = BoardFacts.extract(risky, Direction.LEFT);
        near(fact(risk, "Chance of game over after spawn"), 0.9, "Exact weighted spawn risk, not outcome counts");
        double total = 0, twos = 0;
        Board moved = source.slide(Direction.RIGHT);
        for (var spawn : moved.spawnOutcomes()) {
            total += spawn.probability();
            long gained = mass(spawn.board()) - mass(moved);
            if (gained == 2) twos += spawn.probability();
            check(gained == 2 || gained == 4, "Enumerated spawn adds only a legal tile");
            check(nonempty(spawn.board()) == nonempty(moved) + 1, "Enumerated spawn occupies one cell");
        }
        near(total, 1, "Spawn probabilities sum to one"); near(twos, .9, "Spawn weights preserve 90/10 rule");
        RandomSource random = new RandomSource(27); Board board = Board.start(random);
        for (int move = 0; move < 80 && !board.gameOver(); move++) {
            for (Direction direction : Direction.values()) if ((board.legalMask() & (1 << direction.ordinal())) != 0) {
                var facts = BoardFacts.extract(board, direction);
                for (int i = 0; i < facts.values().length; i++) {
                    var definition = BoardFacts.DEFINITIONS.get(i); double value = facts.values()[i] * definition.scale();
                    check(Double.isFinite(value) && value >= -1e-9 && value <= definition.maximum() + 1e-8, "Vocabulary range: " + definition.name());
                }
            }
            board = board.step(Direction.at(Learner.randomAction(board.legalMask(), random)), random);
        }
        AdditiveModel model = new AdditiveModel();
        var initial = model.explain(source, Direction.RIGHT);
        check(initial.contributions().stream().filter(c -> c.name().equals("New merged tile at r1c4"))
                .allMatch(c -> c.observation().equals("no merge here")), "An occupied, unmerged cell is not described as empty");
        check(initial.contributions().stream().filter(c -> c.name().equals("Nearest equal tile from r2c1"))
                .allMatch(c -> c.observation().equals("cell empty")), "Empty source cells are labelled explicitly");
        near(initial.points(), 0, "The entire untrained action value is zero, including immediate points");
        for (var c : initial.contributions()) near(c.points(), 0, "Every contribution is learned, with no fixed score bonus");
        check(initial.contributions().stream().anyMatch(c -> c.name().equals("Immediate points") && c.observation().equals("4.0 points")),
                "Immediate score is still an observable fact");
        for (int i = 0; i < 100; i++) model.fit(new byte[][]{source.cells()}, new int[]{Direction.RIGHT.ordinal()}, new double[]{3});
        check(Math.abs(model.predict(source.cells())[Direction.RIGHT.ordinal()] - 3) < .001, "Additive curves learn positive targets");
        for (int i = 0; i < 160; i++) model.fit(new byte[][]{source.cells()}, new int[]{Direction.RIGHT.ordinal()}, new double[]{-1});
        check(model.predict(source.cells())[Direction.RIGHT.ordinal()] < -.99, "Contributions can learn negative values too");
        AdditiveModel delayed = new AdditiveModel();
        int scoring = Direction.RIGHT.ordinal(), waiting = Direction.DOWN.ordinal();
        check(source.slide(Direction.RIGHT).score() == 4 && source.slide(Direction.DOWN).score() == 0,
                "Test alternatives have different immediate rewards");
        for (int i = 0; i < 600; i++) delayed.fit(new byte[][]{source.cells(), source.cells()},
                new int[]{scoring, waiting}, new double[]{1, 4});
        check(delayed.predict(source.cells())[waiting] > delayed.predict(source.cells())[scoring],
                "Learned returns can favour a move with zero immediate points over a scoring move");
        faithfulExplanations(Learner.version13ForCompatibility(9));
    }
    private static void untrainedPolicy() throws Exception {
        Learner learner = Learner.version13ForCompatibility(42); byte[] original = learnerBytes(learner);
        Board board = row(2,2,2,4); int legal = board.legalMask(), seen = 0;
        for (int a = 0; a < 4; a++) if ((legal & (1 << a)) != 0)
            near(learner.predictions(board)[a], 0, "Untrained values tie regardless of immediate score");
        RandomSource choices = new RandomSource(901), baseline = new RandomSource(901);
        for (int i = 0; i < 1024; i++) {
            int selected = learner.action(board, choices);
            check(selected == Learner.randomAction(legal, baseline), "Tied action selection matches uniform random play exactly");
            seen |= 1 << selected;
        }
        check(seen == legal, "Repeated visits can select every legal action, rather than a fixed tie direction");
        long[] scores = Trainer.evaluateAgent(learner, 200, 9876);
        check(Arrays.equals(scores, Trainer.evaluateAgent(null, 200, 9876)), "All 200 untrained evaluation scores exactly match the random baseline");
        var snapshot = LearningInsights.capture(0, learner);
        for (int i = 0; i < snapshot.probes().size(); i++) {
            var probe = snapshot.probes().get(i);
            check(probe.bestMask() == LearningInsights.EXAMPLES.get(i).board().legalMask(), "Initial insights report all legal moves tied");
            check((probe.bestMask() & (1 << probe.selected())) != 0, "The diagnostic selection is among the tied moves");
        }
        check(Arrays.equals(original, learnerBytes(learner)), "Frozen action choices, evaluations and insights preserve all training state");
        System.out.printf("Untrained policy and random baseline: identical scores in 200 games, mean %,.1f%n", Arrays.stream(scores).average().orElseThrow());
    }
    private static void faithfulExplanations(Learner learner) throws Exception {
        byte[] before = learnerBytes(learner);
        for (var example : LearningInsights.EXAMPLES) {
            Board board = example.board(); double[] predictions = learner.predictions(board);
            int preferred = learner.action(board, new RandomSource(71)), other = MoveExplanation.alternative(learner, board, preferred);
            for (Direction direction : Direction.values()) if ((board.legalMask() & (1 << direction.ordinal())) != 0) {
                var explanation = learner.explain(board, direction);
                near(explanation.points(), predictions[direction.ordinal()], "Explanations use actual action predictions");
                near(explanation.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum(), explanation.points(), "All named contributions add up exactly");
                near(Arrays.stream(explanation.grouped()).sum(), explanation.points(), "Grouped overview matches full explanation");
            }
            var contrast = MoveExplanation.compare(learner, board, Direction.at(preferred), Direction.at(other));
            var reverse = MoveExplanation.compare(learner, board, Direction.at(other), Direction.at(preferred));
            near(contrast.reasons().stream().mapToDouble(MoveExplanation.Reason::advantage).sum(), contrast.advantage(), "Reasons account for the full move advantage");
            near(reverse.advantage(), -contrast.advantage(), "Worse-move explanation reverses the comparison");
        }
        LearningInsights.capture(0, learner);
        check(Arrays.equals(before, learnerBytes(learner)), "Explaining and recording insights cannot modify learned state or RNGs");
    }
    private static void legacyCheckpoint(Path root) throws Exception {
        Learner neural = new Learner(51, Learner.Kind.NEURAL);
        Path legacy = root.resolve("legacy-v1.model");
        try (DataOutputStream out = new DataOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(legacy)))) {
            out.writeInt(0x32303438); out.writeInt(1); out.writeLong(51); out.writeInt(100); out.writeInt(4);
            out.writeLong(51); out.writeInt(0); out.writeLong(0); out.writeDouble(-1);
            byte[] bytes = legacyLearnerBytes(neural); out.write(bytes, 4, bytes.length - 4);
            out.writeInt(0); out.writeInt(0);
        }
        TrainingState loaded = Checkpoint.load(legacy);
        check(loaded.learner.kind() == Learner.Kind.NEURAL, "Version 1 retains the neural learner");
        check(Arrays.equals(learnerBytes(neural), learnerBytes(loaded.learner)), "Legacy conversion preserves every neural and RNG byte");
        Path modern = root.resolve("legacy-resaved.model"); Checkpoint.save(modern, loaded);
        check(Arrays.equals(learnerBytes(neural), learnerBytes(Checkpoint.load(modern).learner)), "Version 1 can be saved in version 3 without relearning");
    }
    private static void checkpointPolicy(Path root) throws Exception {
        Path oldAdditive = root.resolve("old-immediate-policy.model"), oldNeural = root.resolve("legacy-v2-neural.model");
        Learner neural = new Learner(51, Learner.Kind.NEURAL);
        for (boolean interpretable : new boolean[]{true, false}) {
            Path path = interpretable ? oldAdditive : oldNeural;
            try (DataOutputStream out = new DataOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(path)))) {
                out.writeInt(0x32303438); out.writeInt(2); out.writeLong(51); out.writeInt(100); out.writeInt(4);
                out.writeLong(51); out.writeInt(0); out.writeLong(0); out.writeDouble(-1);
                if (interpretable) {
                    out.writeInt(Learner.Kind.INTERPRETABLE.ordinal()); out.writeLong(51); out.writeLong(0); out.writeDouble(0);
                    for (int estimator = 0; estimator < 2; estimator++) {
                        out.writeInt(1); out.writeInt(12930); out.writeLong(0);
                        for (int weight = 0; weight < 12930; weight++) out.writeDouble(0);
                    }
                    out.writeInt(0); out.writeInt(0); // Empty replay buffer.
                } else out.write(legacyLearnerBytes(neural));
                out.writeInt(0); out.writeInt(0); out.writeInt(0); // Games, evaluations, insights.
            }
        }
        byte[] original = Files.readAllBytes(oldAdditive); boolean rejected = false;
        try { Checkpoint.load(oldAdditive); }
        catch (IOException e) { rejected = e.getMessage().contains("old immediate-score policy") && e.getMessage().contains("Start a new"); }
        check(rejected, "Old interpretable weights cannot silently carry over into the new policy");
        check(Arrays.equals(original, Files.readAllBytes(oldAdditive)), "Rejecting an old policy preserves its checkpoint file");
        check(Arrays.equals(learnerBytes(neural), learnerBytes(Checkpoint.load(oldNeural).learner)), "Version 2 neural checkpoints remain compatible");
    }
    private static TrainingState persistence(Path root, Learner.Kind kind) throws Exception {
        TrainingState live = new TrainingState(123, 2, 4, kind);
        byte[] untrained = learnerBytes(live.learner);
        Trainer.run(live, root.resolve("original"), 4, new AtomicBoolean(), ignored -> {});
        check(live.games.size() == 4 && live.learner.updates() > 0, "Training completes games and updates model");
        check(!Arrays.equals(untrained, learnerBytes(live.learner)), "Training retains learned state");
        Path file = root.resolve("original/latest.model");
        TrainingState resumed = Checkpoint.load(file);
        check(resumed.learner.kind() == kind, "Checkpoint retains learner type");
        check(Arrays.equals(insightBytes(live), insightBytes(resumed)), "Exact explanation milestones survive loading");
        check(Arrays.equals(learnerBytes(live.learner), learnerBytes(resumed.learner)), "All optimizer, replay and random state survive loading");
        check(resumed.reviewEnabled && resumed.reviews.summaries().size() == 4, "Review setting and every completed game's summary are saved");
        check(Arrays.equals(reviewBytes(live), reviewBytes(resumed)), "Review history and review state survive loading");
        Board sample = Board.start(new RandomSource(17));
        check(Arrays.equals(live.learner.predictions(sample), resumed.learner.predictions(sample)), "Reload preserves predictions exactly");
        byte[] beforeEvaluation = learnerBytes(live.learner);
        byte[] reviewsBeforeEvaluation = reviewBytes(live);
        long[] first = Trainer.evaluateAgent(live.learner, 6, 2026), second = Trainer.evaluateAgent(live.learner, 6, 2026);
        check(Arrays.equals(first, second), "Frozen evaluation is reproducible");
        check(Arrays.equals(beforeEvaluation, learnerBytes(live.learner)), "Evaluation cannot change training state");
        check(Arrays.equals(reviewsBeforeEvaluation, reviewBytes(live)), "Evaluation does not review games or change review randomness");
        Trainer.run(live, root.resolve("continuous"), 2, new AtomicBoolean(), ignored -> {});
        Trainer.run(resumed, root.resolve("reloaded"), 2, new AtomicBoolean(), ignored -> {});
        check(live.games.equals(resumed.games), "Resumed games exactly match continued games");
        check(Arrays.equals(learnerBytes(live.learner), learnerBytes(resumed.learner)), "Continued learning is bit-for-bit identical after reload");
        check(Arrays.equals(reviewBytes(live), reviewBytes(resumed)), "Continued game-boundary learning is bit-for-bit identical after reload");
        check(live.gameRandom.state() == resumed.gameRandom.state(), "Game seed sequence survives resume");
        Trainer.run(resumed, root.resolve("reloaded"), 1, new AtomicBoolean(), ignored -> {});
        check(resumed.games.size() == 7, "Resuming adds games to existing history");
        check(resumed.games.stream().map(TrainingState.GameResult::seed).distinct().count() == resumed.games.size(),
                "Every training game receives a different seed, including after resuming");
        check(Files.readAllLines(root.resolve("reloaded/games.csv")).size() == 8, "CSV has exactly one row per completed game");
        check(Files.readAllLines(root.resolve("reloaded/game-reviews.csv")).size() == 8, "Review CSV has exactly one row per reviewed game");
        for (var review : resumed.reviews.summaries()) {
            check(review.moves() == resumed.games.get(review.game() - 1).moves(), "The review covers every move in the completed game");
            for (var move : review.highlights()) {
                check(move.remaining() == review.score() - move.step().scoreBefore(), "Each retrospective target is the actual remaining score");
                check(Double.isFinite(move.before()) && Double.isFinite(move.after()), "Review reports actual finite before/after estimates");
            }
        }
        if (kind == Learner.Kind.INTERPRETABLE) {
            var initial = resumed.evaluations.get(0);
            check(Arrays.equals(initial.scores(), initial.randomScores()), "The saved before-learning milestone equals random play");
            check(resumed.insights.size() == resumed.evaluations.size(), "Each evaluation records fixed-board explanations");
            check(Files.readAllLines(root.resolve("reloaded/learning-insights.csv")).size() > 50, "Learning reasons are exported");
            faithfulExplanations(resumed.learner);
        }
        check(Files.exists(root.resolve("reloaded/best.model")), "Fork and resume retain a playable best checkpoint");
        TrainingState stopped = new TrainingState(42, 2, 2);
        Trainer.run(stopped, root.resolve("stopped"), 100, new AtomicBoolean(true), ignored -> {});
        check(Checkpoint.load(root.resolve("stopped/latest.model")).games.isEmpty(), "Stop before first game still saves a valid checkpoint");
        byte[] damaged = Files.readAllBytes(file); damaged[damaged.length / 2] ^= 0x7f;
        Path corrupt = root.resolve("corrupt.model"); Files.write(corrupt, damaged);
        boolean rejected = false;
        try { Checkpoint.load(corrupt); } catch (IOException e) { rejected = true; }
        check(rejected, "Damaged checkpoint is rejected");
        Path locked = root.resolve("locked"); Files.createDirectories(locked);
        try (var channel = FileChannel.open(locked.resolve("training.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            rejected = false;
            try { Trainer.run(new TrainingState(1, 2, 2), locked, 1, new AtomicBoolean(), ignored -> {}); }
            catch (IOException e) { rejected = true; }
            check(rejected, "Concurrent writers are rejected");
        }
        return resumed;
    }
    private static void rendering(TrainingState state, Path directory) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Workbench workbench = new Workbench(); workbench.setSize(1300, 920); workbench.preview(state);
                render(workbench, directory.resolve("ui-training.png"));
                workbench.previewWatch(); render(workbench, directory.resolve("ui-playback.png"));
                workbench.previewInsights(); render(workbench, directory.resolve("ui-insights.png"));
                workbench.setSize(1120,820); render(workbench,directory.resolve("ui-rankings-small.png")); workbench.setSize(1300,920);
                workbench.previewExampleInsights(); render(workbench,directory.resolve("ui-example-insights.png"));
                byte[] before = reviewBytes(state), model = learnerBytes(state.learner);
                workbench.previewReviews(); render(workbench, directory.resolve("ui-reviews.png"));
                ((javax.swing.JTabbedPane) field(workbench, "resultViews")).setSelectedIndex(3);
                render(workbench, directory.resolve("ui-exploration.png"));
                workbench.previewReviews();
                check(Arrays.equals(before, reviewBytes(state)) && Arrays.equals(model, learnerBytes(state.learner)), "Browsing reviews never trains the model");
                workbench.setSize(1120, 820); render(workbench, directory.resolve("ui-reviews-small.png"));
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        check(Files.size(directory.resolve("ui-training.png")) > 10000, "Training dashboard renders headlessly");
        check(Files.size(directory.resolve("ui-playback.png")) > 10000, "Playback dashboard renders headlessly");
        check(Files.size(directory.resolve("ui-insights.png")) > 10000, "Learning explanations render headlessly");
        check(Files.size(directory.resolve("ui-reviews.png")) > 10000, "Historical game reviews render headlessly");
    }
    private static byte[] reviewBytes(TrainingState state) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) { state.reviews.write(out); }
        return bytes.toByteArray();
    }
    private static void outcomeReviews(Path root) throws Exception {
        Board board = row(2, 0, 0, 0); int action = Direction.RIGHT.ordinal();
        check(board.slide(Direction.RIGHT).score() == 0, "Review example earns no immediate points");
        Learner learner = Learner.version13ForCompatibility(21);
        OutcomeReview review = new OutcomeReview(21);
        var step = new OutcomeReview.Step(board.cells(), action, 0, 0, true);
        var positive = review.finish(learner, java.util.List.of(step), 1000, java.util.List.of());
        check(learner.predictions(board)[action] > 0, "Completed-game replay teaches an early zero-point move");
        check(positive.highlights().get(0).remaining() == 1000 && positive.exploratory() == 1, "Exploratory choices remain part of the learning evidence");
        boolean legacyReturnRejected = false;
        try { learner.learnReturns(new byte[][]{board.cells()}, new int[]{action}, new double[]{1000}, 1); }
        catch (IllegalStateException expected) { legacyReturnRejected = true; }
        check(legacyReturnRejected, "Stable learners reject the retired whole-game return objective");

        // A bad game is one sample in lifetime evidence, rather than a direct rewrite of old weights.
        Learner averaged = Learner.version13ForCompatibility(4);
        for (int i = 1; i <= 200; i++) averaged.completeEpisode(new byte[][]{board.cells()}, new int[]{action}, new long[]{0},
                i % 2 == 0 ? 300 : 100, i);
        double beforeBad = averaged.predictions(board)[action];
        averaged.completeEpisode(new byte[][]{board.cells()}, new int[]{action}, new long[]{0}, 0, 201);
        double afterBad = averaged.predictions(board)[action];
        check(Math.abs(beforeBad - 200) < 10 && Math.abs(afterBad - beforeBad) < 10,
                "One disappointing game preserves the long-term average despite mixed replay: " + beforeBad + " -> " + afterBad);
        check(averaged.replaySize() == 201 && averaged.lifetimeReplaySize() == 201,
                "Recent and lifetime memories retain completed-game evidence");
        double[] priorities = {1, 2, 5}, gradients = {-3, 4, 2}; double weighted = 0, probabilities = 0;
        for (int i = 0; i < priorities.length; i++) {
            double p = OutcomeReview.probability(priorities[i], 3, 8);
            weighted += p * (1 / (3 * p)) * gradients[i]; probabilities += p;
        }
        check(Math.abs(probabilities - 1) < 1e-12 && Math.abs(weighted - 1) < 1e-12,
                "Importance weighting corrects extra replay relative to uniform game sampling");
        check(OutcomeReview.priority(5000, 100, 10000, 2000) == OutcomeReview.priority(15000, 100, 10000, 2000),
                "Equally surprising high and low games have equal review priority");
        check(OutcomeReview.priority(100000, 3, 1000, 1) == 1 && OutcomeReview.priority(100000, 100, 1000, 0) == 5,
                "Small-sample and zero-variance baselines cannot create unbounded priorities");

        Path legacy = root.resolve("legacy-v3.model");
        Learner original = Learner.legacyForCompatibility(81, Learner.Kind.INTERPRETABLE);
        try (DataOutputStream out = new DataOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(legacy)))) {
            out.writeInt(0x32303438); out.writeInt(3); out.writeLong(81); out.writeInt(100); out.writeInt(2);
            out.writeLong(81); out.writeInt(0); out.writeLong(0); out.writeDouble(-1);
            original.writeLegacy(out); out.writeInt(0); out.writeInt(0); out.writeInt(0);
        }
        TrainingState old = Checkpoint.load(legacy);
        check(!old.reviewEnabled && old.reviews.summaries().isEmpty(), "Version 3 loads with its original learning setting");
        check(Arrays.equals(learnerBytes(old.learner), learnerBytes(original)), "Loading an old model does not adjust any learned values");
        Trainer.run(old, root.resolve("reviews-off"), 2, new AtomicBoolean(), ignored -> {});
        check(old.reviews.summaries().isEmpty() && old.reviews.updates() == 0, "Disabling after-game learning retains the original learner path");
        old.reviewEnabled = true; boolean rejected = false;
        try { Trainer.run(old, root.resolve("reviews-off"), 1, new AtomicBoolean(), ignored -> {}); }
        catch (IOException expected) { rejected = true; }
        check(rejected, "Changing the learning setting cannot overwrite an existing run");
        Trainer.run(old, root.resolve("review-fork"), 2, new AtomicBoolean(), ignored -> {});
        check(old.reviews.summaries().size() == 2 && old.reviews.summaries().get(0).game() == 3,
                "A fork starts reviewing future games without fabricating past trajectories");
        check(!Checkpoint.load(root.resolve("reviews-off/latest.model")).reviewEnabled, "Review fork preserves the original checkpoint");
        byte[] bytes = reviewBytes(old);
        // The RNG occupies eight bytes; corrupt the persisted update count without breaking gzip.
        java.util.Arrays.fill(bytes, 8, 16, (byte) 0xff); rejected = false;
        try { OutcomeReview.read(new DataInputStream(new ByteArrayInputStream(bytes)), old.games); }
        catch (IOException expected) { rejected = true; }
        check(rejected, "Malformed review state is rejected");
        TrainingState retained = new TrainingState(7, 100, 2); retained.learner = Learner.version13ForCompatibility(7 ^ 0x4c4541524eL); // replay-specific checks
        for (int i = 0; i < 40; i++) {
            long score = 1000 + i * 4;
            retained.reviews.finish(retained.learner, java.util.List.of(step), score, retained.games);
            retained.games.add(new TrainingState.GameResult(i + 1, 1, i, score, 2, 1, 1, 0));
        }
        check(retained.reviews.retainedGames() == 0 && retained.reviews.summaries().size() == 40
                        && retained.learner.replaySize() == 40 && retained.learner.lifetimeReplaySize() == 40,
                "Stable reviews retain summaries while trajectory evidence moves to shared replay");
        TrainingState copy = new TrainingState(7, 100, 2);
        copy.learner = Learner.read(new DataInputStream(new ByteArrayInputStream(learnerBytes(retained.learner))));
        copy.reviews = OutcomeReview.read(new DataInputStream(new ByteArrayInputStream(reviewBytes(retained))), retained.games);
        retained.reviews.finish(retained.learner, java.util.List.of(step), 1160, retained.games);
        copy.reviews.finish(copy.learner, java.util.List.of(step), 1160, retained.games);
        check(Arrays.equals(reviewBytes(retained), reviewBytes(copy)) && Arrays.equals(learnerBytes(retained.learner), learnerBytes(copy.learner)),
                "Stable replay and completed-game learning resume exactly after reload");
    }
    private static Object field(Object panel, String name) throws ReflectiveOperationException {
        var field = panel.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(panel);
    }
    private static void desktopSelection() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                Workbench panel = new Workbench(); TrainingState fresh = new TrainingState(42, 100, 4); panel.preview(fresh);
                byte[] original = learnerBytes(fresh.learner);
                Board board = (Board) field(panel, "board"); int selected = (Integer) field(panel, "nextAction");
                long actionState = ((RandomSource) field(panel, "actionRandom")).state();
                long spawnState = ((RandomSource) field(panel, "spawnRandom")).state();
                Object explanation = field(panel, "explanation");
                for (int i = 0; i < 3; i++) ((javax.swing.JButton) field(panel, "pause")).doClick(0);
                var comparisons = (javax.swing.JComboBox<?>) field(explanation, "chosen");
                for (int i = 0; i < comparisons.getItemCount(); i++) comparisons.setSelectedIndex(i);
                ((javax.swing.JCheckBox) field(explanation, "unchanged")).doClick(0);
                check((Integer) field(panel, "nextAction") == selected, "Inspecting explanations and pausing cannot reroll the pending move");
                check(((RandomSource) field(panel, "actionRandom")).state() == actionState && ((RandomSource) field(panel, "spawnRandom")).state() == spawnState,
                        "Inspecting a decision consumes no gameplay randomness");
                check(((javax.swing.JTextArea) field(explanation, "narrative")).getText().contains("selected randomly"), "Simulation explains tied estimates as a random selection");
                Board expected = board.step(Direction.at(selected), new RandomSource(spawnState));
                ((javax.swing.JButton) field(panel, "step")).doClick(0);
                Board actual = (Board) field(panel, "board");
                check(Arrays.equals(expected.cells(), actual.cells()) && expected.score() == actual.score(), "Step executes exactly the move shown in its explanation");
                ((javax.swing.JButton) field(panel, "reset")).doClick(0);
                Board restarted = (Board) field(panel, "board"); int first = (Integer) field(panel, "nextAction");
                ((javax.swing.JButton) field(panel, "reset")).doClick(0);
                check(Arrays.equals(restarted.cells(), ((Board) field(panel, "board")).cells()) && first == (Integer) field(panel, "nextAction"),
                        "Restarting a simulation seed reproduces the board and tied move selection");
                check(Arrays.equals(original, learnerBytes(fresh.learner)), "Simulation does not change learned weights or training randomness");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
    private static void desktopStopAndSave(Path root) throws Exception {
        Workbench[] panel = new Workbench[1];
        Path directory = root.resolve("desktop-stop");
        SwingUtilities.invokeAndWait(() -> {
            try {
                panel[0] = new Workbench();
                ((javax.swing.JTextField) field(panel[0], "folder")).setText(directory.toString());
                ((javax.swing.JSpinner) field(panel[0], "games")).setValue(10000);
                ((javax.swing.JButton) field(panel[0], "start")).doClick();
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        boolean[] busy = {true}, stopped = {false};
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (busy[0] && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    var table = (javax.swing.table.DefaultTableModel) field(panel[0], "tableModel");
                    if (table.getRowCount() > 0 && !stopped[0]) {
                        ((javax.swing.JButton) field(panel[0], "stop")).doClick(); stopped[0] = true;
                    }
                    busy[0] = (Boolean) field(panel[0], "busy");
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            Thread.sleep(20);
        }
        if (busy[0]) SwingUtilities.invokeAndWait(() -> {
            try { ((AtomicBoolean) field(panel[0], "stopRequested")).set(true); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        check(!busy[0] && stopped[0], "Desktop Stop & Save completes its background worker");
        TrainingState saved = Checkpoint.load(directory.resolve("latest.model"));
        check(saved.games.size() > 0 && saved.games.size() < 10000, "Desktop stop saves only completed games");
        check(saved.games.get(saved.games.size() - 1).game() == saved.games.size(), "Desktop saved history is consistent");
    }
    private static void desktopStepBack() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                var panel = new Workbench();
                var takeStep = Workbench.class.getDeclaredMethod("takeStep"); takeStep.setAccessible(true);
                var stepBack = Workbench.class.getDeclaredMethod("stepBack"); stepBack.setAccessible(true);
                check(!((javax.swing.JButton) field(panel, "back")).isEnabled(), "Step back is off before any move");
                for (int i = 0; i < 5; i++) takeStep.invoke(panel);
                game.Board before = (game.Board) field(panel, "board");
                takeStep.invoke(panel); byte[] forward = ((game.Board) field(panel, "board")).cells();
                stepBack.invoke(panel);
                check(field(panel, "board") == before, "Step back restores the previous board");
                takeStep.invoke(panel);
                check(java.util.Arrays.equals(forward, ((game.Board) field(panel, "board")).cells()), "Stepping forward again replays the same move and new tile");
                for (int i = 0; i < 6; i++) stepBack.invoke(panel);
                check(((game.Board) field(panel, "board")).moves() == 0 && !((javax.swing.JButton) field(panel, "back")).isEnabled(), "Step back reaches the start of the game, then stops");
            } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        });
    }
    private static void desktopRunSeeds(Path root) throws Exception {
        Workbench[] panel = new Workbench[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                panel[0] = new Workbench(); panel[0].setSize(1120, 820); layout(panel[0]);
                check(((javax.swing.JCheckBox) field(panel[0], "randomSeed")).isSelected(), "New desktop runs default to automatic seeds");
                check(!((javax.swing.JSpinner) field(panel[0], "seed")).isEnabled(), "Automatic seed mode disables manual editing");
                var seed = (javax.swing.JSpinner) field(panel[0], "seed");
                ((javax.swing.JSpinner.NumberEditor) seed.getEditor()).getTextField().setText("-9003025899957801548"); seed.commitEdit();
                check(((Number) seed.getValue()).longValue() == -9003025899957801548L, "Pasted 64-bit seeds retain every digit");
                var stop = (javax.swing.JButton) field(panel[0], "stop");
                check(stop.getY() + stop.getHeight() <= stop.getParent().getHeight(), "Seed controls fit at the minimum window width");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        TrainingState first = desktopOneGame(panel[0], root.resolve("auto-seed-first"), null);
        TrainingState second = desktopOneGame(panel[0], root.resolve("auto-seed-second"), null);
        check(first.seed != second.seed, "Starting another run in the same window chooses a fresh root seed");
        TrainingState reproduced = desktopOneGame(panel[0], root.resolve("fixed-seed-repeat"), first.seed);
        check(reproduced.seed == first.seed && reproduced.games.equals(first.games), "An explicitly chosen seed reproduces the original game history");
        check(Arrays.equals(learnerBytes(first.learner), learnerBytes(reproduced.learner)), "Reproducing a generated seed restores identical learning, replay and RNG state");
    }
    private static TrainingState desktopOneGame(Workbench panel, Path directory, Long fixedSeed) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                var automatic = (javax.swing.JCheckBox) field(panel, "randomSeed");
                if (automatic.isSelected() != (fixedSeed == null)) automatic.doClick(0);
                var seed = (javax.swing.JSpinner) field(panel, "seed");
                if (fixedSeed != null) seed.setValue(fixedSeed);
                ((javax.swing.JTextField) field(panel, "folder")).setText(directory.toString());
                ((javax.swing.JSpinner) field(panel, "games")).setValue(1);
                ((javax.swing.JButton) field(panel, "start")).doClick(0);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        boolean[] busy = {true}; long deadline = System.nanoTime() + 20_000_000_000L;
        while (busy[0] && System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> {
                try { busy[0] = (Boolean) field(panel, "busy"); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            if (busy[0]) Thread.sleep(20);
        }
        check(!busy[0], "Desktop seed check finishes its one-game training run");
        TrainingState saved = Checkpoint.load(directory.resolve("latest.model"));
        SwingUtilities.invokeAndWait(() -> {
            try {
                var seed = (javax.swing.JSpinner) field(panel, "seed");
                check(((Number) seed.getValue()).longValue() == saved.seed, "The displayed root seed matches the saved run");
                check(seed.isEnabled() == (fixedSeed != null), "Seed editability follows the mode after training finishes");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        return saved;
    }
    private static void layout(Container container) { container.doLayout(); for (Component child : container.getComponents()) if (child instanceof Container c) layout(c); }
    private static void render(Workbench panel, Path path) throws IOException {
        layout(panel); BufferedImage image = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics(); panel.printAll(graphics); graphics.dispose(); ImageIO.write(image, "png", path.toFile());
    }
}
