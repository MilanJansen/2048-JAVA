package game;

/** SplitMix64: explicit state makes training checkpoints reproducible. */
public final class RandomSource {
    private long state;
    public RandomSource(long state) { this.state = state; }
    /** Used only when starting a new run; saved generators keep their reproducible state. */
    public static long freshSeed() { return java.util.concurrent.ThreadLocalRandom.current().nextLong(); }
    public long state() { return state; }
    public long nextLong() {
        long z = (state += 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
    public double nextDouble() { return (nextLong() >>> 11) * 0x1.0p-53; }
    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("Positive bound required");
        long r = nextLong() >>> 1;
        long value = r % bound;
        while (r - value + (bound - 1) < 0) {
            r = nextLong() >>> 1;
            value = r % bound;
        }
        return (int) value;
    }
}
