package learning;

import java.io.*;
import java.util.*;

/** Observed-score calibration, with no stored old-policy return targets. */
final class ScoreFeedback {
    static final int RETURN_SAMPLES = 4, HISTORY = 100;
    static final int RETURN_BATCHES_PER_GAME = 8;
    record Reading(int game, double prediction, double actual, double absoluteError,
                   double openingPrediction, long finalScore, double endingPrediction, long endingReward) {}
    final boolean eventAnchors, observedReturns, boundedReturns;
    private final List<Reading> readings = new ArrayList<>();
    private long eligibleGames, returnSamples, anchorSamples, sequenceBoundaries;
    ScoreFeedback(boolean eventAnchors, boolean observedReturns) {
        this(eventAnchors, observedReturns, true);
    }
    ScoreFeedback(boolean eventAnchors, boolean observedReturns, boolean boundedReturns) {
        this.eventAnchors = eventAnchors; this.observedReturns = observedReturns; this.boundedReturns = boundedReturns;
    }
    boolean includeReturns(int batch, int batches) {
        if (!boundedReturns) return true;
        int count = Math.min(RETURN_BATCHES_PER_GAME, batches);
        // Spread a fixed per-game sample budget across the existing optimizer work.
        return (long) (batch + 1) * count / batches > (long) batch * count / batches;
    }
    void record(int game, long[] scores, long finalScore, double[] predictions) {
        eligibleGames++;
        double predicted = 0, actual = 0, error = 0;
        for (int i = 0; i < scores.length; i++) {
            double remaining = finalScore - scores[i];
            predicted += predictions[i]; actual += remaining; error += Math.abs(predictions[i] - remaining);
        }
        readings.add(new Reading(game, predicted / scores.length, actual / scores.length, error / scores.length,
                predictions[0], finalScore, predictions[predictions.length - 1], finalScore - scores[scores.length - 1]));
        if (readings.size() > HISTORY) readings.remove(0);
    }
    void sampledReturn() { returnSamples++; }
    void sampledAnchor() { anchorSamples++; }
    void separated(int count) { sequenceBoundaries += count; }
    long eligibleGames() { return eligibleGames; }
    long returnSamples() { return returnSamples; }
    long anchorSamples() { return anchorSamples; }
    List<Reading> readings() { return List.copyOf(readings); }
    String status() {
        String counts;
        if (observedReturns) {
            counts = String.format(Locale.ROOT, "Observed score feedback: %,d NONE games; %,d actual-return samples; %,d direct event samples; %,d exploration boundaries",
                    eligibleGames, returnSamples, anchorSamples, sequenceBoundaries);
            if (boundedReturns) counts += " | Outcome feedback capped at 32 samples per NONE game";
        } else counts = String.format(Locale.ROOT,
                "Direct event replay: %,d direct event samples; %,d exploration boundaries; no complete-game return targets",
                anchorSamples, sequenceBoundaries);
        if (readings.isEmpty()) return counts + " | Score accuracy: waiting for completed NONE games after warmup";
        double prediction = 0, actual = 0, error = 0, opening = 0, score = 0, ending = 0, earned = 0;
        for (var r : readings) { prediction += r.prediction; actual += r.actual; error += r.absoluteError; opening += r.openingPrediction; score += r.finalScore; ending += r.endingPrediction; earned += r.endingReward; }
        int n = readings.size();
        return counts + String.format(Locale.ROOT, " | Last %d NONE games, estimates recorded before learning: remaining-score bias %+.0f; mean absolute error %.0f points. Opening: %.0f predicted / %.0f earned. Final move: %.0f predicted / %.0f earned",
                n, (prediction - actual) / n, error / n, opening / n, score / n, ending / n, earned / n);
    }
    void write(DataOutputStream out) throws IOException {
        out.writeBoolean(eventAnchors); out.writeBoolean(observedReturns); out.writeBoolean(boundedReturns);
        out.writeLong(eligibleGames); out.writeLong(returnSamples); out.writeLong(anchorSamples); out.writeLong(sequenceBoundaries);
        out.writeInt(readings.size());
        for (var r : readings) { out.writeInt(r.game); out.writeDouble(r.prediction); out.writeDouble(r.actual); out.writeDouble(r.absoluteError);
            out.writeDouble(r.openingPrediction); out.writeLong(r.finalScore); out.writeDouble(r.endingPrediction); out.writeLong(r.endingReward); }
    }
    static ScoreFeedback read(DataInputStream in, int version) throws IOException {
        var feedback = new ScoreFeedback(in.readBoolean(), in.readBoolean(), version >= 11 && in.readBoolean());
        feedback.eligibleGames = nonnegative(in.readLong()); feedback.returnSamples = nonnegative(in.readLong());
        feedback.anchorSamples = nonnegative(in.readLong()); feedback.sequenceBoundaries = nonnegative(in.readLong());
        int count = in.readInt(), previous = 0;
        if (count < 0 || count > HISTORY || count > feedback.eligibleGames) throw new IOException("Invalid score feedback history");
        for (int i = 0; i < count; i++) {
            int game = in.readInt(); if (game <= previous || game > 2_000_000) throw new IOException("Invalid score feedback game"); previous = game;
            double prediction = finite(in.readDouble()), actual = finite(in.readDouble()), error = finite(in.readDouble()), opening = finite(in.readDouble());
            long score = nonnegative(in.readLong()); double ending = finite(in.readDouble()); long reward = nonnegative(in.readLong());
            if (actual < 0 || error < 0 || reward > score) throw new IOException("Invalid observed scores");
            feedback.readings.add(new Reading(game, prediction, actual, error, opening, score, ending, reward));
        }
        return feedback;
    }
    private static long nonnegative(long n) throws IOException { if (n < 0) throw new IOException("Invalid feedback counter"); return n; }
    private static double finite(double n) throws IOException { if (!Double.isFinite(n)) throw new IOException("Invalid feedback estimate"); return n; }
}
