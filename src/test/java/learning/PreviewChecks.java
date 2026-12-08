package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Real contracts for v8: geometry, score-only adjustment, bounded events, and mature resume. */
public final class PreviewChecks {
    private static int checks;
    private static void check(boolean result, String message) { if (!result) throw new AssertionError(message); checks++; }
    private static byte[] bytes(Learner learner) throws IOException {
        var bytes = new ByteArrayOutputStream(); learner.write(new DataOutputStream(bytes)); return bytes.toByteArray();
    }
    private static byte[] bytes(ExplorationSchedule schedule) throws IOException {
        var bytes = new ByteArrayOutputStream(); schedule.write(new DataOutputStream(bytes)); return bytes.toByteArray();
    }
    private static void explorationResume() throws Exception {
        ExplorationSchedule original = new ExplorationSchedule(917);
        original.seedLengths(new int[]{200});
        boolean foundPair = false;
        for (int game = 0; game < 1000 && !foundPair; game++) {
            original.begin(100_000);
            int consecutive = 0;
            for (int move = 0; move < 200; move++) {
                boolean choice = original.explore(100_000); original.selected(choice, choice);
                consecutive = choice ? consecutive + 1 : 0;
                if (consecutive == 2 && original.report().group() == ExplorationSchedule.Group.LATE) { foundPair = true; break; }
            }
            if (!foundPair) original.finish(200);
        }
        check(foundPair, "Later exploration can occasionally select two consecutive random moves");
        var restored = ExplorationSchedule.read(new DataInputStream(new ByteArrayInputStream(bytes(original))));
        check(!original.explore(100_000) && !restored.explore(100_000), "Resuming after a random pair still gives the next move to the learned policy");
        original.selected(false, false); restored.selected(false, false);
        for (int move = 0; move < 200; move++) {
            boolean choice = original.explore(100_000), resumed = restored.explore(100_000);
            check(choice == resumed, "Mid-game resume preserves subsequent exploration choices");
            original.selected(choice, choice); restored.selected(resumed, resumed);
        }
        check(Arrays.equals(bytes(original), bytes(restored)), "Random-choice history, budget and RNG resume exactly after a pair");

        // Original format-8 scheduler layout, with two forced moves pending and no chance of a new choice.
        var fixture = new ByteArrayOutputStream(); var out = new DataOutputStream(fixture);
        out.writeLong(42); out.writeInt(1); out.writeInt(1);
        for (int i = 0; i < 100; i++) out.writeInt(i == 0 ? 200 : 0);
        out.writeInt(ExplorationSchedule.Group.LATE.ordinal()); out.writeInt(0); out.writeInt(7);
        out.writeInt(1); out.writeInt(1); out.writeInt(2); out.writeInt(150); out.writeDouble(0); out.writeBoolean(true);
        var migrated = ExplorationSchedule.read(new DataInputStream(new ByteArrayInputStream(fixture.toByteArray())), 8);
        check(migrated.report().selections() == 1 && migrated.report().budget() == 7, "Old scheduler migration preserves recorded exploration and budget");
        check(!migrated.explore(100_000), "Loading the original v8 scheduler cancels pending forced burst moves");
    }
    private static Object field(Object object, String name) throws Exception { return OutcomeChecks.field(object, name); }
    public static int run(Path root) throws Exception {
        checks = 0;
        Board board = Board.of(128,0,128,8, 0,0,0,0, 0,0,0,0, 0,0,0,0);
        var facts = PreviewModel.extract(board, Direction.DOWN);
        int left = Direction.LEFT.ordinal() * PreviewModel.PER_DIRECTION;
        check(Math.abs(facts.values()[left + 7] - 1.0 / 13) < 1e-12, "Gap exposure counts its unique empty square among all 13 spawn squares");
        double enumerated = 0;
        for (var spawn : board.slide(Direction.DOWN).spawnOutcomes()) if (spawn.board().tile(3, 1) != 0) enumerated += spawn.probability();
        check(Math.abs(facts.values()[left + 7] - enumerated) < 1e-12, "Analytic gap exposure agrees with independent 2/4 enumeration");
        Board doubleGap = Board.of(128,0,128,8, 64,0,64,16, 0,0,0,0, 0,0,0,0);
        var doubled = PreviewModel.extract(doubleGap, Direction.DOWN);
        check(Math.abs(doubled.values()[left + 7] - .2) < 1e-12, "Two disjoint planned-pair gaps count two of ten empty squares");
        Board low = Board.of(2,0,2,8, 0,0,0,0, 0,0,0,0, 0,0,0,0);
        check(PreviewModel.extract(low, Direction.DOWN).values()[left + 7] == 0, "Low-tile alternative merges are not mislabeled as guaranteed blocked-pair events");

        Learner learner = Learner.version8ForCompatibility(7);
        check(learner.currentLearning() && learner.previewLearning() && !learner.options().terminalBound(), "Preserved v8 models retain their learn-only configuration");
        Board ending = Board.of(2,2,8,16, 32,64,128,256, 512,1024,2,4, 8,16,32,64);
        ((double[]) field(field(learner, "additive"), "weights"))[0] = 100;
        check(learner.predictions(ending)[Direction.LEFT.ordinal()] == 25600, "The default v8 player has no hand-written terminal override");
        var additive = (AdditiveModel) field(learner, "additive"); var relations = (RelationalModel) field(learner, "relations");
        var preview = (PreviewModel) field(learner, "preview");
        double before = learner.predictions(ending)[Direction.LEFT.ordinal()];
        additive.fitContextual(new byte[][]{ending.cells()}, new int[]{Direction.LEFT.ordinal()}, new double[]{4 / Learner.SCORE_SCALE}, relations, null, preview, null);
        check(learner.predictions(ending)[Direction.LEFT.ordinal()] < before, "Actual terminal score feedback lowers a sampled overestimate through joint learning");
        check(Arrays.stream((double[]) field(preview, "weights")).anyMatch(x -> x != 0), "Preview contributions learn from the same observed target");
        var explanation = learner.explain(ending, Direction.LEFT);
        check(explanation.contributions().stream().anyMatch(c -> c.group() == BoardFacts.Group.PREVIEW), "Conditional preview has its own explanation group");
        check(Math.abs(explanation.points() - learner.predictions(ending)[Direction.LEFT.ordinal()]) < 1e-8, "All preview and existing contributions explain the selected value exactly");

        ExplorationSchedule schedule = new ExplorationSchedule(333); schedule.seedLengths(new int[]{200,200,200});
        int[] groups = new int[ExplorationSchedule.Group.values().length], singles = new int[groups.length], pairs = new int[groups.length];
        int explored = 0, longest = 0;
        for (int game = 0; game < 2000; game++) {
            schedule.begin(100_000); var report = schedule.report(); groups[report.group().ordinal()]++;
            int consecutive = 0;
            for (int move = 0; move < 200; move++) {
                boolean explore = schedule.explore(100_000 + move); schedule.selected(explore, explore);
                if (explore) { consecutive++; longest = Math.max(longest, consecutive); }
                else { if (consecutive == 1) singles[report.group().ordinal()]++; else if (consecutive == 2) pairs[report.group().ordinal()]++; consecutive = 0; }
                if (explore) { explored++; check(report.group() != ExplorationSchedule.Group.NONE, "Nonexploratory episodes never randomize");
                    check(report.group() != ExplorationSchedule.Group.LATE || move >= report.activation(), "Later exploration cannot happen before its activation"); }
            }
            if (consecutive == 1) singles[report.group().ordinal()]++; else if (consecutive == 2) pairs[report.group().ordinal()]++;
            check(schedule.report().selections() <= report.budget(), "Actual random moves stay within each episode's budget"); schedule.finish(200);
        }
        check(groups[ExplorationSchedule.Group.NONE.ordinal()] > 1300 && groups[ExplorationSchedule.Group.NONE.ordinal()] < 1500, "Episode assignment follows the 70% no-exploration mixture");
        check(explored / 400000.0 > .004 && explored / 400000.0 < .015, "Observed exploration remains near the intended mature budget without forcing it");
        check(longest == 2, "Mature exploration allows pairs but never three consecutive random selections");
        for (var group : new ExplorationSchedule.Group[]{ExplorationSchedule.Group.LIGHT, ExplorationSchedule.Group.LATE}) {
            int index = group.ordinal();
            check(pairs[index] > 0 && singles[index] > 3 * pairs[index], group + " exploration is mostly single moves with occasional chance pairs");
        }
        explorationResume();

        RandomSource random = new RandomSource(71); Board play = Board.start(random);
        List<StableReplayBuffer.Experience> moves = new ArrayList<>();
        while (!play.gameOver()) {
            int action = Learner.randomAction(play.legalMask(), random); Board next = play.step(Direction.at(action), random);
            moves.add(new StableReplayBuffer.Experience(1, play.cells(), action, (next.score() - play.score()) / Learner.SCORE_SCALE, next.cells(), next.legalMask())); play = next;
        }
        var original = moves.toArray(StableReplayBuffer.Experience[]::new); EventReplay replay = new EventReplay(19);
        replay.addRecent(original); replay.addEvent(original, original.length - 1, -100, false);
        for (int game = 2; game < 4000; game++) {
            var trajectory = new StableReplayBuffer.Experience[original.length];
            for (int i = 0; i < trajectory.length; i++) {
                var e = original[i]; trajectory[i] = new StableReplayBuffer.Experience(game, e.before(), e.action(), e.reward(), e.after(), e.nextMask());
            }
            replay.addRecent(trajectory); replay.addEvent(trajectory, trajectory.length - 1, 100, true);
        }
        check(replay.retainedMoves() <= 131072, "Recent trajectories and lifetime event windows share a fixed retention bound");
        boolean oldEvent = false;
        for (int i = 0; i < 300; i++) {
            var sample = replay.sample(random);
            check(sample.importance() > 0 && sample.importance() <= 2, "Updated sampling mixture has bounded importance weights");
            if (sample.moves()[sample.index()].game() == 1) oldEvent = true;
            replay.refresh(sample, 0);
        }
        check(oldEvent, "An unusual event survives long after its game has left recent trajectory storage");
        var written = new ByteArrayOutputStream(); replay.write(new DataOutputStream(written));
        EventReplay restored = EventReplay.read(new DataInputStream(new ByteArrayInputStream(written.toByteArray())));
        var again = new ByteArrayOutputStream(); restored.write(new DataOutputStream(again));
        check(Arrays.equals(written.toByteArray(), again.toByteArray()), "Event reservoirs, priorities and RNG round-trip exactly");

        TrainingState state = new TrainingState(9183, 100, 2);
        state.learner = Learner.version8ForCompatibility(9183 ^ 0x4c4541524eL);
        var steps = Learner.class.getDeclaredField("steps"); steps.setAccessible(true); steps.setLong(state.learner, 100_000);
        Trainer.run(state, root.resolve("v8-mature"), 8, new AtomicBoolean(), ignored -> {});
        // Format 8 has the same layout here; only the scheduler's sequence counter meant pending burst moves.
        byte[] oldContainer;
        try (var in = new java.util.zip.GZIPInputStream(Files.newInputStream(root.resolve("v8-mature/latest.model")))) { oldContainer = in.readAllBytes(); }
        int newFooter = 52 + bytes(state.learner).length - 1;
        byte[] oldLayout = new byte[oldContainer.length - 1];
        System.arraycopy(oldContainer, 0, oldLayout, 0, newFooter);
        System.arraycopy(oldContainer, newFooter + 1, oldLayout, newFooter, oldLayout.length - newFooter);
        oldContainer = oldLayout;
        oldContainer[7] = 8;
        Path oldPath = root.resolve("v8-before-exploration-fix.model");
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(oldPath))) { out.write(oldContainer); }
        TrainingState migrated = Checkpoint.load(oldPath);
        check(migrated.games.equals(state.games) && migrated.learner.steps() == state.learner.steps()
                && migrated.gameRandom.state() == state.gameRandom.state()
                && Arrays.equals(migrated.learner.predictions(ending), state.learner.predictions(ending)),
                "Original v8 containers retain learned predictions, game history, progress and game RNG under the revised scheduler");
        TrainingState continued = Checkpoint.load(root.resolve("v8-mature/latest.model"));
        Trainer.run(state, root.resolve("v8-mature-live"), 4, new AtomicBoolean(), ignored -> {});
        Trainer.run(continued, root.resolve("v8-mature-resumed"), 4, new AtomicBoolean(), ignored -> {});
        check(state.games.equals(continued.games) && Arrays.equals(bytes(state.learner), bytes(continued.learner)), "Mature exploration schedules and event learning resume bit-for-bit");
        return checks;
    }
}
