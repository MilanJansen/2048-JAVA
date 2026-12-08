package learning;

import game.*;
import java.util.*;

/** Fixed, versioned vocabulary. Facts describe outcomes; none assigns strategic rewards. */
public final class BoardFacts {
    public static final int VERSION = 2;
    public enum Group {
        BASE("Learned baseline"), POINTS("Immediate points"), EMPTY("Empty cells"),
        MOVES("Available moves"), MERGES("Merge opportunities"), SEPARATION("Equal-tile separation"),
        NEIGHBOURS("Neighbour values"), POSITIONS("Tile positions"), COUNTS("Tile counts"),
        RESULTS("Merge results"), MOVEMENT("Tile movement"), LINES("Row and column arrangement"),
        SPACE("Space distribution"), SPAWN("Effects of the next tile"),
        SPACE_MOVES("Space with available moves"), POSITION_PAIR("Tile position with equal-tile separation"),
        MERGE_SPAWN("Merge opportunities with next-tile effects"), PREVIEW("Conditional next-move preview");
        public final String label;
        Group(String label) { this.label = label; }
    }
    public record Definition(String name, Group group, int maximum, double scale, String format) {
        public String describe(double value) {
            return switch (format) {
                case "tile" -> value == 0 ? "empty" : Long.toString(1L << (int) value);
                case "merge" -> value == 0 ? "no merge here" : Long.toString(1L << (int) value);
                case "probability" -> String.format(Locale.ROOT, "%.1f%%", value * 100);
                case "points" -> String.format(Locale.ROOT, "%.1f points", Math.expm1(value * Math.log(2)));
                case "separation" -> value == 4 ? "no equal tile" : value == 3 ? "equal tile in another row/column"
                        : String.format(Locale.ROOT, "%.0f intervening tiles", value);
                case "neighbour" -> value == 0 ? "an empty cell in this pair" : value == 63 ? "equal values"
                        : String.format(Locale.ROOT, "%+.0f doublings toward right/down", value - 63);
                case "nearby" -> value == 5 ? "cell itself empty" : String.format(Locale.ROOT, "%.0f empty neighbours", value);
                case "mask" -> directions((int) value);
                default -> String.format(Locale.ROOT, value == Math.rint(value) ? "%.0f" : "%.2f", value);
            };
        }
    }
    public record Interaction(String name, Group group, int first, int second) {}
    public record Action(double immediate, double[] values, boolean guaranteedTerminal) {}
    public static final List<Definition> DEFINITIONS;
    public static final List<Interaction> INTERACTIONS;
    private static final int EMPTY, MOVES, MASK, NEXT_MERGES, NEXT_POINTS, SEPARATION,
            POSITIONS, NEAREST, COUNTS, NEIGHBOURS, NEARBY, LINES, MOVEMENT, MERGE_RESULTS,
            SPAWN_MOVES, SPAWN_MIN, SPAWN_MAX, SPAWN_END, SPAWN_LEGAL, SPAWN_MERGES, SPAWN_CHANCE, SPAWN_POINTS, IMMEDIATE;

    static {
        List<Definition> d = new ArrayList<>();
        EMPTY = add(d, "Empty cells", Group.EMPTY, 16);
        MOVES = add(d, "Available directions before spawn", Group.MOVES, 4);
        MASK = add(d, "Which directions are available before spawn", Group.MOVES, 15, 1, "mask");
        NEXT_MERGES = d.size();
        for (Direction a : Direction.values()) add(d, "Next-slide merges before spawn: " + a, Group.MERGES, 8);
        NEXT_POINTS = d.size();
        for (Direction a : Direction.values()) add(d, "Next-slide points before spawn: " + a, Group.MERGES, 64, 1, "points");
        SEPARATION = d.size();
        for (String axis : new String[]{"row", "column"}) for (int n = 0; n <= 2; n++)
            add(d, "Equal pairs in a " + axis + " with " + n + " intervening tiles", Group.SEPARATION, 24);
        POSITIONS = d.size();
        for (int i = 0; i < 16; i++) add(d, "Tile at " + location(i), Group.POSITIONS, 62, 1, "tile");
        NEAREST = d.size();
        for (int i = 0; i < 16; i++) add(d, "Nearest equal tile from " + cell(i), Group.SEPARATION, 4, 1, "separation");
        COUNTS = d.size();
        for (int exponent = 1; exponent <= 62; exponent++) add(d, "Count of " + (1L << exponent) + " tiles", Group.COUNTS, 16);
        NEIGHBOURS = d.size();
        for (int axis = 0; axis < 2; axis++) for (int line = 0; line < 4; line++) for (int k = 0; k < 3; k++)
            add(d, "Neighbours " + cell(index(axis, line, k)) + " / " + cell(index(axis, line, k + 1)), Group.NEIGHBOURS, 125, 1, "neighbour");
        NEARBY = d.size();
        for (int i = 0; i < 16; i++) add(d, "Space beside " + cell(i), Group.EMPTY, 5, 1, "nearby");
        LINES = d.size();
        for (int axis = 0; axis < 2; axis++) for (int line = 0; line < 4; line++) {
            String label = (axis == 0 ? "Row " : "Column ") + (line + 1);
            add(d, label + ": empty cells", Group.SPACE, 4);
            add(d, label + ": gaps between tiles", Group.SPACE, 2);
            add(d, label + ": increases", Group.LINES, 3);
            add(d, label + ": decreases", Group.LINES, 3);
            add(d, label + ": changes between increasing/decreasing", Group.LINES, 2);
        }
        MOVEMENT = d.size();
        add(d, "Tiles that change cell", Group.MOVEMENT, 16);
        add(d, "Total cells travelled by tiles", Group.MOVEMENT, 48);
        add(d, "Tiles that stay in their cell", Group.MOVEMENT, 16);
        add(d, "Merges made by this move", Group.RESULTS, 8);
        MERGE_RESULTS = d.size();
        for (int i = 0; i < 16; i++) add(d, "New merged tile at " + cell(i), Group.RESULTS, 62, 1, "merge");
        SPAWN_MOVES = add(d, "Mean available directions after spawn", Group.SPAWN, 4);
        SPAWN_MIN = add(d, "Minimum available directions after spawn", Group.SPAWN, 4);
        SPAWN_MAX = add(d, "Maximum available directions after spawn", Group.SPAWN, 4);
        SPAWN_END = add(d, "Chance of game over after spawn", Group.SPAWN, 10, 10, "probability");
        SPAWN_LEGAL = d.size();
        for (Direction a : Direction.values()) add(d, "Chance direction is available after spawn: " + a, Group.SPAWN, 10, 10, "probability");
        SPAWN_MERGES = d.size();
        for (Direction a : Direction.values()) add(d, "Mean merges after spawn: " + a, Group.SPAWN, 8);
        SPAWN_CHANCE = d.size();
        for (Direction a : Direction.values()) add(d, "Chance of at least one merge after spawn: " + a, Group.SPAWN, 10, 10, "probability");
        SPAWN_POINTS = d.size();
        for (Direction a : Direction.values()) add(d, "Mean next-slide points after spawn: " + a, Group.SPAWN, 64, 1, "points");
        IMMEDIATE = add(d, "Immediate points", Group.POINTS, 64, 1, "points");
        DEFINITIONS = List.copyOf(d);
        List<Interaction> interactions = new ArrayList<>();
        interactions.add(new Interaction("Empty cells with available directions", Group.SPACE_MOVES, EMPTY, MOVES));
        for (int i = 0; i < 16; i++) interactions.add(new Interaction("Tile value and separation at " + location(i),
                Group.POSITION_PAIR, POSITIONS + i, NEAREST + i));
        for (int a = 0; a < 4; a++) interactions.add(new Interaction("Merges and next-tile chance: " + Direction.at(a),
                Group.MERGE_SPAWN, NEXT_MERGES + a, SPAWN_CHANCE + a));
        INTERACTIONS = List.copyOf(interactions);
    }
    private BoardFacts() {}
    private static int add(List<Definition> d, String name, Group group, int max) { return add(d, name, group, max, 1, "number"); }
    private static int add(List<Definition> d, String name, Group group, int max, double scale, String format) {
        d.add(new Definition(name, group, max, scale, format)); return d.size() - 1;
    }
    public static String cell(int i) { return "r" + (i / 4 + 1) + "c" + (i % 4 + 1); }
    private static String location(int i) {
        int borders = (i / 4 == 0 || i / 4 == 3 ? 1 : 0) + (i % 4 == 0 || i % 4 == 3 ? 1 : 0);
        return cell(i) + (borders == 2 ? " (corner)" : borders == 1 ? " (edge)" : " (interior)");
    }
    public static String describe(int index, double[] values) {
        if (index >= NEAREST && index < NEAREST + 16 && values[POSITIONS + index - NEAREST] == 0) return "cell empty";
        return DEFINITIONS.get(index).describe(values[index]);
    }
    private static int index(int axis, int line, int offset) { return axis == 0 ? line * 4 + offset : offset * 4 + line; }
    private static double logPoints(double points) { return Math.log1p(points) / Math.log(2); }
    private static int empty(byte[] cells) { int n = 0; for (byte c : cells) if (c == 0) n++; return n; }
    private static int distance(int a, int b) { return Math.abs(a / 4 - b / 4) + Math.abs(a % 4 - b % 4); }
    public static String directions(int mask) {
        StringJoiner text = new StringJoiner(", ");
        for (Direction a : Direction.values()) if ((mask & (1 << a.ordinal())) != 0) text.add(a.toString());
        return mask == 0 ? "none" : text.toString();
    }
    /** All spatial facts refer to the deterministic result before the new tile, except explicitly labelled spawn facts. */
    public static Action extract(Board before, Direction direction) {
        Board.MoveOutcome outcome = before.analyze(direction);
        Board after = outcome.board();
        if (after == before) return null;
        byte[] cells = after.cells();
        double[] v = new double[DEFINITIONS.size()];
        v[IMMEDIATE] = logPoints(after.score() - before.score());
        int empties = empty(cells), mask = 0;
        v[EMPTY] = empties;
        for (Direction a : Direction.values()) {
            Board next = after.slide(a);
            if (next != after) mask |= 1 << a.ordinal();
            v[NEXT_MERGES + a.ordinal()] = empty(next.cells()) - empties;
            v[NEXT_POINTS + a.ordinal()] = logPoints(next.score() - after.score());
        }
        v[MOVES] = Integer.bitCount(mask); v[MASK] = mask;
        for (int i = 0; i < 16; i++) {
            v[POSITIONS + i] = cells[i];
            v[NEAREST + i] = 4;
            if (cells[i] == 0) { v[NEARBY + i] = 5; continue; }
            v[COUNTS + cells[i] - 1]++;
            for (int j = 0; j < 16; j++) {
                if (distance(i, j) == 1 && cells[j] == 0) v[NEARBY + i]++;
                if (j == i || cells[i] != cells[j]) continue;
                v[NEAREST + i] = Math.min(v[NEAREST + i], 3);
                int stride = i / 4 == j / 4 ? 1 : i % 4 == j % 4 ? 4 : 0;
                if (stride == 0) continue;
                int blockers = 0;
                for (int k = Math.min(i, j) + stride; k < Math.max(i, j); k += stride) if (cells[k] != 0) blockers++;
                v[NEAREST + i] = Math.min(v[NEAREST + i], blockers);
                if (j > i) v[SEPARATION + (stride == 1 ? 0 : 3) + blockers]++;
            }
        }
        int neighbour = NEIGHBOURS, lineBase = LINES;
        for (int axis = 0; axis < 2; axis++) for (int line = 0; line < 4; line++) {
            int previous = 0, sign = 0, first = -1, last = -1;
            for (int k = 0; k < 4; k++) {
                int current = cells[index(axis, line, k)];
                if (k < 3) {
                    int other = cells[index(axis, line, k + 1)];
                    v[neighbour++] = current == 0 || other == 0 ? 0 : other - current + 63;
                }
                if (current == 0) { v[lineBase]++; continue; }
                if (first < 0) first = k;
                last = k;
                if (previous != 0 && current != previous) {
                    int nextSign = Integer.signum(current - previous);
                    v[lineBase + (nextSign > 0 ? 2 : 3)]++;
                    if (sign != 0 && sign != nextSign) v[lineBase + 4]++;
                    sign = nextSign;
                }
                previous = current;
            }
            for (int k = first + 1; k < last; k++) if (cells[index(axis, line, k)] == 0) v[lineBase + 1]++;
            lineBase += 5;
        }
        for (Board.TileMotion tile : outcome.tiles()) {
            v[MOVEMENT + (tile.from() == tile.to() ? 2 : 0)]++;
            v[MOVEMENT + 1] += distance(tile.from(), tile.to());
            if (tile.merged()) v[MERGE_RESULTS + tile.to()] = cells[tile.to()];
        }
        v[MOVEMENT + 3] = empties - empty(before.cells());
        v[SPAWN_MIN] = 4;
        boolean guaranteedTerminal = true;
        for (Board.SpawnOutcome spawn : after.spawnOutcomes()) {
            int available = 0;
            byte[] spawned = spawn.board().cells(); int beforeEmpty = empty(spawned);
            for (Direction a : Direction.values()) {
                int n = a.ordinal(); Board next = spawn.board().slide(a);
                int merges = empty(next.cells()) - beforeEmpty;
                if (next != spawn.board()) { available++; v[SPAWN_LEGAL + n] += spawn.probability(); }
                v[SPAWN_MERGES + n] += spawn.probability() * merges;
                if (merges > 0) v[SPAWN_CHANCE + n] += spawn.probability();
                v[SPAWN_POINTS + n] += spawn.probability() * (next.score() - spawn.board().score());
            }
            v[SPAWN_MOVES] += spawn.probability() * available;
            v[SPAWN_MIN] = Math.min(v[SPAWN_MIN], available);
            v[SPAWN_MAX] = Math.max(v[SPAWN_MAX], available);
            if (available == 0) v[SPAWN_END] += spawn.probability();
            else guaranteedTerminal = false;
        }
        for (int a = 0; a < 4; a++) v[SPAWN_POINTS + a] = logPoints(v[SPAWN_POINTS + a]);
        return new Action(after.score() - before.score(), v, guaranteedTerminal);
    }

    /** Shared by both estimators. Only deterministic facts are cached, never learned predictions. */
    static final class Cache {
        private record Key(byte[] cells) {
            @Override public int hashCode() { return Arrays.hashCode(cells); }
            @Override public boolean equals(Object other) { return other instanceof Key k && Arrays.equals(cells, k.cells); }
        }
        private final Map<Key, Action[]> boards = new LinkedHashMap<>(8192, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Key, Action[]> entry) { return size() > 8192; }
        };
        Action[] get(byte[] cells) {
            Key key = new Key(cells);
            Action[] actions = boards.get(key);
            if (actions == null) { actions = new Action[4]; boards.put(new Key(cells.clone()), actions); }
            return actions;
        }
        Action get(byte[] cells, int action) {
            Action[] actions = get(cells);
            if (actions[action] == null) actions[action] = extract(Board.fromCells(cells), Direction.at(action));
            return actions[action];
        }
    }
}
