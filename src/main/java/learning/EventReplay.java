package learning;

import game.RandomSource;
import java.io.*;
import java.util.*;

/** Fixed-capacity recent trajectories and stratified lifetime event windows. */
final class EventReplay {
    static final int HORIZON = 16, RECENT_MOVES = 65_536, BUCKETS = 16, PER_BUCKET = 256;
    record Window(int game, int anchor, StableReplayBuffer.Experience[] moves) {}
    record Sample(StableReplayBuffer.Experience[] moves, int index, double importance, int bucket, int slot) {}
    private final List<StableReplayBuffer.Experience[]> recent = new ArrayList<>();
    private final Window[][] windows = new Window[BUCKETS][PER_BUCKET];
    private final double[][] trees = new double[BUCKETS][2 * PER_BUCKET];
    private final int[] sizes = new int[BUCKETS];
    private final long[] seen = new long[BUCKETS];
    private final Map<Integer, List<Window>> perGame = new HashMap<>();
    private RandomSource random;
    private int recentMoves, latestGame;
    private long samples, eventSamples, rewardSamples, negativeSamples, positiveSamples;
    EventReplay(long seed) { random = new RandomSource(seed ^ 0x4556454e5453L); }
    int size() { return Arrays.stream(sizes).sum(); }
    int retainedMoves() { return recentMoves + perGame.values().stream().flatMap(List::stream).mapToInt(w -> w.moves.length).sum(); }
    boolean available() { return !recent.isEmpty() || size() > 0; }
    void addRecent(StableReplayBuffer.Experience[] moves) {
        if (moves.length == 0 || moves.length > RECENT_MOVES) return;
        latestGame = Math.max(latestGame, moves[0].game());
        while (recent.size() >= 128 || recentMoves + moves.length > RECENT_MOVES) recentMoves -= recent.remove(0).length;
        recent.add(moves.clone()); recentMoves += moves.length;
    }
    /** A random move may start a sequence, but its outcome must not back up through earlier decisions. */
    void addRecent(StableReplayBuffer.Experience[] moves, int[] starts) {
        int start = 0;
        for (int i = 1; i <= moves.length; i++) {
            if (i == moves.length || starts[i] == i) {
                addRecent(Arrays.copyOfRange(moves, start, i)); start = i;
            }
        }
    }
    void addEvent(StableReplayBuffer.Experience[] episode, int anchor, double error, boolean rewardEvent) {
        addEvent(episode, anchor, error, rewardEvent, 0);
    }
    void addEvent(StableReplayBuffer.Experience[] episode, int anchor, double error, boolean rewardEvent, int minimumStart) {
        int game = episode[anchor].game();
        List<Window> existing = perGame.get(game);
        if (existing != null && (existing.size() >= 8 || existing.stream().anyMatch(w -> Math.abs(w.anchor - anchor) < HORIZON))) return;
        int bucket = rewardEvent ? 2 + Math.min(13, Math.max(0, (int) (Math.log(Math.max(1, episode[anchor].reward() * Learner.SCORE_SCALE)) / Math.log(2))))
                : error < 0 ? 0 : 1;
        long count = ++seen[bucket];
        int slot = sizes[bucket] < PER_BUCKET ? sizes[bucket] : (int) (random.nextDouble() * count);
        if (slot >= PER_BUCKET) return;
        Window previous = windows[bucket][slot];
        if (previous != null) {
            List<Window> list = perGame.get(previous.game); list.remove(previous); if (list.isEmpty()) perGame.remove(previous.game);
        } else sizes[bucket]++;
        Window window = new Window(game, anchor, Arrays.copyOfRange(episode, Math.max(minimumStart, anchor - HORIZON + 1), anchor + 1));
        windows[bucket][slot] = window; perGame.computeIfAbsent(game, k -> new ArrayList<>()).add(window);
        priority(bucket, slot, 1 + Math.min(4, Math.abs(error) / 16));
    }
    private void priority(int bucket, int slot, double value) {
        double[] tree = trees[bucket]; int index = PER_BUCKET + slot; tree[index] = value;
        for (index /= 2; index > 0; index /= 2) tree[index] = tree[index * 2] + tree[index * 2 + 1];
    }
    Sample sample(RandomSource choices) {
        return sample(choices, false);
    }
    Sample sample(RandomSource choices, boolean directAnchor) {
        samples++;
        int count = 0; for (int size : sizes) if (size > 0) count++;
        if (count == 0 || !recent.isEmpty() && choices.nextDouble() < .25) {
            var moves = recent.get(choices.nextInt(recent.size()));
            return new Sample(moves, choices.nextInt(moves.length), 1, -1, -1);
        }
        int pick = choices.nextInt(count), bucket = 0;
        for (; bucket < BUCKETS; bucket++) if (sizes[bucket] > 0 && pick-- == 0) break;
        int slot;
        if (choices.nextDouble() < .5) slot = choices.nextInt(sizes[bucket]);
        else {
            double draw = choices.nextDouble() * trees[bucket][1]; int node = 1;
            while (node < PER_BUCKET) {
                double left = trees[bucket][node * 2];
                if (draw < left) node *= 2; else { draw -= left; node = node * 2 + 1; }
            }
            slot = node - PER_BUCKET;
        }
        double p = .5 / sizes[bucket] + .5 * trees[bucket][PER_BUCKET + slot] / trees[bucket][1];
        var moves = windows[bucket][slot].moves;
        eventSamples++; if (bucket == 0) negativeSamples++; else if (bucket == 1) positiveSamples++; else rewardSamples++;
        // Correct within each bucket; the explicit equal-bucket mixture intentionally preserves rare score scales.
        return new Sample(moves, directAnchor ? moves.length - 1 : choices.nextInt(Math.min(4, moves.length)), 1 / (sizes[bucket] * p), bucket, slot);
    }
    void refresh(Sample sample, double error) { if (sample.bucket >= 0) priority(sample.bucket, sample.slot, 1 + Math.min(4, Math.abs(error) / 16)); }
    String status() {
        int oldest = latestGame;
        for (var bucket : windows) for (Window window : bucket) if (window != null) oldest = Math.min(oldest, window.game);
        return String.format(Locale.ROOT, "Event replay: %,d windows; oldest game %,d; %,d/131,072 retained moves; %,d sequences (%d event, %d reward, %d negative-error, %d positive-error)",
                size(), oldest, retainedMoves(), samples, eventSamples, rewardSamples, negativeSamples, positiveSamples);
    }
    void write(DataOutputStream out) throws IOException {
        out.writeInt(1); out.writeLong(random.state()); out.writeInt(latestGame);
        for (long count : new long[]{samples, eventSamples, rewardSamples, negativeSamples, positiveSamples}) out.writeLong(count);
        out.writeInt(recent.size()); for (var moves : recent) writeMoves(out, moves);
        for (int b = 0; b < BUCKETS; b++) {
            out.writeLong(seen[b]); out.writeInt(sizes[b]);
            for (int s = 0; s < sizes[b]; s++) {
                Window w = windows[b][s]; out.writeInt(w.anchor); out.writeDouble(trees[b][PER_BUCKET + s]); writeMoves(out, w.moves);
            }
        }
    }
    private static void writeMoves(DataOutputStream out, StableReplayBuffer.Experience[] moves) throws IOException {
        out.writeInt(moves.length); for (var move : moves) StableReplayBuffer.write(out, move);
    }
    static EventReplay read(DataInputStream in) throws IOException {
        if (in.readInt() != 1) throw new IOException("Unsupported event replay");
        EventReplay result = new EventReplay(0); result.random = new RandomSource(in.readLong());
        result.latestGame = bounded(in.readInt(), 0, 2_000_000);
        result.samples = nonnegative(in.readLong()); result.eventSamples = nonnegative(in.readLong()); result.rewardSamples = nonnegative(in.readLong());
        result.negativeSamples = nonnegative(in.readLong()); result.positiveSamples = nonnegative(in.readLong());
        if (result.eventSamples > result.samples || result.rewardSamples + result.negativeSamples + result.positiveSamples != result.eventSamples) throw new IOException("Invalid event counts");
        int n = bounded(in.readInt(), 0, 128);
        for (int i = 0; i < n; i++) { var moves = readMoves(in, RECENT_MOVES - result.recentMoves); result.recent.add(moves); result.recentMoves += moves.length; }
        for (int b = 0; b < BUCKETS; b++) {
            result.seen[b] = nonnegative(in.readLong()); result.sizes[b] = bounded(in.readInt(), 0, PER_BUCKET);
            if (result.seen[b] < result.sizes[b]) throw new IOException("Invalid event reservoir count");
            for (int s = 0; s < result.sizes[b]; s++) {
                int anchor = bounded(in.readInt(), 0, Integer.MAX_VALUE); double p = in.readDouble();
                if (!Double.isFinite(p) || p < 1 || p > 5) throw new IOException("Invalid event priority");
                var moves = readMoves(in, HORIZON);
                if (anchor + 1L < moves.length) throw new IOException("Invalid event window anchor");
                Window w = new Window(moves[0].game(), anchor, moves);
                var list = result.perGame.computeIfAbsent(w.game, k -> new ArrayList<>());
                if (list.size() >= 8 || list.stream().anyMatch(old -> Math.abs((long) old.anchor - anchor) < HORIZON)) throw new IOException("Overlapping event windows");
                list.add(w); result.windows[b][s] = w; result.priority(b, s, p);
            }
        }
        return result;
    }
    private static StableReplayBuffer.Experience[] readMoves(DataInputStream in, int max) throws IOException {
        int n = bounded(in.readInt(), 1, max); var moves = new StableReplayBuffer.Experience[n];
        for (int i = 0; i < n; i++) {
            moves[i] = StableReplayBuffer.readExperience(in);
            if (i > 0 && (moves[i - 1].nextMask() == 0 || moves[i].game() != moves[i - 1].game() || !Arrays.equals(moves[i - 1].after(), moves[i].before()))) throw new IOException("Broken event trajectory");
        }
        return moves;
    }
    private static int bounded(int x, int min, int max) throws IOException { if (x < min || x > max) throw new IOException("Invalid event size"); return x; }
    private static long nonnegative(long x) throws IOException { if (x < 0) throw new IOException("Invalid event counter"); return x; }
}
