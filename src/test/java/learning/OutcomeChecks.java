package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Version 7 learning contracts: bounded terminal values, credit assignment, sampling and compatibility. */
public final class OutcomeChecks {
    private static int checks;
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message); checks++;
    }
    static Object field(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private static byte[] bytes(Learner learner) throws IOException {
        var bytes = new ByteArrayOutputStream(); learner.write(new DataOutputStream(bytes)); return bytes.toByteArray();
    }
    private static void baseline(Learner learner, double value) throws Exception {
        for (String name : new String[]{"additive", "additiveTarget"})
            ((double[]) field(field(learner, name), "weights"))[0] = value;
    }
    public static int run(Path root) throws Exception {
        checks = 0;
        Board ending = Board.of(2,2,8,16, 32,64,128,256, 512,1024,2,4, 8,16,32,64);
        int left = Direction.LEFT.ordinal(), right = Direction.RIGHT.ordinal();
        check(BoardFacts.extract(ending, Direction.LEFT).guaranteedTerminal(), "Every spawn after LEFT ends the fixture game");
        check(!BoardFacts.extract(ending, Direction.RIGHT).guaranteedTerminal(), "A possible terminal spawn is not a certain terminal move");
        Learner learner = Learner.version7ForCompatibility(42); baseline(learner, 100);
        check(learner.predictions(ending)[left] == 4, "A guaranteed final merge cannot be worth more than its four points");
        check(learner.predictions(ending)[right] == 25600, "Uncertain outcomes keep their learned estimate");
        var explanation = learner.explain(ending, Direction.LEFT);
        check(explanation.points() == 4 && explanation.contributions().stream().mapToDouble(AdditiveModel.Contribution::points).sum() == 4,
                "Explanation includes the entire known-terminal correction");
        check(explanation.contributions().get(explanation.contributions().size() - 1).observation().contains("Every possible"), "Rule-derived ceiling is labeled honestly");
        Board zeroEnd = Board.of(0,8,16,32, 64,128,256,512, 1024,2,4,8, 16,32,64,128);
        check(learner.predictions(zeroEnd)[left] == 0, "Guaranteed ending without a merge is worth zero");
        baseline(learner, -10);
        check(learner.predictions(ending)[left] == 0, "Known nonnegative final score bounds negative estimates too");
        Learner fresh = Learner.version7ForCompatibility(11);
        check(fresh.predictions(ending)[left] == 0 && fresh.bestMask(ending) == ending.legalMask(), "Terminal ceiling introduces no initial immediate-score bonus");
        for (int i = 0; i < 100001; i++) fresh.observe(ending, left, ending);
        check(fresh.epsilon() == .01, "Exploration reaches but never falls below one percent");

        RandomSource random = new RandomSource(73); Board board = Board.start(random);
        List<StableReplayBuffer.Experience> episode = new ArrayList<>();
        while (!board.gameOver()) {
            int action = Learner.randomAction(board.legalMask(), random);
            Board next = board.step(Direction.at(action), random);
            episode.add(new StableReplayBuffer.Experience(1, board.cells(), action,
                    (next.score() - board.score()) / Learner.SCORE_SCALE, next.cells(), next.legalMask())); board = next;
        }
        var moves = episode.toArray(StableReplayBuffer.Experience[]::new);
        int start = Math.max(0, moves.length - 8); double expected = 0, discount = 1;
        for (int i = start; i < moves.length; i++) { expected += discount * moves[i].reward(); discount *= .9; }
        check(Math.abs(fresh.sequenceTarget(moves, start) - expected) < 1e-12, "Actual later score reaches an earlier move in one sequence update");
        check(expected > moves[start].reward(), "Fixture contains delayed reward, not only an immediate target");

        // Force a preference at an ordinary next state, then check that an off-policy continuation is cut.
        Board next = Board.start(new RandomSource(31)); AdditiveModel online = (AdditiveModel) field(fresh, "additive");
        int trained = Integer.numberOfTrailingZeros(next.legalMask());
        for (int i = 0; i < 30; i++) online.fit(new byte[][]{next.cells()}, new int[]{trained}, new double[]{100});
        int alternative = next.legalMask() & ~fresh.bestMask(next);
        check(alternative != 0, "Trace-cut fixture has a non-greedy legal move");
        var cut = new StableReplayBuffer.Experience[]{
                new StableReplayBuffer.Experience(1, ending.cells(), right, 0, next.cells(), next.legalMask()),
                new StableReplayBuffer.Experience(1, next.cells(), Integer.numberOfTrailingZeros(alternative), 10, next.cells(), 0)};
        check(fresh.sequenceTarget(cut, 0) == 0, "A non-greedy recorded move cannot propagate its outcome backward through the trace");

        long[] scores = new long[100]; Arrays.fill(scores, 100);
        OutcomeReplay replay = new OutcomeReplay(scores);
        var one = new StableReplayBuffer.Experience[]{moves[moves.length - 1]};
        for (int i = 0; i < 20; i++) replay.add(100, one);
        replay.add(0, one); replay.add(200, one);
        int low = 0, high = 0, ordinary = 0; double lowWeight = 0, highWeight = 0, ordinaryWeight = 0;
        for (int i = 0; i < 100000; i++) {
            var sample = replay.sample(random);
            if (sample.episode().score() == 0) { low++; lowWeight += sample.importance(); }
            else if (sample.episode().score() == 200) { high++; highWeight += sample.importance(); }
            else { ordinary++; ordinaryWeight += sample.importance(); }
        }
        check(low > 2 * ordinary / 20 && high > 2 * ordinary / 20, "Both score tails receive additional replay attention");
        check(Math.abs(lowWeight / (ordinaryWeight / 20) - 1) < .06 && Math.abs(highWeight / (ordinaryWeight / 20) - 1) < .06,
                "Importance correction prevents prioritized games from dominating expected updates");
        check(replay.lowSamples() == low && replay.highSamples() == high, "Displayed counters count actual unusual-game sampling");
        for (int i = 0; i < 140; i++) replay.add(100, moves);
        check(replay.size() <= OutcomeReplay.MAX_GAMES && replay.moveCount() <= OutcomeReplay.MAX_MOVES, "Trajectory retention stays bounded");
        var output = new ByteArrayOutputStream(); replay.write(new DataOutputStream(output));
        var restored = OutcomeReplay.read(new DataInputStream(new ByteArrayInputStream(output.toByteArray())));
        var output2 = new ByteArrayOutputStream(); restored.write(new DataOutputStream(output2));
        check(Arrays.equals(output.toByteArray(), output2.toByteArray()), "Outcome priorities, trajectories, baselines and counters persist exactly");

        Learner v6 = Learner.version6ForCompatibility(89); baseline(v6, 100);
        byte[] v7Container = bytes(v6);
        var v6Bytes = new ByteArrayOutputStream(); v6Bytes.write(v7Container, 0, 6); v6Bytes.write(v7Container, 7, v7Container.length - 7);
        Learner loaded = Learner.read(new DataInputStream(new ByteArrayInputStream(v6Bytes.toByteArray())), 6);
        check(Arrays.equals(bytes(v6), bytes(loaded)), "Version 6 checkpoint loads without changes to any learning state");
        v6.completeEpisode(new byte[][]{ending.cells()}, new int[]{left}, new long[]{0}, 4, 1);
        loaded.completeEpisode(new byte[][]{ending.cells()}, new int[]{left}, new long[]{0}, 4, 1);
        check(Arrays.equals(bytes(v6), bytes(loaded)), "Version 6 continues exactly under the optimized copier");
        double[] weights = ((double[]) field(field(loaded, "additive"), "weights")).clone();
        loaded.upgradeOutcomeLearning(scores);
        check(Arrays.equals(weights, (double[]) field(field(loaded, "additive"), "weights")), "Explicit upgrade retains learned parameters");
        check(loaded.predictions(ending)[left] <= 4 && v6.predictions(ending)[left] > 4, "Bound changes only the explicitly upgraded policy");

        RelationalModel source = new RelationalModel(), target = new RelationalModel();
        var pattern = source.features(ending.cells(), left); Map<Long, double[]> gradient = new HashMap<>();
        source.accumulate(pattern, 1, 1, gradient); source.apply(gradient, 1); target.copyWeightsFrom(source);
        Map<?, ?> destination = (Map<?, ?>) field(target, "table"); var identities = new HashMap<>(destination);
        double oldPrediction = target.predict(pattern); source.apply(gradient, 1);
        check(target.predict(pattern) == oldPrediction, "Target entries are independent of online updates");
        target.copyWeightsFrom(source);
        check(target.predict(pattern) == source.predict(pattern) && destination.entrySet().stream().allMatch(e -> identities.get(e.getKey()) == e.getValue()),
                "Copies retain entry objects while refreshing exact values");
        target.copyWeightsFrom(target); check(target.predict(pattern) == source.predict(pattern), "Self-copy preserves the table");
        RelationalModel second = new RelationalModel(); second.copyWeightsFrom(source);
        source.apply(gradient, 1); second.copyWeightsFrom(source); source.apply(gradient, 1); target.copyWeightsFrom(source);
        check(target.predict(pattern) == source.predict(pattern), "Another destination consuming the journal cannot leave a stale snapshot");
        Board newBoard = Board.start(new RandomSource(23));
        var newPattern = source.features(newBoard.cells(), Integer.numberOfTrailingZeros(newBoard.legalMask()));
        Map<Long, double[]> newGradient = new HashMap<>(); source.accumulate(newPattern, 2, 1, newGradient);
        source.apply(newGradient, 1); target.copyWeightsFrom(source);
        check(target.predict(newPattern) == source.predict(newPattern) && target.parameters() == source.parameters(), "Incremental copies include newly created entries");
        target.apply(newGradient, 1); target.copyWeightsFrom(source);
        check(target.predict(newPattern) == source.predict(newPattern), "Editing a destination forces a full refresh on its next copy");
        second.copyWeightsFrom(target); target.copyWeightsFrom(new RelationalModel()); second.copyWeightsFrom(target);
        check(second.parameters() == 0, "Replacing a source table invalidates downstream snapshots");
        target.copyWeightsFrom(new RelationalModel()); check(target.parameters() == 0, "Copy from a different source removes obsolete target entries");

        TrainingState old = new TrainingState(42, 100, 2); old.learner = v6;
        Path original = root.resolve("upgrade-source.model"); Checkpoint.save(original, old); byte[] originalBytes = Files.readAllBytes(original);
        Path directory = root.resolve("upgrade-fork"); TrainingState upgraded = Trainer.upgrade(original, directory);
        check(upgraded.learner.outcomeLearning() && Checkpoint.load(directory.resolve("latest.model")).learner.outcomeLearning(), "Upgrade creates a resumable v7 checkpoint");
        check(Arrays.equals(originalBytes, Files.readAllBytes(original)), "Upgrade leaves the source checkpoint intact");
        boolean refused = false;
        try { Trainer.upgrade(original, directory); } catch (IOException expectedFailure) { refused = true; }
        check(refused, "Upgrade refuses a populated destination");
        return checks;
    }
}
