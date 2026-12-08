package training;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;
import learning.BoardFacts;
import learning.RankingCatalog;
import game.Direction;

/** Human-readable exports are regenerated from the authoritative checkpoint after every save. */
public final class ResultsExport {
    private ResultsExport() {}
    @FunctionalInterface private interface Content { void write(BufferedWriter writer) throws IOException; }

    public static void write(Path directory, TrainingState state) throws IOException {
        atomicText(directory.resolve("games.csv"), out -> {
            out.write("game,session,seed,score,max_tile,moves,exploration,learning_loss,exploration_group,activation_move_zero_based,random_move_budget,random_selections,nonpreferred_selections\n");
            for (TrainingState.GameResult g : state.games) {
                var report = g.explorationReport();
                out.write(String.format(Locale.ROOT, "%d,%d,%d,%d,%d,%d,%.8f,%.8f,%s,%s,%s,%s,%s%n",
                        g.game(), g.session(), g.seed(), g.score(), g.maxTile(), g.moves(), g.epsilon(), g.loss(), report.group(),
                        report.recorded() ? report.activation() : "", report.recorded() ? report.budget() : "",
                        report.recorded() ? report.selections() : "", report.recorded() ? report.deviations() : ""));
            }
        });
        atomicText(directory.resolve("evaluations.csv"), out -> {
            out.write("after_game,sample_size,mean_score,approx_95pct_margin,random_mean,best_score\n");
            for (TrainingState.Evaluation e : state.evaluations)
                out.write(String.format(Locale.ROOT, "%d,%d,%.4f,%.4f,%.4f,%d%n", e.game(), e.scores().length,
                        e.mean(), e.margin95(), e.baseline(), java.util.Arrays.stream(e.scores()).max().orElse(0)));
        });
        atomicText(directory.resolve("score-accuracy.csv"), out -> {
            out.write("game,mean_predicted_remaining,mean_actual_remaining,mean_absolute_error,opening_prediction,actual_game_score,ending_prediction,actual_final_move_points\n");
            for (var r : state.learner.scoreAccuracy()) out.write(String.format(Locale.ROOT, "%d,%.6f,%.6f,%.6f,%.6f,%d,%.6f,%d%n",
                    r.game(), r.prediction(), r.actual(), r.absoluteError(), r.openingPrediction(), r.finalScore(), r.endingPrediction(), r.endingReward()));
        });
        atomicText(directory.resolve("evaluation-scores.csv"), out -> {
            out.write("after_game,evaluation_game,model_score,random_score\n");
            for (TrainingState.Evaluation e : state.evaluations)
                for (int i = 0; i < e.scores().length; i++)
                    out.write(e.game() + "," + (i + 1) + "," + e.scores()[i] + "," + e.randomScores()[i] + "\n");
        });
        atomicText(directory.resolve("summary.txt"), out -> {
            out.write("2048 Lab - training results\n\n");
            out.write(state.learner.outcomeStatus() + "\n");
            out.write("Seed: " + state.seed + "\nGames: " + state.games.size() + "\nSessions: " + state.session + "\n");
            out.write("Moves observed: " + state.learner.steps() + "\nLearning updates: " + state.learner.updates() + "\n");
            out.write("Objective: undiscounted official score increases; play until no legal moves.\n");
            out.write("Learner: " + state.learner.kind() + "; " + state.learner.learningMethod() + "; legal exploration.\n");
            if (state.learner.onlineLearning()) {
                out.write("Version 14: " + RankingCatalog.ONLINE_GUIDE + "\n");
                out.write("Pattern tables: " + state.learner.relationalParameters() + " learned entries. Updates: " + state.learner.updates() + " (one per real move).\n");
                out.write(state.learner.outcomeStatus() + "\n");
            } else if (state.learner.stableLearning()) {
                out.write("Replay memory: " + state.learner.replaySize() + " recent transitions; "
                        + state.learner.lifetimeReplaySize() + " lifetime-reservoir transitions; "
                        + state.learner.experiencesSeen() + " transitions observed by the reservoir.\n");
                out.write("Targets: official one-move score plus a delayed continuation estimate. Updates use mixed-game batches and activation-based learning rates.\n");
                if (state.learner.currentLearning()) out.write((state.learner.sizeAwareLearning() ? "Version 13: " : state.learner.relativeLearning() ? "Version 12: " : state.learner.eventReplayRevision() ? "Version 11: " : state.learner.boundedScoreFeedback() ? "Version 10: " : state.learner.scoreFeedbackLearning() ? "Version 9: " : "Version 8: ") + state.learner.options() + "\n"
                        + "Two sequence slots per 32-example batch; at most 16 moves. Event sampling mixes recent trajectories and lifetime windows, stratified by score scale and prediction-error sign.\n"
                        + "New preview observations have learned contributions. Only actual score transitions supply rewards. No spawn-averaged targets.\n"
                        + "Current exploration schedule after warmup: 70% none, 15% light, 15% later individual random choices. Occasional pairs are possible; a third consecutive exploratory move is blocked. Unused budgets are not forced. Actual move-weighted rates are in games.csv.\n");
                if (state.learner.scoreFeedbackLearning()) {
                    out.write("Direct event moves accompany preparation sequences. Sequences stop before recorded exploratory decisions.\n");
                    if (state.learner.observedReturnLearning()) out.write(
                            (state.learner.boundedScoreFeedback() ? "Actual-return feedback is capped at 32 samples per NONE game, spread across at most eight existing batches. This is a sampling budget, not a hard bound on all prediction changes.\n" : "Up to 4/32 training samples use actual remaining score from the just-completed NONE game.\n")
                            + "Actual-return targets are discarded after that game's updates. Other groups supply one-step and bounded sequence evidence.\n");
                    else out.write("No complete-game return targets are used; rewards remain official points from real transitions.\n");
                    out.write("Observed-score accuracy uses predictions recorded during play, before that game's learning. No additional strategy rewards or terminal penalties.\n");
                }
                else if (state.learner.outcomeLearning() && !state.learner.currentLearning()) out.write("Outcome replay replaces 2 of each 32 examples with score sequences of up to 16 moves, prioritized by absolute deviation from prior scores and importance-corrected.\n"
                        + "Exploration floor: 1%. Guaranteed terminal estimates are bounded by the points the final move earns.\n");
                if (state.learner.relationalLearning()) {
                    out.write("Relational tables: " + state.learner.relationalParameters() + (state.learner.relativeLearning()
                            ? " parameters across shared relative board/transition tables and bounded preview trust.\n" : " learned entries across 8 neutral relationship families.\n"));
                    if(state.learner.relativeLearning()) out.write(RankingCatalog.RELATIVE_GUIDE + "\n");
                    out.write("Squared-score errors are combined before bounding the whole update. Activation counts are optimizer history, not statistical confidence.\n");
                }
                out.write("Completed-game review records: " + (state.reviewEnabled ? "on" : "off") + ". Reviewed games: "
                        + state.reviews.summaries().size() + "; boundary updates captured by those records: " + state.reviews.updates() + ".\n");
                out.write("Stable mixed replay updates overall: " + state.learner.updates() + ".\n");
                out.write("Reviews compare observed remaining score with the board-specific prediction; game-average deviation is context, not a move reward.\n");
            } else {
                out.write("Legacy after-game learning: " + (state.reviewEnabled ? "on" : "off") + ". Reviewed games: " + state.reviews.summaries().size()
                        + "; review updates: " + state.reviews.updates() + "; retained episodes: " + state.reviews.retainedGames() + ".\n");
                out.write("Legacy reviews use actual remaining score, including exploratory decisions. Priority changes attention, not reward.\n");
            }
            out.write("Explanation milestones: " + state.insights.size() + ". Fixed diagnostic boards never train the model.\n");
            out.write(String.format(Locale.ROOT, "Active time: %.2f minutes; %.4f milliseconds per observed move, including evaluation and checkpoint work.\n", state.trainingMillis / 60000.0, state.trainingMillis / (double) Math.max(1, state.learner.steps())));
            out.write("Model selection: best.model has the highest mean on the fixed validation seeds.\n");
            out.write("Use evaluate with a different seed for an independent final assessment.\n");
            if (!state.evaluations.isEmpty()) {
                var e = state.evaluations.get(state.evaluations.size() - 1);
                out.write(String.format(Locale.ROOT, "\nLatest evaluation: %.1f +/- %.1f (approximate 95%% mean interval, n=%d)\n",
                        e.mean(), e.margin95(), e.scores().length));
                out.write(String.format(Locale.ROOT, "Random baseline: %.1f\nBest validation mean: %.1f\n", e.baseline(), state.bestEvaluation));
            }
        });
        atomicText(directory.resolve("learning-insights.csv"), out -> {
            out.write("after_game,example,action,highest_estimate,selected_for_comparison,estimated_remaining_score,reason_group,contribution\n");
            for (var snapshot : state.insights) for (int p = 0; p < LearningInsights.EXAMPLES.size(); p++) {
                var probe = snapshot.probes().get(p);
                for (int a = 0; a < 4; a++) if (Double.isFinite(probe.estimates()[a])) {
                    for (var group : BoardFacts.Group.values()) out.write(String.format(Locale.ROOT,
                            "%d,\"%s\",%s,%s,%s,%.8f,\"%s\",%.8f%n", snapshot.game(), LearningInsights.EXAMPLES.get(p).name(),
                            Direction.at(a), (probe.bestMask() & (1 << a)) != 0, a == probe.selected(), probe.estimates()[a], group.label, probe.groups()[a][group.ordinal()]));
                }
            }
        });
        atomicText(directory.resolve("game-reviews.csv"), out -> {
            out.write("game,score,previous_game_count,previous_mean,previous_stddev,score_deviation,priority,moves,exploratory_moves,review_updates,extra_replayed_game,mean_outcome_error,mean_estimate_change\n");
            for (var r : state.reviews.summaries()) out.write(String.format(Locale.ROOT,
                    "%d,%d,%d,%.8f,%.8f,%.8f,%.8f,%d,%d,%d,%d,%.8f,%.8f%n", r.game(), r.score(), r.baselineCount(),
                    r.baseline(), r.spread(), r.deviation(), r.priority(), r.moves(), r.exploratory(), r.updates(), r.replayedGame(), r.meanError(), r.meanChange()));
        });
        atomicText(directory.resolve("review-moves.csv"), out -> {
            out.write("game,move,action,exploratory,score_before,predicted_during_play,actual_remaining,estimate_before_review,estimate_after_review,outcome_error,estimate_change,board_exponents\n");
            for (var r : state.reviews.summaries()) for (var m : r.highlights()) out.write(String.format(Locale.ROOT,
                    "%d,%d,%s,%s,%d,%.8f,%d,%.8f,%.8f,%.8f,%.8f,\"%s\"%n", r.game(), m.number(), Direction.at(m.step().action()),
                    m.step().exploratory(), m.step().scoreBefore(), m.step().prediction(), m.remaining(), m.before(), m.after(), m.error(), m.change(),
                    java.util.Arrays.toString(m.step().cells())));
        });
    }

    private static void atomicText(Path path, Content content) throws IOException {
        Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), ".export-", ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) { content.write(writer); }
            Checkpoint.replace(temp, path);
        } finally { Files.deleteIfExists(temp); }
    }
}
