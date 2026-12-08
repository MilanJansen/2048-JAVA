package learning;

import game.*;
import java.io.*;
import java.util.*;

/** Small conditional two-slide observations. No simulated spawn, reward, or recursive evaluation. */
final class PreviewModel {
    static final int PER_DIRECTION = 10, FEATURES = 4 * PER_DIRECTION, BINS = 16, SIZE = FEATURES * (BINS + 1);
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final String[] NAMES = {"Move available", "Largest merge", "Merge points", "Change in empty cells",
            "Change in equal neighbours", "Change in one-stage neighbours", "Largest-tile borders",
            "Merge-gap spawn exposure", "Merge size with gap exposure", "Change in neighbour differences"};
    record Features(double[] values) {}
    static final class Cache {
        private record Key(byte[] cells) {
            @Override public int hashCode() { return Arrays.hashCode(cells); }
            @Override public boolean equals(Object o) { return o instanceof Key k && Arrays.equals(cells, k.cells); }
        }
        private final Map<Key, Features[]> boards = new LinkedHashMap<>(4096, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Key, Features[]> e) { return size() > 4096; }
        };
        Features get(byte[] cells, int action) {
            Key key = new Key(cells);
            Features[] values = boards.get(key);
            if (values == null) { values = new Features[4]; boards.put(new Key(cells.clone()), values); }
            if (values[action] == null) values[action] = extract(Board.fromCells(cells), Direction.at(action));
            return values[action];
        }
    }
    private final Cache cache;
    private final double[] weights = new double[SIZE], evidence = new double[SIZE];
    PreviewModel(Cache cache) { this.cache = cache; }
    double[] weightArray() { return weights; }
    Features features(byte[] board, int action) { return cache.get(board, action); }
    double predict(byte[] board, int action) { return predict(features(board, action)); }
    double predict(Features features) { return dot(features, weights); }
    static double dot(Features features, double[] values) {
        double total = 0;
        for (int f = 0; f < FEATURES; f++) total += term(f, features.values[f], values);
        return total;
    }
    private static double term(int f, double x, double[] values) {
        double coordinate = Math.max(0, Math.min(1, x)) * BINS;
        int lo = (int) coordinate, hi = Math.min(BINS, lo + 1); double fraction = coordinate - lo;
        return (1 - fraction) * values[f * (BINS + 1) + lo] + fraction * values[f * (BINS + 1) + hi];
    }
    static void accumulate(Features features, double amount, double[] into) {
        for (int f = 0; f < FEATURES; f++) {
            double x = Math.max(0, Math.min(1, features.values[f])) * BINS;
            int lo = (int) x, hi = Math.min(BINS, lo + 1); double fraction = x - lo;
            into[f * (BINS + 1) + lo] += amount * (1 - fraction);
            into[f * (BINS + 1) + hi] += amount * fraction;
        }
    }
    double[] changes(double[] gradient, double[] seen) {
        double[] result = new double[SIZE];
        for (int i = 0; i < SIZE; i++) result[i] = AdditiveModel.contextRate(evidence[i] + seen[i]) * gradient[i];
        return result;
    }
    void apply(double[] changes, double[] seen, double scale) {
        for (int i = 0; i < SIZE; i++) { weights[i] -= scale * changes[i]; evidence[i] += seen[i]; }
    }
    void copyWeightsFrom(PreviewModel other) { System.arraycopy(other.weights, 0, weights, 0, SIZE); }
    void appendRankings(List<RankingCatalog.Factor> into) {
        for (int f = 0; f < FEATURES; f++) {
            int type = f % PER_DIRECTION; List<RankingCatalog.Entry> rows = new ArrayList<>();
            for (int bin = 0; bin <= BINS; bin++) {
                if (type == 0 && bin != 0 && bin != BINS || type == 6 && bin != 0 && bin != BINS / 2 && bin != BINS) continue;
                double x = bin / (double) BINS;
                String label = switch (type) {
                    case 0 -> bin == 0 ? "Unavailable" : "Available";
                    case 1 -> bin == 0 ? "No merge" : "Merge into " + (1L << bin) + (bin == BINS ? " or larger" : "");
                    case 2 -> String.format(Locale.ROOT, "%.1f hypothetical points", Math.expm1(x * 20 * Math.log(2)));
                    case 3 -> String.format(Locale.ROOT, "%+.0f empty cells", (x - .5) * 32);
                    case 4, 5 -> String.format(Locale.ROOT, "%+.0f neighbouring pairs", (x - .5) * 48);
                    case 6 -> new String[]{"Interior", "Edge", "Corner"}[(int)(x * 2)];
                    case 7 -> String.format(Locale.ROOT, "%.2f%% gap exposure", x * 100);
                    case 8 -> String.format(Locale.ROOT, "Merge size × gap exposure: %.4f", x);
                    default -> String.format(Locale.ROOT, "%+.0f summed neighbour-stage differences", (x - .5) * 256);
                };
                int index = f * (BINS + 1) + bin;
                rows.add(new RankingCatalog.Entry(label, weights[index] * Learner.SCORE_SCALE, evidence[index]));
            }
            into.add(RankingCatalog.fixed("Preview " + DIRECTIONS[f / PER_DIRECTION] + ": " + NAMES[type], BoardFacts.Group.PREVIEW.label,
                    "Conditional second slide toward " + DIRECTIONS[f / PER_DIRECTION] + ", omitting the intervening spawn. "
                    + "These are learned observations, with no automatic reward for hypothetical merges. Intermediate values are interpolated.", rows, 0));
        }
    }
    List<AdditiveModel.Contribution> explain(Board board, Direction first) {
        Features facts = features(board.cells(), first.ordinal());
        List<AdditiveModel.Contribution> result = new ArrayList<>();
        for (int f = 0; f < FEATURES; f++) {
            int type = f % PER_DIRECTION; double value = facts.values[f];
            String detail = switch (type) {
                case 0 -> value == 0 ? "This slide does not move existing tiles" : "This slide moves existing tiles";
                case 1 -> "Largest hypothetical merge exponent: " + Math.round(value * 16);
                case 2 -> String.format(Locale.ROOT, "Hypothetical score gain: %.0f", Math.expm1(value * 20 * Math.log(2)));
                case 3 -> "Empty-cell change across both slides: " + Math.round((value - .5) * 32);
                case 4, 5 -> "Adjacent-pair count change across both slides: " + Math.round((value - .5) * 48);
                case 6 -> "Borders occupied by a largest tile after both slides: " + Math.round(value * 2);
                case 7 -> String.format(Locale.ROOT, "%.1f%% chance the intervening spawn lands in the union of gaps inside planned pairs of tiles worth at least 8; exact gap occupancy, not probability of losing all merges", value * 100);
                case 8 -> String.format(Locale.ROOT, "Largest merge exponent / 16 multiplied by gap exposure: %.3f", value);
                default -> String.format(Locale.ROOT, "Change in summed neighbouring stage differences: %.0f", (value - .5) * 256);
            };
            result.add(new AdditiveModel.Contribution("Preview " + DIRECTIONS[f / PER_DIRECTION] + ": " + NAMES[type],
                    BoardFacts.Group.PREVIEW, "After " + first + ", then " + DIRECTIONS[f / PER_DIRECTION]
                    + ", omitting the intervening tile. " + detail + ". This continuation is conditional, not an earned reward.",
                    term(f, value, weights) * Learner.SCORE_SCALE));
        }
        return result;
    }
    static Features extract(Board before, Direction first) {
        Board after = before.slide(first); double[] values = new double[FEATURES];
        byte[] original = before.cells(), middle = after.cells();
        int[] initial = statistics(original); int empty = 0;
        for (byte tile : middle) if (tile == 0) empty++;
        for (Direction second : DIRECTIONS) {
            int f = second.ordinal() * PER_DIRECTION;
            Board end = after.slide(second); int[] stats = statistics(end.cells());
            int largestMerge = 0, gaps = 0;
            for (int line = 0; line < 4; line++) {
                int previousValue = 0, previousOffset = -1;
                for (int offset = 0; offset < 4; offset++) {
                    int index = index(second, line, offset), value = middle[index];
                    if (value == 0) continue;
                    if (value == previousValue) {
                        largestMerge = Math.max(largestMerge, value + 1);
                        if (value >= 3) for (int gap = previousOffset + 1; gap < offset; gap++) gaps |= 1 << index(second, line, gap);
                        previousValue = 0; previousOffset = -1;
                    } else { previousValue = value; previousOffset = offset; }
                }
            }
            double exposure = empty == 0 ? 0 : Integer.bitCount(gaps) / (double) empty;
            values[f] = end == after ? 0 : 1;
            values[f + 1] = Math.min(1, largestMerge / 16.0);
            values[f + 2] = Math.min(1, Math.log1p(end.score() - after.score()) / Math.log(2) / 20);
            values[f + 3] = .5 + (stats[0] - initial[0]) / 32.0;
            values[f + 4] = .5 + (stats[1] - initial[1]) / 48.0;
            values[f + 5] = .5 + (stats[2] - initial[2]) / 48.0;
            values[f + 6] = stats[3] / 2.0;
            values[f + 7] = exposure;
            values[f + 8] = values[f + 1] * exposure;
            values[f + 9] = Math.max(0, Math.min(1, .5 + (stats[4] - initial[4]) / 256.0));
        }
        return new Features(values);
    }
    private static int[] statistics(byte[] cells) {
        int empty = 0, equal = 0, close = 0, borders = 0, difference = 0, largest = 0;
        for (byte cell : cells) largest = Math.max(largest, cell);
        for (int i = 0; i < 16; i++) {
            int tile = cells[i];
            if (tile == 0) { empty++; continue; }
            if (tile == largest) borders = Math.max(borders, (i / 4 == 0 || i / 4 == 3 ? 1 : 0) + (i % 4 == 0 || i % 4 == 3 ? 1 : 0));
            for (int stride : new int[]{1, 4}) {
                if (stride == 1 && i % 4 == 3 || i + stride >= 16 || cells[i + stride] == 0) continue;
                int distance = Math.abs(tile - cells[i + stride]);
                if (distance == 0) equal++; if (distance == 1) close++; difference += distance;
            }
        }
        return new int[]{empty, equal, close, borders, difference};
    }
    private static int index(Direction d, int line, int offset) {
        return switch (d) { case LEFT -> line * 4 + offset; case RIGHT -> line * 4 + 3 - offset;
            case UP -> offset * 4 + line; case DOWN -> (3 - offset) * 4 + line; };
    }
    void write(DataOutputStream out) throws IOException {
        out.writeInt(1); for (double v : weights) out.writeDouble(v); for (double v : evidence) out.writeDouble(v);
    }
    static PreviewModel read(DataInputStream in, Cache cache) throws IOException {
        if (in.readInt() != 1) throw new IOException("Unsupported preview version");
        PreviewModel model = new PreviewModel(cache);
        for (int i = 0; i < SIZE; i++) { model.weights[i] = in.readDouble(); if (!Double.isFinite(model.weights[i])) throw new IOException("Invalid preview weights"); }
        for (int i = 0; i < SIZE; i++) { model.evidence[i] = in.readDouble(); if (!Double.isFinite(model.evidence[i]) || model.evidence[i] < 0) throw new IOException("Invalid preview exposure"); }
        return model;
    }
}
