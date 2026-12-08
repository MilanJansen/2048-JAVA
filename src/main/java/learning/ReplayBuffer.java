package learning;

import game.RandomSource;
import java.io.*;

final class ReplayBuffer {
    static final int CAPACITY = 8192;
    record Experience(byte[] before, int action, double reward, byte[] after, int nextMask) {}
    private final Experience[] entries = new Experience[CAPACITY];
    private int size, cursor;

    void add(Experience experience) {
        entries[cursor] = experience;
        cursor = (cursor + 1) % CAPACITY;
        size = Math.min(size + 1, CAPACITY);
    }
    int size() { return size; }
    Experience sample(RandomSource random) { return entries[random.nextInt(size)]; }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(size);
        out.writeInt(cursor);
        for (int i = 0; i < size; i++) {
            Experience e = entries[i];
            out.write(e.before());
            out.writeInt(e.action());
            out.writeDouble(e.reward());
            out.write(e.after());
            out.writeInt(e.nextMask());
        }
    }
    static ReplayBuffer read(DataInputStream in) throws IOException {
        ReplayBuffer replay = new ReplayBuffer();
        replay.size = in.readInt();
        replay.cursor = in.readInt();
        if (replay.size < 0 || replay.size > CAPACITY || replay.cursor < 0 || replay.cursor >= CAPACITY
                || (replay.size < CAPACITY && replay.cursor != replay.size)) throw new IOException("Invalid replay size");
        for (int i = 0; i < replay.size; i++) {
            byte[] before = in.readNBytes(16);
            int action = in.readInt();
            double reward = in.readDouble();
            byte[] after = in.readNBytes(16);
            int mask = in.readInt();
            if (before.length != 16 || after.length != 16 || action < 0 || action > 3
                    || mask < 0 || mask > 15 || !Double.isFinite(reward) || reward < 0)
                throw new IOException("Invalid replay entry");
            for (byte[] cells : new byte[][] {before, after})
                for (byte cell : cells) if (cell < 0 || cell > 62) throw new IOException("Invalid tile exponent");
            replay.entries[i] = new Experience(before, action, reward, after, mask);
        }
        return replay;
    }
}
