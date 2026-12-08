package learning;

import game.Board;
import game.RandomSource;
import java.io.*;

/** Recent evidence plus a uniform lifetime reservoir. Entries are immutable. */
final class StableReplayBuffer {
    static final int RECENT_CAPACITY = 32_768;
    static final int LIFETIME_CAPACITY = 131_072;

    record Experience(int game, byte[] before, int action, double reward, byte[] after, int nextMask) {
        Experience {
            before = before.clone();
            after = after.clone();
        }
    }

    private final Experience[] recent = new Experience[RECENT_CAPACITY];
    private final Experience[] lifetime = new Experience[LIFETIME_CAPACITY];
    private int recentSize, recentCursor, lifetimeSize;
    private long seen;
    private RandomSource reservoirRandom;

    StableReplayBuffer(long seed) {
        reservoirRandom = new RandomSource(seed ^ 0x4c49464554494d45L);
    }

    private StableReplayBuffer() {}

    void add(Experience experience) {
        validate(experience);
        recent[recentCursor] = experience;
        recentCursor = (recentCursor + 1) % RECENT_CAPACITY;
        recentSize = Math.min(recentSize + 1, RECENT_CAPACITY);

        seen++;
        if (lifetimeSize < LIFETIME_CAPACITY) lifetime[lifetimeSize++] = experience;
        else {
            long slot = (long) (reservoirRandom.nextDouble() * seen);
            if (slot < LIFETIME_CAPACITY) lifetime[(int) slot] = experience;
        }
    }

    int recentSize() { return recentSize; }
    int lifetimeSize() { return lifetimeSize; }
    long seen() { return seen; }

    Experience sampleRecent(RandomSource random) {
        return recentSize == 0 ? null : recent[random.nextInt(recentSize)];
    }

    Experience sampleLifetime(RandomSource random) {
        return lifetimeSize == 0 ? null : lifetime[random.nextInt(lifetimeSize)];
    }

    void write(DataOutputStream out) throws IOException {
        out.writeLong(reservoirRandom.state());
        out.writeLong(seen);
        out.writeInt(recentSize);
        out.writeInt(recentCursor);
        for (int i = 0; i < recentSize; i++) write(out, recent[i]);
        out.writeInt(lifetimeSize);
        for (int i = 0; i < lifetimeSize; i++) write(out, lifetime[i]);
    }

    static StableReplayBuffer read(DataInputStream in) throws IOException {
        StableReplayBuffer replay = new StableReplayBuffer();
        replay.reservoirRandom = new RandomSource(in.readLong());
        replay.seen = nonnegative(in.readLong(), "seen experience count");
        replay.recentSize = bounded(in.readInt(), 0, RECENT_CAPACITY, "recent replay size");
        replay.recentCursor = bounded(in.readInt(), 0, RECENT_CAPACITY - 1, "recent replay cursor");
        if (replay.recentSize < RECENT_CAPACITY && replay.recentCursor != replay.recentSize)
            throw new IOException("Invalid recent replay cursor");
        for (int i = 0; i < replay.recentSize; i++) replay.recent[i] = readExperience(in);
        replay.lifetimeSize = bounded(in.readInt(), 0, LIFETIME_CAPACITY, "lifetime replay size");
        if (replay.seen < replay.lifetimeSize) throw new IOException("Invalid lifetime experience count");
        for (int i = 0; i < replay.lifetimeSize; i++) replay.lifetime[i] = readExperience(in);
        return replay;
    }

    static void write(DataOutputStream out, Experience e) throws IOException {
        out.writeInt(e.game());
        out.write(e.before());
        out.writeInt(e.action());
        out.writeDouble(e.reward());
        out.write(e.after());
        out.writeInt(e.nextMask());
    }

    static Experience readExperience(DataInputStream in) throws IOException {
        int game = bounded(in.readInt(), 1, 2_000_000, "experience game");
        byte[] before = new byte[16]; in.readFully(before);
        int action = bounded(in.readInt(), 0, 3, "experience action");
        double reward = in.readDouble();
        byte[] after = new byte[16]; in.readFully(after);
        int mask = bounded(in.readInt(), 0, 15, "experience next-action mask");
        Experience experience = new Experience(game, before, action, reward, after, mask);
        try { validate(experience); }
        catch (IllegalArgumentException e) { throw new IOException("Invalid stable replay entry", e); }
        return experience;
    }

    private static void validate(Experience e) {
        if (e.game() < 1 || e.before().length != 16 || e.after().length != 16
                || e.action() < 0 || e.action() > 3 || !Double.isFinite(e.reward()) || e.reward() < 0
                || e.nextMask() < 0 || e.nextMask() > 15)
            throw new IllegalArgumentException("Invalid stable replay experience");
        for (byte[] cells : new byte[][] {e.before(), e.after()})
            for (byte cell : cells) if (cell < 0 || cell > 62)
                throw new IllegalArgumentException("Invalid stable replay board");
        if ((Board.fromCells(e.before()).legalMask() & (1 << e.action())) == 0)
            throw new IllegalArgumentException("Stable replay action is not legal");
        if (e.nextMask() != 0 && Board.fromCells(e.after()).legalMask() != e.nextMask())
            throw new IllegalArgumentException("Stable replay next-action mask disagrees with its board");
    }

    private static int bounded(int value, int min, int max, String what) throws IOException {
        if (value < min || value > max) throw new IOException("Invalid " + what);
        return value;
    }

    private static long nonnegative(long value, String what) throws IOException {
        if (value < 0) throw new IOException("Invalid " + what);
        return value;
    }
}
