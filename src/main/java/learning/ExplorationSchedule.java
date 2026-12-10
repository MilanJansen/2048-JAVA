package learning;

import game.RandomSource;
import java.io.*;

/** Episode assignment and individual random choices; never reads future game draws. */
public final class ExplorationSchedule {
    public enum Group {
        LEGACY, WARMUP, NONE, LIGHT, LATE;
        /** Display text. LEGACY marks games played without an exploration schedule (v14 always plays greedily). */
        public String label() { return this == LEGACY ? "No schedule" : toString(); }
    }
    public record Report(Group group, int activation, int budget, int selections, int deviations) {
        public static Report legacy() { return new Report(Group.LEGACY, 0, 0, 0, 0); }
        public boolean recorded() { return group != Group.LEGACY || budget > 0; }
    }
    private RandomSource random;
    private final int[] lengths = new int[100];
    private int size, cursor, activation, budget, selections, deviations, consecutive, move;
    private Group group = Group.NONE;
    private double probability;
    private boolean active;
    ExplorationSchedule(long seed) { random = new RandomSource(seed ^ 0x4558504c4f52454cL); }
    void seedLengths(int[] history) { for (int i = Math.max(0, history.length - 100); i < history.length; i++) remember(history[i]); }
    private void remember(int length) { lengths[cursor] = length; cursor = (cursor + 1) % lengths.length; size = Math.min(size + 1, lengths.length); }
    void begin(long steps) {
        if (active) throw new IllegalStateException("Exploration episode already active");
        active = true; selections = deviations = consecutive = move = activation = 0;
        double average = 0; for (int i = 0; i < size; i++) average += lengths[i];
        int expected = size == 0 ? 200 : (int) Math.max(1, average / size);
        if (steps < 99_000) { group = Group.WARMUP; probability = Math.max(.01, 1 - steps / 100_000.0); budget = Integer.MAX_VALUE; return; }
        double draw = random.nextDouble();
        group = draw < .70 ? Group.NONE : draw < .85 ? Group.LIGHT : Group.LATE;
        budget = group == Group.NONE ? 0 : Math.max(1, (int) Math.ceil(expected / 30.0));
        activation = group == Group.LATE ? (int) (expected * (.55 + .3 * random.nextDouble())) : 0;
        probability = group == Group.LIGHT ? 1.0 / 30 : group == Group.LATE ? Math.min(.5, budget / (double) Math.max(1, expected - activation)) : 0;
    }
    boolean explore(long steps) {
        if (!active) begin(steps);
        int index = move++;
        if (group == Group.WARMUP) return random.nextDouble() < Math.max(.01, 1 - steps / 100_000.0);
        if (index < activation || selections >= budget || group == Group.NONE || consecutive >= 2) return false;
        // A second random selection is possible by chance, never forced. A third yields to the policy.
        return random.nextDouble() < probability;
    }
    void selected(boolean exploratory, boolean deviation) {
        if (exploratory) selections++;
        if (deviation) deviations++;
        consecutive = exploratory && (group == Group.LIGHT || group == Group.LATE) ? consecutive + 1 : 0;
    }
    Report report() { return new Report(group, activation, budget, selections, deviations); }
    boolean observedReturnEligible() { return active && group == Group.NONE && selections == 0; }
    double probability(long steps) { return steps < 99_000 || group == Group.WARMUP ? Math.max(.01, 1 - steps / 100_000.0) : probability; }
    void finish(int length) { remember(length); active = false; }
    void write(DataOutputStream out) throws IOException {
        out.writeLong(random.state()); out.writeInt(size); out.writeInt(cursor); for (int n : lengths) out.writeInt(n);
        out.writeInt(group.ordinal()); out.writeInt(activation); out.writeInt(budget); out.writeInt(selections); out.writeInt(deviations);
        out.writeInt(consecutive); out.writeInt(move); out.writeDouble(probability); out.writeBoolean(active);
    }
    static ExplorationSchedule read(DataInputStream in) throws IOException {
        return read(in, 9);
    }
    static ExplorationSchedule read(DataInputStream in, int checkpointVersion) throws IOException {
        ExplorationSchedule s = new ExplorationSchedule(0); s.random = new RandomSource(in.readLong());
        s.size = bounded(in.readInt(), 0, 100); s.cursor = bounded(in.readInt(), 0, 99);
        for (int i = 0; i < 100; i++) s.lengths[i] = bounded(in.readInt(), 0, Integer.MAX_VALUE);
        s.group = Group.values()[bounded(in.readInt(), 1, Group.values().length - 1)];
        s.activation = bounded(in.readInt(), 0, Integer.MAX_VALUE); s.budget = bounded(in.readInt(), 0, Integer.MAX_VALUE);
        s.selections = bounded(in.readInt(), 0, s.budget); s.deviations = bounded(in.readInt(), 0, s.selections);
        int savedSequence = bounded(in.readInt(), 0, 2);
        // Format 8 stored pending forced burst moves here. Cancel those when adopting this schedule.
        s.consecutive = checkpointVersion >= 9 ? savedSequence : 0;
        s.move = bounded(in.readInt(), 0, Integer.MAX_VALUE);
        s.probability = in.readDouble(); s.active = in.readBoolean();
        if (!Double.isFinite(s.probability) || s.probability < 0 || s.probability > 1 || s.size < 100 && s.cursor != s.size) throw new IOException("Invalid exploration schedule");
        return s;
    }
    private static int bounded(int x, int min, int max) throws IOException { if (x < min || x > max) throw new IOException("Invalid exploration state"); return x; }
}
