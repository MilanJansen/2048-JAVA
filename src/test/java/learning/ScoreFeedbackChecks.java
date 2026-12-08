package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Check the actual score source, exploration boundaries, finite storage and resumption. */
public final class ScoreFeedbackChecks {
    private static int checks;
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); checks++; }
    private static Object field(Object object, String name) throws Exception { return OutcomeChecks.field(object, name); }
    private static byte[] bytes(Learner learner) throws IOException { var b = new ByteArrayOutputStream(); learner.write(new DataOutputStream(b)); return b.toByteArray(); }
    private static void mature(Learner learner) throws Exception { var f = Learner.class.getDeclaredField("steps"); f.setAccessible(true); f.setLong(learner, 100_000); }
    private record Episode(byte[][] boards, int[] actions, long[] scores, boolean[] random, double[] predictions, long finalScore) {}
    private static Episode play(Learner learner, long seed) {
        RandomSource spawn = new RandomSource(seed); Board board = Board.start(spawn);
        List<byte[]> boards = new ArrayList<>(); List<Integer> actions = new ArrayList<>(); List<Long> scores = new ArrayList<>();
        List<Boolean> random = new ArrayList<>(); List<Double> predictions = new ArrayList<>();
        while (!board.gameOver()) {
            var decision = learner.trainingDecision(board);
            boards.add(board.cells()); actions.add(decision.action()); scores.add(board.score()); random.add(decision.exploratory()); predictions.add(decision.prediction());
            Board next = board.step(Direction.at(decision.action()), spawn); learner.observe(board, decision.action(), next); board = next;
        }
        boolean[] explored = new boolean[random.size()]; for (int i = 0; i < explored.length; i++) explored[i] = random.get(i);
        return new Episode(boards.toArray(byte[][]::new), actions.stream().mapToInt(x -> x).toArray(), scores.stream().mapToLong(x -> x).toArray(), explored,
                predictions.stream().mapToDouble(x -> x).toArray(), board.score());
    }
    private static void finish(Learner learner, Episode e, int game) {
        learner.completeEpisode(e.boards, e.actions, e.scores, e.finalScore, game, e.random, e.predictions);
    }
    public static int run(Path root) throws Exception {
        checks = 0; Learner learner = Learner.version10ForCompatibility(831); mature(learner);
        check(learner.boundedScoreFeedback() && learner.learningMethod().contains("v10"), "Preserved v10 models use bounded score feedback");
        var feedback = (ScoreFeedback) field(learner, "scoreFeedback");
        for (int length : new int[]{1, 7, 8, 9, 100, 299, 10000}) {
            int included = 0;
            for (int b = 0; b < length; b++) if (feedback.includeReturns(b, length)) included++;
            check(included == Math.min(8, length), "Longer games cannot expand the full-outcome sampling budget");
        }
        int clean = 0, others = 0; boolean rejectedMissing = false, rejectedExploration = false;
        for (int game = 1; game <= 24; game++) {
            learner.beginEpisode(); var group = learner.explorationReport().group(); Episode episode = play(learner, 222 + game);
            long before = feedback.returnSamples(), eligible = feedback.eligibleGames();
            if (group == ExplorationSchedule.Group.NONE && !rejectedMissing) {
                learner.completeEpisode(episode.boards, episode.actions, episode.scores, episode.finalScore, game);
                check(feedback.returnSamples() == before && feedback.eligibleGames() == eligible, "Missing exploration provenance cannot supply full-return targets");
                rejectedMissing = true; continue;
            }
            if (group == ExplorationSchedule.Group.NONE && !rejectedExploration) {
                episode.random[episode.random.length / 2] = true;
                finish(learner, episode, game);
                check(feedback.returnSamples() == before && feedback.eligibleGames() == eligible, "An exploratory decision disqualifies a nominal NONE game from full-return feedback");
                rejectedExploration = true; continue;
            }
            finish(learner, episode, game);
            if (group == ExplorationSchedule.Group.NONE) {
                clean++;
                check(feedback.returnSamples() - before <= 32, "An actual completed NONE game uses at most 32 outcome samples");
                check(feedback.eligibleGames() == eligible + 1 && feedback.returnSamples() > before, "Only a completed NONE game provides fresh actual-return samples");
                var reading = feedback.readings().get(feedback.readings().size() - 1);
                double actual = 0, recorded = 0;
                for (int i = 0; i < episode.scores.length; i++) { actual += episode.finalScore - episode.scores[i]; recorded += episode.predictions[i]; }
                check(Math.abs(reading.actual() - actual / episode.scores.length) < 1e-9 && Math.abs(reading.prediction() - recorded / episode.scores.length) < 1e-9,
                        "Score accuracy compares actual remaining points with the estimates recorded before learning");
                check(reading.endingReward() == episode.finalScore - episode.scores[episode.scores.length - 1], "Ending feedback uses only official points earned by the final move");
            } else {
                others++; check(feedback.returnSamples() == before && feedback.eligibleGames() == eligible,
                        "LIGHT/LATE games cannot reuse a prior NONE game's return targets");
            }
        }
        check(clean > 0 && others > 0 && rejectedMissing && rejectedExploration, "The provenance checks exercised all relevant paths");
        check(feedback.anchorSamples() > 0, "Direct event moves are actually trained");

        // Reproduce the weakly anchored offset: both estimators predict the same extra 102,400 points.
        Learner inflated = null;
        for (int seed = 0; seed < 100; seed++) {
            var candidate = Learner.version10ForCompatibility(seed); mature(candidate); candidate.beginEpisode();
            if (candidate.explorationReport().group() == ExplorationSchedule.Group.NONE) { inflated = candidate; break; }
        }
        check(inflated != null, "Offset correction fixture uses a genuine NONE assignment");
        for (String name : new String[]{"additive", "additiveTarget"}) ((double[]) field(field(inflated, name), "weights"))[0] = 400;
        Episode offsetGame = play(inflated, 87621);
        Learner withoutReturns = Learner.read(new DataInputStream(new ByteArrayInputStream(bytes(inflated))));
        var setting = Learner.class.getDeclaredField("scoreFeedback"); setting.setAccessible(true); setting.set(withoutReturns, new ScoreFeedback(true, false));
        finish(inflated, offsetGame, 1); finish(withoutReturns, offsetGame, 1);
        double with = 0, without = 0;
        for (int i = 0; i < offsetGame.boards.length; i++) {
            Board board = Board.fromCells(offsetGame.boards[i]);
            with += inflated.predictions(board)[offsetGame.actions[i]];
            without += withoutReturns.predictions(board)[offsetGame.actions[i]];
        }
        check(with < without && with / offsetGame.boards.length < 102400,
                "Actual NONE-game outcomes correct a shared value offset more than prediction-based replay alone");

        // Concrete score trajectories: every later exploratory move starts a separate replay segment.
        Learner source = Learner.version10ForCompatibility(15); source.beginEpisode(); Episode game = play(source, 997);
        var moves = new StableReplayBuffer.Experience[game.boards.length]; int[] starts = new int[moves.length];
        for (int i = 0; i < moves.length; i++) {
            int j = i + 1; byte[] after = j == moves.length ? game.boards[i] : game.boards[j];
            moves[i] = new StableReplayBuffer.Experience(1, game.boards[i], game.actions[i], ((j == moves.length ? game.finalScore : game.scores[j]) - game.scores[i]) / 256.0,
                    after, j == moves.length ? 0 : Board.fromCells(after).legalMask());
            starts[i] = i / 5 * 5;
        }
        EventReplay events = new EventReplay(992); events.addRecent(moves, starts);
        for (int i = 4; i < moves.length; i += 16) events.addEvent(moves, i, -100, false, starts[i]);
        RandomSource choices = new RandomSource(79); boolean direct = false;
        for (int i = 0; i < 300; i++) {
            var sample = events.sample(choices, true);
            check(sample.moves().length <= 5, "Neither retained recent sequences nor event windows cross an exploration boundary");
            if (sample.bucket() >= 0) { direct = true; check(sample.index() == sample.moves().length - 1, "Direct event replay selects the event, not an earlier preparation move"); }
        }
        check(direct, "The replay isolation test included direct event windows");
        var stored = new ByteArrayOutputStream(); events.write(new DataOutputStream(stored));
        events = EventReplay.read(new DataInputStream(new ByteArrayInputStream(stored.toByteArray())));
        for (int i = 0; i < 100; i++) check(events.sample(choices).moves().length <= 5, "Exploration boundaries survive saving and loading");

        Learner focused = Learner.version8ForCompatibility(20260904);
        Board probe = Board.of(2,2,4,8, 16,8,4,2, 0,0,0,0, 0,0,0,0);
        double[] unchanged = focused.predictions(probe);
        focused.upgradeEventReplay();
        check(focused.eventReplayRevision() && !focused.observedReturnLearning()
                        && focused.learningMethod().contains("v11"),
                "The v8 event upgrade enables direct events without complete-game returns");
        check(Arrays.equals(unchanged, focused.predictions(probe)), "The event upgrade changes no learned prediction");
        mature(focused); focused.beginEpisode(); Episode focusedEpisode = play(focused, 8621);
        focusedEpisode.random[focusedEpisode.random.length / 2] = true;
        finish(focused, focusedEpisode, 1);
        var focusedFeedback = (ScoreFeedback) field(focused, "scoreFeedback");
        check(focusedFeedback.anchorSamples() > 0 && focusedFeedback.returnSamples() == 0,
                "The revision trains direct retained events but never samples a complete-game return");
        check((long) field(focusedFeedback, "sequenceBoundaries") > 0,
                "The revision records an explicit boundary at an exploratory decision");
        Learner focusedReloaded = Learner.read(new DataInputStream(new ByteArrayInputStream(bytes(focused))), 11);
        check(Arrays.equals(bytes(focused), bytes(focusedReloaded)) && focusedReloaded.eventReplayRevision(),
                "The v11 event revision and its replay state round-trip exactly");

        Path eventSource = root.resolve("v8-event-source"), eventFork = root.resolve("v11-event-fork");
        TrainingState eventState = new TrainingState(5521, 100, 2);
        eventState.learner = Learner.version8ForCompatibility(5521 ^ 0x4c4541524eL);
        eventState.reviewEnabled = false; mature(eventState.learner);
        Trainer.run(eventState, eventSource, 3, new AtomicBoolean(), ignored -> {});
        byte[] sourceFile = Files.readAllBytes(eventSource.resolve("latest.model"));
        double[] sourcePredictions = eventState.learner.predictions(probe);
        TrainingState eventUpgraded = Trainer.upgradeEventReplay(eventSource.resolve("latest.model"), eventFork);
        check(Arrays.equals(sourceFile, Files.readAllBytes(eventSource.resolve("latest.model"))),
                "The direct-event upgrade never changes its source checkpoint");
        check(eventUpgraded.reviewEnabled && eventUpgraded.games.equals(eventState.games)
                        && eventUpgraded.learner.steps() == eventState.learner.steps()
                        && eventUpgraded.learner.updates() == eventState.learner.updates()
                        && Arrays.equals(sourcePredictions, eventUpgraded.learner.predictions(probe)),
                "The fork preserves games, weights, optimizer progress, RNG history, and enables review records");
        TrainingState eventReloaded = Checkpoint.load(eventFork.resolve("latest.model"));
        check(eventReloaded.learner.eventReplayRevision() && eventReloaded.games.equals(eventState.games)
                        && Files.exists(eventFork.resolve("event-upgrade.txt")),
                "The upgraded checkpoint and its provenance note are saved in a separate folder");

        ScoreFeedback history = new ScoreFeedback(true, true);
        for (int i = 1; i <= 150; i++) history.record(i, new long[]{0,4}, 12, new double[]{10,7});
        check(history.readings().size() == 100 && history.readings().get(0).game() == 51, "Score-accuracy history is bounded independently of run length");

        TrainingState state = new TrainingState(9191, 100, 2); state.learner=Learner.version10ForCompatibility(9191 ^ 0x4c4541524eL); mature(state.learner);
        Trainer.run(state, root.resolve("v9-recorded"), 12, new AtomicBoolean(), ignored -> {});
        TrainingState resumed = Checkpoint.load(root.resolve("v9-recorded/latest.model"));
        check(resumed.learner.scoreFeedbackLearning() && Arrays.equals(bytes(state.learner), bytes(resumed.learner)), "Version 9 score feedback round-trips exactly");
        Trainer.run(state, root.resolve("v9-live"), 5, new AtomicBoolean(), ignored -> {});
        Trainer.run(resumed, root.resolve("v9-resumed"), 5, new AtomicBoolean(), ignored -> {});
        check(state.games.equals(resumed.games) && Arrays.equals(bytes(state.learner), bytes(resumed.learner)), "NONE feedback, event boundaries and learning resume exactly");

        TrainingState recorded = new TrainingState(88, 100, 2), unrecorded = new TrainingState(88, 100, 2);
        mature(recorded.learner); mature(unrecorded.learner); unrecorded.reviewEnabled = false;
        Trainer.run(recorded, root.resolve("v9-reviews-on"), 8, new AtomicBoolean(), ignored -> {});
        Trainer.run(unrecorded, root.resolve("v9-reviews-off"), 8, new AtomicBoolean(), ignored -> {});
        check(recorded.games.equals(unrecorded.games) && Arrays.equals(bytes(recorded.learner), bytes(unrecorded.learner)), "Disabling review exports leaves score-feedback learning and exploration isolation identical");

        TrainingState v8Reviews = new TrainingState(188, 100, 2), v8Fast = new TrainingState(188, 100, 2);
        v8Reviews.learner = Learner.version8ForCompatibility(188 ^ 0x4c4541524eL);
        v8Fast.learner = Learner.version8ForCompatibility(188 ^ 0x4c4541524eL); v8Fast.reviewEnabled = false;
        mature(v8Reviews.learner); mature(v8Fast.learner);
        Trainer.run(v8Reviews, root.resolve("v8-reviews-on"), 8, new AtomicBoolean(), ignored -> {});
        Trainer.run(v8Fast, root.resolve("v8-reviews-off"), 8, new AtomicBoolean(), ignored -> {});
        check(v8Reviews.games.equals(v8Fast.games) && Arrays.equals(bytes(v8Reviews.learner), bytes(v8Fast.learner)),
                "Disabling detailed reviews leaves v8 games and learned state identical");
        return checks;
    }
}
