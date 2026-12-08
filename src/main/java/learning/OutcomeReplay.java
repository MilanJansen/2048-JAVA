package learning;

import game.RandomSource;
import java.io.*;
import java.util.*;

/** Bounded completed trajectories, prioritized symmetrically by surprise relative to prior games. */
final class OutcomeReplay {
    static final int MAX_GAMES = 128, MAX_MOVES = 131_072, HORIZON = 16;
    record Episode(long score, double baseline, double priority, StableReplayBuffer.Experience[] moves) {}
    record Sample(Episode episode, int index, double importance) {}
    private final List<Episode> episodes = new ArrayList<>();
    private final List<Long> scores = new ArrayList<>();
    private int moves;
    private long samples, lowSamples, highSamples;
    private int startedAfter;

    OutcomeReplay(long[] history) {
        startedAfter = history.length;
        for (int i = Math.max(0, history.length - 100); i < history.length; i++) remember(history[i]);
    }
    int size() { return episodes.size(); }
    List<Episode> episodes() { return List.copyOf(episodes); }
    int moveCount() { return moves; }
    int startedAfter() { return startedAfter; }
    long samples() { return samples; }
    long lowSamples() { return lowSamples; }
    long highSamples() { return highSamples; }

    void add(long score, StableReplayBuffer.Experience[] trajectory) {
        double mean = scores.stream().mapToDouble(Long::doubleValue).average().orElse(0);
        double variance = scores.stream().mapToDouble(s -> (s - mean) * (s - mean)).sum();
        double spread = scores.size() < 2 ? 0 : Math.sqrt(variance / (scores.size() - 1));
        double priority = scores.size() < 10 ? 1 : 1 + Math.min(4, Math.abs(score - mean) / Math.max(1, spread));
        remember(score);
        if (trajectory.length == 0 || trajectory.length > MAX_MOVES) return;
        while (episodes.size() >= MAX_GAMES || moves + trajectory.length > MAX_MOVES)
            moves -= episodes.remove(0).moves().length;
        episodes.add(new Episode(score, mean, priority, trajectory.clone()));
        moves += trajectory.length;
    }
    private void remember(long score) {
        if (score < 0) throw new IllegalArgumentException("Negative game score");
        if (scores.size() == 100) scores.remove(0);
        scores.add(score);
    }
    Sample sample(RandomSource random) {
        double total = episodes.stream().mapToDouble(Episode::priority).sum();
        double draw = random.nextDouble(), cumulative = 0;
        Episode chosen = episodes.get(episodes.size() - 1);
        for (Episode episode : episodes) {
            cumulative += .5 / episodes.size() + .5 * episode.priority() / total;
            if (draw < cumulative) { chosen = episode; break; }
        }
        double probability = .5 / episodes.size() + .5 * chosen.priority() / total;
        // Correct the sampling bias relative to uniform games (then uniform moves in that game).
        double importance = 1 / (episodes.size() * probability);
        samples++;
        if (chosen.priority() >= 2) {
            if (chosen.score() < chosen.baseline()) lowSamples++;
            else highSamples++;
        }
        return new Sample(chosen, random.nextInt(chosen.moves().length), importance);
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(1); out.writeInt(startedAfter);
        out.writeLong(samples); out.writeLong(lowSamples); out.writeLong(highSamples);
        out.writeInt(scores.size()); for (long score : scores) out.writeLong(score);
        out.writeInt(episodes.size());
        for (Episode episode : episodes) {
            out.writeLong(episode.score()); out.writeDouble(episode.baseline()); out.writeDouble(episode.priority());
            out.writeInt(episode.moves().length);
            for (var move : episode.moves()) StableReplayBuffer.write(out, move);
        }
    }
    static OutcomeReplay read(DataInputStream in) throws IOException {
        if (in.readInt() != 1) throw new IOException("Unknown outcome replay format");
        OutcomeReplay replay = new OutcomeReplay(new long[0]);
        replay.startedAfter = bounded(in.readInt(), 0, 2_000_000);
        replay.samples = in.readLong(); replay.lowSamples = in.readLong(); replay.highSamples = in.readLong();
        if (replay.samples < 0 || replay.lowSamples < 0 || replay.highSamples < 0
                || replay.lowSamples > replay.samples || replay.highSamples > replay.samples - replay.lowSamples)
            throw new IOException("Invalid outcome replay counters");
        int count = bounded(in.readInt(), 0, 100);
        for (int i = 0; i < count; i++) {
            long score = in.readLong(); if (score < 0) throw new IOException("Invalid prior score");
            replay.scores.add(score);
        }
        count = bounded(in.readInt(), 0, MAX_GAMES);
        for (int i = 0; i < count; i++) {
            long score = in.readLong(); double baseline = in.readDouble(), priority = in.readDouble();
            if (score < 0 || !Double.isFinite(baseline) || baseline < 0 || !Double.isFinite(priority) || priority < 1 || priority > 5)
                throw new IOException("Invalid outcome replay episode");
            int length = bounded(in.readInt(), 1, MAX_MOVES - replay.moves);
            var trajectory = new StableReplayBuffer.Experience[length];
            for (int t = 0; t < length; t++) {
                trajectory[t] = StableReplayBuffer.readExperience(in);
                if ((trajectory[t].nextMask() == 0) != (t == length - 1)
                        || (t > 0 && (trajectory[t].game() != trajectory[t - 1].game()
                        || !Arrays.equals(trajectory[t - 1].after(), trajectory[t].before()))))
                    throw new IOException("Broken outcome replay trajectory");
            }
            replay.episodes.add(new Episode(score, baseline, priority, trajectory)); replay.moves += length;
        }
        return replay;
    }
    private static int bounded(int value, int min, int max) throws IOException {
        if (value < min || value > max) throw new IOException("Invalid outcome replay size");
        return value;
    }
}
