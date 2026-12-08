package learning;

import game.*;
import java.io.*;
import java.util.*;

/** Zero-initialized, sparse additive tables. Keys describe relationships, never their desirability. */
public final class RelationalModel {
    public static final int VERSION = 1;
    private static final int SLOTS = 16 * 4 + 16 + 9;
    private static final int MAX_ENTRIES = 4_000_000;
    private record Key(byte[] cells, int action) {
        @Override public int hashCode() { return 31 * Arrays.hashCode(cells) + action; }
        @Override public boolean equals(Object other) {
            return other instanceof Key k && action == k.action && Arrays.equals(cells, k.cells);
        }
    }
    static final class Cache {
        /** Lean vocabulary (v14): omits neighbour rings, tile movement, neighbour changes and relative lines. */
        final boolean lean;
        Cache() { this(LEAN); }
        Cache(boolean lean) { this.lean = lean; }
        final Map<Key, Features> actions = new LinkedHashMap<>(2048, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Key, Features> entry) { return size() > 2048; }
        };
        Features get(byte[] cells, int action) {
            Key key = new Key(cells, action);
            Features result = actions.get(key);
            if (result == null) {
                result = extract(Board.fromCells(cells), Direction.at(action), false, lean);
                actions.put(new Key(cells.clone(), action), result);
            }
            return result;
        }
    }
    static final class Features {
        final long[] keys;
        final int[] slots;
        final String[] observations;
        private double norm = -1;
        Features(List<Long> keys, List<Integer> slots, String[] observations) {
            this.keys = keys.stream().mapToLong(Long::longValue).toArray();
            this.slots = slots.stream().mapToInt(Integer::intValue).toArray();
            this.observations = observations;
        }
        double squaredNorm() {
            if (norm >= 0) return norm;
            Map<Long, Integer> counts = new HashMap<>();
            for (long key : keys) counts.merge(key, 1, Integer::sum);
            norm = 0;
            for (int count : counts.values()) norm += count * count;
            return norm;
        }
    }
    private static final class Entry {
        double weight, exposure;
        long changedEpoch = -1;
        Entry(double weight, double exposure) { this.weight = weight; this.exposure = exposure; }
    }
    private final Map<Long, Entry> table = new HashMap<>();
    // A journal shared with the most recently synchronized snapshot. Other destinations fall back to a full copy.
    private final List<Long> changed = new ArrayList<>();
    private boolean trackChanges;
    private long journalEpoch, copiedEpoch = -1;
    private RelationalModel copiedSource;
    private final Cache cache;
    public RelationalModel() { this(new Cache()); }
    RelationalModel(Cache cache) { this.cache = cache; }
    public int parameters() { return table.size(); }
    boolean lean() { return cache.lean; }
    /** Online (v14) update of one entry; creates it when absent. */
    void addWeight(long key, double change) {
        Entry entry = table.get(key);
        if (entry == null) { if (table.size() >= MAX_ENTRIES) return; entry = new Entry(0, 0); table.put(key, entry); }
        entry.weight += change; entry.exposure++;
    }
    private RankingCatalog.Entry ranking(String label, long... keys) {
        double points = 0, support = Double.POSITIVE_INFINITY;
        for (long key : keys) { Entry e = table.get(key); points += e == null ? 0 : e.weight * Learner.SCORE_SCALE; support = Math.min(support, e == null ? 0 : e.exposure); }
        return new RankingCatalog.Entry(label, points, support);
    }
    void appendRankings(List<RankingCatalog.Factor> into) {
        List<String> sizes = new ArrayList<>(); List<List<RankingCatalog.Entry>> positions = new ArrayList<>();
        for (int exponent = 1; exponent <= 62; exponent++) {
            sizes.add("Largest tile: " + value(exponent));
            List<RankingCatalog.Entry> levels = new ArrayList<>();
            for (int border = 0; border <= 2; border++) levels.add(ranking(borderName(border), key(1,border),key(2,((long)exponent << 2) | border)));
            positions.add(List.copyOf(levels));
        }
        into.add(new RankingCatalog.Factor("Largest tile: corner, edge or interior", BoardFacts.Group.POSITIONS.label,
                "Sum of the relative-largest position term and the absolute tile-size position term, for one largest tile (possibly tied). "
                + "The difference isolates these two terms. Neighbours, movement, cell-specific values and other patterns can change the full move ranking.",
                List.copyOf(sizes), positions::get, 10, 1));
        if (!cache.lean) {
        into.add(RankingCatalog.fixed("Largest tile: stay in a corner or move away", BoardFacts.Group.MOVEMENT.label,
                "One movement term for a largest tile starting in a corner, without merging. Compare location and travel distance together. Other resulting-board terms are separate.",
                List.of(ranking("Stay in this corner",key(4, motion(0,2,2,false) << 2)),
                        ranking("Move 1 cell to an edge",key(4,(motion(0,2,1,false) << 2) | 1)),
                        ranking("Move 2 cells to an edge",key(4,(motion(0,2,1,false) << 2) | 2)),
                        ranking("Move 3 cells to another corner",key(4,(motion(0,2,2,false) << 2) | 3))),0));
        List<List<RankingCatalog.Entry>> neighbourChanges = new ArrayList<>();
        for (int to : new int[]{2,1}) {
            long prefix = ((motion(0,2,to,false) << 7) | 61) << 6; // neighbour one stage smaller
            neighbourChanges.add(List.of(ranking("Keep one neighbour one stage smaller",key(5,prefix | 8 | 1)),
                    ranking("Lose that neighbour",key(5,prefix | 8))));
        }
        into.add(new RankingCatalog.Factor("Largest tile: keep or lose a close-value neighbour",BoardFacts.Group.NEIGHBOURS.label,
                "One neighbour-change term. The tile is largest before moving, starts in a corner and does not merge; it has exactly one neighbour one stage smaller before the move. "
                + "The chosen context fixes its destination type. Other neighbours and other factor contributions are separate.",
                List.of("Destination is a corner; no merge","Destination is an edge; no merge"),neighbourChanges::get,0,0));
        }

        // Copy primitive data once. Large pattern descriptions are decoded only for rows being read.
        long[] keys = table.keySet().stream().mapToLong(Long::longValue).sorted().toArray();
        double[] values = new double[keys.length], exposures = new double[keys.length];
        for (int i = 0; i < keys.length; i++) { Entry e = table.get(keys[i]); values[i] = e.weight * Learner.SCORE_SCALE; exposures[i] = e.exposure; }
        String[] names = {"Relative tile size and position", "Absolute tile size and position", "Local neighbour layouts",
                "Tile movements", "Neighbour changes", "Four-cell tile sequences", "Four-cell relative-value sequences", "Two-by-two tile patterns"};
        for (int family = 1, cursor = 0; family <= 8; family++) {
            int start = cursor; while (cursor < keys.length && keys[cursor] >>> 56 == family) cursor++;
            int from = start, count = cursor - start;
            if (cache.lean && leanFamily(family)) continue;
            List<RankingCatalog.Entry> entries = rankingSlice(keys,values,exposures,from,count);
            into.add(new RankingCatalog.Factor(names[family-1] + " — all stored entries", "Detailed relationship tables",
                    count + " stored entries. Each value contributes once per matching tile or pattern; a move can activate several entries. "
                    + "Choose a reference row to compare two exact entries. Read both conditions: this is not a whole-board benefit or a causal test.",
                    List.of("Stored patterns"),ignored -> entries,0,0));
        }
    }
    private static List<RankingCatalog.Entry> rankingSlice(long[] keys, double[] values, double[] exposures, int from, int count) {
        return new AbstractList<>() {
            public int size() { return count; }
            public RankingCatalog.Entry get(int index) {
                Objects.checkIndex(index,count); int i = from + index;
                return new RankingCatalog.Entry(() -> describeKey(keys[i]), values[i], exposures[i]);
            }
        };
    }
    private static long motion(int gap, int from, int to, boolean merged) {
        return (((((long)gap << 2) | from) << 2) | to) << 1 | (merged ? 1 : 0);
    }
    private static String borderName(int border) { return switch (border) { case 0 -> "Interior"; case 1 -> "Edge"; case 2 -> "Corner"; default -> "Unknown position"; }; }
    private static String motionText(long context) {
        return relative((int)(context >>> 5)) + "; " + borderName((int)(context >>> 3) & 3) + " → " + borderName((int)(context >>> 1) & 3)
                + ((context & 1) == 0 ? "; no merge" : "; merges");
    }
    private static String describeKey(long key) {
        int family = (int)(key >>> 56); long data = key & 0x00ffffffffffffffL;
        if (family == 1) return relative((int)(data >>> 2)) + "; " + borderName((int)data & 3);
        if (family == 2) return value((int)(data >>> 2)) + "; " + borderName((int)data & 3);
        if (family == 3) {
            StringJoiner ring = new StringJoiner(", ","[","]");
            for (int i = 3; i >= 0; i--) ring.add(relation((int)(data >>> (7*i)) & 127));
            return relative((int)(data >>> 28)) + "; neighbour ring " + ring + " (rotations/reflections shared)";
        }
        if (family == 4) return motionText(data >>> 2) + "; travels " + (data & 3) + " cell(s)";
        if (family == 5) return motionText(data >>> 13) + "; " + relation((int)(data >>> 6) & 127) + ": " + ((data >>> 3) & 7) + " → " + (data & 7);
        StringJoiner sequence = new StringJoiner(", ","[","]"); long packed = data >>> (family == 8 ? 2 : 1);
        for (int i = 3; i >= 0; i--) {
            int code = (int)(packed >>> (6*i)) & 63;
            sequence.add(family == 7 && code != 0 ? "max-" + (code-1) : value(code));
        }
        if (family == 8) return new String[]{"Corner", "Edge", "Central", "Unknown"}[(int)data & 3] + " 2×2 ring " + sequence + " (rotations/reflections shared)";
        return ((data & 1) == 1 ? "Outer" : "Inner") + " line " + sequence + " (reversal shared)";
    }
    Features features(byte[] cells, int action) { return cache.get(cells, action); }
    private double weight(long key) { Entry entry = table.get(key); return entry == null ? 0 : entry.weight; }
    double predict(Features features) {
        double result = 0;
        for (long key : features.keys) result += weight(key);
        return result;
    }
    double predict(byte[] cells, int action) { return predict(features(cells, action)); }
    public void copyWeightsFrom(RelationalModel source) {
        if (source == this) return;
        if (copiedSource == source && copiedEpoch == source.journalEpoch) {
            for (Long key : source.changed) copyEntry(key, source.table.get(key));
        } else {
            table.keySet().removeIf(key -> !source.table.containsKey(key));
            source.table.forEach(this::copyEntry);
        }
        // A copied model may itself be used as a source. Invalidate its downstream journals.
        journalEpoch++; changed.clear();
        source.trackChanges = true; source.changed.clear(); source.journalEpoch++;
        copiedSource = source; copiedEpoch = source.journalEpoch;
    }
    private void copyEntry(Long key, Entry entry) {
        Entry destination = table.get(key);
        if (destination == null) table.put(key, new Entry(entry.weight, 0));
        else { destination.weight = entry.weight; destination.exposure = 0; }
    }
    void accumulate(Features features, double delta, double exposure, Map<Long, double[]> gradient) {
        for (long key : features.keys) {
            double[] values = gradient.computeIfAbsent(key, ignored -> new double[2]);
            values[0] += delta; values[1] += exposure;
        }
    }
    double rate(long key, double exposure) {
        Entry entry = table.get(key);
        return AdditiveModel.contextRate((entry == null ? 0 : entry.exposure) + exposure);
    }
    void apply(Map<Long, double[]> gradient, double scale) {
        copiedSource = null;
        for (var item : gradient.entrySet()) {
            Entry entry = table.get(item.getKey());
            if (entry == null) {
                if (table.size() >= MAX_ENTRIES) continue; // Keep existing knowledge; no collision or eviction.
                entry = new Entry(0, 0); table.put(item.getKey(), entry);
            }
            entry.exposure += item.getValue()[1];
            entry.weight -= scale * AdditiveModel.contextRate(entry.exposure) * item.getValue()[0];
            if (trackChanges && entry.changedEpoch != journalEpoch) {
                changed.add(item.getKey()); entry.changedEpoch = journalEpoch;
            }
        }
    }
    public List<AdditiveModel.Contribution> explain(Board before, Direction direction) {
        Features facts = extract(before, direction, true, cache.lean);
        double[] sums = new double[SLOTS];
        for (int i = 0; i < facts.keys.length; i++) sums[facts.slots[i]] += weight(facts.keys[i]);
        List<AdditiveModel.Contribution> result = new ArrayList<>();
        for (int slot = 0; slot < SLOTS; slot++) if (!cache.lean || !leanSlot(slot)) result.add(new AdditiveModel.Contribution(
                name(slot), group(slot), facts.observations[slot], sums[slot] * Learner.SCORE_SCALE));
        return List.copyOf(result);
    }
    private static String name(int slot) {
        if (slot < 16) return "Resulting tile value and borders from " + BoardFacts.cell(slot);
        if (slot < 32) return "Resulting neighbour pattern from " + BoardFacts.cell(slot - 16);
        if (slot < 48) return "Position change of tile from " + BoardFacts.cell(slot - 32);
        if (slot < 64) return "Neighbour changes of tile from " + BoardFacts.cell(slot - 48);
        if (slot < 80) {
            int line = (slot - 64) % 8;
            return (slot < 72 ? "Tile sequence in " : "Relative value sequence in ")
                    + (line < 4 ? "row " + (line + 1) : "column " + (line - 3));
        }
        int square = slot - 80;
        return "Two-by-two pattern at " + BoardFacts.cell(square / 3 * 4 + square % 3);
    }
    private static BoardFacts.Group group(int slot) {
        if (slot < 16) return BoardFacts.Group.POSITIONS;
        if (slot < 32 || slot >= 80 || slot >= 48 && slot < 64) return BoardFacts.Group.NEIGHBOURS;
        if (slot < 48) return BoardFacts.Group.MOVEMENT;
        return BoardFacts.Group.LINES;
    }
    private static long key(int family, long data) { return ((long) family << 56) | data; }
    /** Experiment default for caches built without an explicit vocabulary (-Dlab.lean=true). */
    static final boolean LEAN = Boolean.getBoolean("lab.lean");
    static boolean leanFamily(int family) { return family == 3 || family == 4 || family == 5 || family == 7; }
    static boolean leanSlot(int slot) { return slot >= 16 && slot < 64 || slot >= 72 && slot < 80; }
    private static void emit(List<Long> keys, List<Integer> slots, int slot, int family, long data) {
        keys.add(key(family, data)); slots.add(slot);
    }
    private static int max(byte[] cells) { int max = 0; for (byte cell : cells) max = Math.max(max, cell); return max; }
    public static int borders(int cell) {
        return (cell / 4 == 0 || cell / 4 == 3 ? 1 : 0) + (cell % 4 == 0 || cell % 4 == 3 ? 1 : 0);
    }
    private static String place(int cell) {
        return BoardFacts.cell(cell) + " (" + new String[]{"interior", "edge", "corner"}[borders(cell)] + ")";
    }
    private static String relative(int gap) { return gap == 0 ? "largest (possibly tied)" : gap + " stage(s) below the largest"; }
    private static String value(int exponent) { return exponent == 0 ? "empty" : Long.toString(1L << exponent); }
    private static int[] neighbours(byte[] cells, int cell) {
        int[] result = new int[4]; // clockwise, empty=0, border=127, signed stage difference + 62 otherwise
        for (int d = 0; d < 4; d++) {
            int row = cell / 4 + new int[]{-1, 0, 1, 0}[d], col = cell % 4 + new int[]{0, 1, 0, -1}[d];
            result[d] = row < 0 || row > 3 || col < 0 || col > 3 ? 127
                    : cells[row * 4 + col] == 0 ? 0 : cells[row * 4 + col] - cells[cell] + 62;
        }
        return result;
    }
    private static long canonicalCycle(int[] values, int bits) {
        long best = Long.MAX_VALUE;
        for (int start = 0; start < 4; start++) for (int stride : new int[]{1, -1}) {
            long packed = 0;
            for (int i = 0; i < 4; i++) packed = (packed << bits) | values[Math.floorMod(start + stride * i, 4)];
            best = Math.min(best, packed);
        }
        return best;
    }
    private static String neighbourText(int[] neighbours) {
        StringJoiner text = new StringJoiner(", ");
        String[] directions = {"above", "right", "below", "left"};
        for (int i = 0; i < 4; i++) text.add(directions[i] + ": " + relation(neighbours[i]));
        return text.toString();
    }
    private static String relation(int encoded) {
        return encoded == 127 ? "border" : encoded == 0 ? "empty" : encoded == 62 ? "equal value"
                : (encoded - 62) + " stage(s) relative to this tile";
    }
    private static Features extract(Board before, Direction direction, boolean describe, boolean lean) {
        Features full = extract(before, direction, describe);
        if (!lean) return full;
        List<Long> keys = new ArrayList<>(full.keys.length); List<Integer> slots = new ArrayList<>(full.keys.length);
        for (int i = 0; i < full.keys.length; i++) if (!leanFamily((int) (full.keys[i] >>> 56))) { keys.add(full.keys[i]); slots.add(full.slots[i]); }
        return new Features(keys, slots, full.observations);
    }
    private static Features extract(Board before, Direction direction, boolean describe) {
        Board.MoveOutcome outcome = before.analyze(direction);
        if (outcome.board() == before) throw new IllegalArgumentException("Illegal relational action");
        byte[] original = before.cells(), after = outcome.board().cells();
        int beforeMax = max(original), afterMax = max(after);
        List<Long> keys = new ArrayList<>(200); List<Integer> slots = new ArrayList<>(200);
        String[] observations = describe ? new String[SLOTS] : null;
        if (describe) Arrays.fill(observations, "No tile here before this move");
        // Keep contrasts attached to the same original tile, rather than comparing different
        // occupants of a cell. A merged result is counted once, under its lowest-index origin.
        int[] owner = new int[16]; Arrays.fill(owner, 16);
        for (Board.TileMotion motion : outcome.tiles()) owner[motion.to()] = Math.min(owner[motion.to()], motion.from());
        if (describe) for (Board.TileMotion motion : outcome.tiles()) if (owner[motion.to()] != motion.from()) {
            observations[motion.from()] = "Merged result counted with tile from " + BoardFacts.cell(owner[motion.to()]);
            observations[16 + motion.from()] = observations[motion.from()];
        }
        for (int cell = 0; cell < 16; cell++) {
            int exponent = after[cell];
            if (exponent == 0) continue;
            int origin = owner[cell];
            int gap = afterMax - exponent, border = borders(cell);
            // Absolute size and relative size have separate entries, sharing experience at different game stages.
            emit(keys, slots, origin, 1, ((long) gap << 2) | border);
            emit(keys, slots, origin, 2, ((long) exponent << 2) | border);
            int[] neighbours = neighbours(after, cell);
            emit(keys, slots, 16 + origin, 3, ((long) gap << 28) | canonicalCycle(neighbours, 7));
            if (describe) {
                observations[origin] = value(exponent) + ", " + relative(gap) + ", " + place(cell) + ", " + border + " border(s)";
                observations[16 + origin] = value(exponent) + ", " + relative(gap) + ", " + place(cell) + "; " + neighbourText(neighbours);
            }
        }
        for (Board.TileMotion motion : outcome.tiles()) {
            int from = motion.from(), to = motion.to(), gap = beforeMax - original[from];
            int distance = Math.abs(from / 4 - to / 4) + Math.abs(from % 4 - to % 4);
            long context = (((((long) gap << 2) | borders(from)) << 2) | borders(to)) << 1 | (motion.merged() ? 1 : 0);
            emit(keys, slots, 32 + from, 4, (context << 2) | distance);
            int[] previous = neighbours(original, from), next = neighbours(after, to);
            int[] previousCounts = new int[124], nextCounts = new int[124];
            for (int item : previous) if (item != 127) previousCounts[item]++;
            for (int item : next) if (item != 127) nextCounts[item]++;
            StringJoiner changes = describe ? new StringJoiner("; ") : null;
            for (int relation = 0; relation < 124; relation++) {
                int a = previousCounts[relation], b = nextCounts[relation];
                if (a == 0 && b == 0) continue;
                emit(keys, slots, 48 + from, 5, (((context << 7) | relation) << 6) | (a << 3) | b);
                if (describe) changes.add(relation(relation) + ": " + a + " -> " + b);
            }
            if (describe) {
                String identity = value(original[from]) + " (" + relative(gap) + "), " + place(from) + " -> " + place(to)
                        + (motion.merged() ? "; merges into " + value(after[to]) : "; no merge");
                observations[32 + from] = identity;
                observations[48 + from] = identity + "; " + changes
                        + (motion.merged() ? ". After-neighbour stages are relative to the merged tile" : "");
            }
        }
        for (int type = 0; type < 2; type++) for (int line = 0; line < 8; line++) {
            long forward = 0, backward = 0;
            StringJoiner text = describe ? new StringJoiner(", ", "[", "]") : null;
            for (int k = 0; k < 4; k++) {
                int index = line < 4 ? line * 4 + k : k * 4 + line - 4;
                int exponent = after[index], code = type == 0 || exponent == 0 ? exponent : 1 + afterMax - exponent;
                forward = (forward << 6) | code; backward |= (long) code << (6 * k);
                if (describe) text.add(type == 0 ? value(exponent) : exponent == 0 ? "empty" : "max-" + (afterMax - exponent));
            }
            int outer = line % 4 == 0 || line % 4 == 3 ? 1 : 0, slot = 64 + type * 8 + line;
            emit(keys, slots, slot, 6 + type, (Math.min(forward, backward) << 1) | outer);
            if (describe) observations[slot] = (outer == 1 ? "Outer line " : "Inner line ") + text;
        }
        for (int row = 0; row < 3; row++) for (int col = 0; col < 3; col++) {
            int cell = row * 4 + col, slot = 80 + row * 3 + col;
            int[] square = {after[cell], after[cell + 1], after[cell + 5], after[cell + 4]};
            int position = (row == 1 ? 1 : 0) + (col == 1 ? 1 : 0);
            emit(keys, slots, slot, 8, (canonicalCycle(square, 6) << 2) | position);
            if (describe) observations[slot] = "[" + value(square[0]) + ", " + value(square[1]) + " / "
                    + value(square[3]) + ", " + value(square[2]) + "]; "
                    + new String[]{"corner block", "edge block", "central block"}[position];
        }
        return new Features(keys, slots, observations);
    }
    void write(DataOutputStream out) throws IOException {
        out.writeInt(VERSION); out.writeInt(table.size());
        long[] keys = table.keySet().stream().mapToLong(Long::longValue).sorted().toArray();
        for (long key : keys) { Entry entry = table.get(key); out.writeLong(key); out.writeDouble(entry.weight); out.writeDouble(entry.exposure); }
    }
    static RelationalModel read(DataInputStream in, Cache cache) throws IOException {
        if (in.readInt() != VERSION) throw new IOException("Unsupported relational vocabulary");
        int size = in.readInt();
        if (size < 0 || size > MAX_ENTRIES) throw new IOException("Invalid relational table size");
        RelationalModel model = new RelationalModel(cache); long previous = 0;
        for (int i = 0; i < size; i++) {
            long key = in.readLong(); double weight = in.readDouble(), exposure = in.readDouble();
            if (key <= previous || key >>> 56 < 1 || key >>> 56 > 8 || !Double.isFinite(weight)
                    || !Double.isFinite(exposure) || exposure < 0) throw new IOException("Invalid relational entry");
            model.table.put(key, new Entry(weight, exposure)); previous = key;
        }
        return model;
    }
}
