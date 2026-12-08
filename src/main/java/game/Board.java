package game;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

/** Immutable 4x4 board. Cells are exponents: 0 = empty, 1 = 2, 2 = 4, ... */
public final class Board {
    public static final double TWO_PROBABILITY = 0.9;
    public record TileMotion(int from, int to, long value, boolean merged) {}
    public record MoveOutcome(Board board, List<TileMotion> tiles) {}
    public record SpawnOutcome(Board board, double probability) {}
    private final byte[] cells;
    private final long score;
    private final int moves;

    private Board(byte[] cells, long score, int moves) {
        this.cells = cells;
        this.score = score;
        this.moves = moves;
    }

    public static Board start(RandomSource random) {
        return new Board(new byte[16], 0, 0).spawn(random).spawn(random);
    }

    public static Board of(long... values) {
        if (values.length != 16) throw new IllegalArgumentException("A board has 16 cells");
        byte[] cells = new byte[16];
        for (int i = 0; i < 16; i++) {
            long value = values[i];
            if (value < 0 || value == 1 || (value != 0 && (value & (value - 1)) != 0))
                throw new IllegalArgumentException("Tiles must be zero or powers of two starting at 2");
            cells[i] = (byte) (value == 0 ? 0 : Long.numberOfTrailingZeros(value));
        }
        return new Board(cells, 0, 0);
    }

    public byte[] cells() { return cells.clone(); }
    public static Board fromCells(byte[] cells) {
        if (cells.length != 16) throw new IllegalArgumentException("Expected 16 cells");
        for (byte cell : cells) if (cell < 0 || cell > 62) throw new IllegalArgumentException("Invalid tile exponent");
        return new Board(cells.clone(), 0, 0);
    }
    public long score() { return score; }
    public int moves() { return moves; }
    public long tile(int row, int col) { return value(cells[row * 4 + col]); }
    public long maxTile() {
        byte max = 0;
        for (byte cell : cells) max = (byte) Math.max(max, cell);
        return value(max);
    }
    private static long value(byte exponent) { return exponent == 0 ? 0 : 1L << exponent; }

    /** Movement alone, without random spawning. */
    public Board slide(Direction direction) {
        return slide(direction, null);
    }
    public MoveOutcome analyze(Direction direction) {
        List<TileMotion> tiles = new ArrayList<>();
        return new MoveOutcome(slide(direction, tiles), List.copyOf(tiles));
    }
    private Board slide(Direction direction, List<TileMotion> tiles) {
        byte[] next = new byte[16];
        long gain = 0;
        for (int line = 0; line < 4; line++) {
            byte[] packed = new byte[4];
            int[] origins = tiles == null ? null : new int[4];
            int length = 0;
            for (int offset = 0; offset < 4; offset++) {
                byte cell = cells[index(direction, line, offset)];
                if (cell != 0) {
                    if (origins != null) origins[length] = index(direction, line, offset);
                    packed[length++] = cell;
                }
            }
            int destination = 0;
            for (int i = 0; i < length; i++) {
                byte exponent = packed[i];
                int dest = index(direction, line, destination);
                boolean merges = i + 1 < length && packed[i + 1] == exponent;
                if (tiles != null) {
                    tiles.add(new TileMotion(origins[i], dest, value(exponent), merges));
                    if (merges) tiles.add(new TileMotion(origins[i + 1], dest, value(exponent), true));
                }
                if (i + 1 < length && packed[i + 1] == exponent) {
                    if (exponent >= 62) throw new ArithmeticException("Tile exceeds supported long range");
                    exponent++;
                    gain = Math.addExact(gain, value(exponent));
                    i++;
                }
                next[index(direction, line, destination++)] = exponent;
            }
        }
        if (Arrays.equals(cells, next)) return this;
        return new Board(next, Math.addExact(score, gain), moves + 1);
    }

    private static int index(Direction direction, int line, int offset) {
        return switch (direction) {
            case LEFT -> line * 4 + offset;
            case RIGHT -> line * 4 + (3 - offset);
            case UP -> offset * 4 + line;
            case DOWN -> (3 - offset) * 4 + line;
        };
    }

    public Board step(Direction direction, RandomSource random) {
        Board moved = slide(direction);
        return moved == this ? this : moved.spawn(random);
    }

    private Board spawn(RandomSource random) {
        int empty = 0;
        for (byte cell : cells) if (cell == 0) empty++;
        if (empty == 0) return this;
        int chosen = random.nextInt(empty);
        byte[] next = cells.clone();
        for (int i = 0; i < 16; i++) {
            if (next[i] == 0 && chosen-- == 0) {
                next[i] = (byte) (random.nextDouble() < TWO_PROBABILITY ? 1 : 2);
                break;
            }
        }
        return new Board(next, score, moves);
    }

    /** Exact next-tile distribution. Does not consume randomness or reveal a future RNG value. */
    public List<SpawnOutcome> spawnOutcomes() {
        int empty = 0;
        for (byte cell : cells) if (cell == 0) empty++;
        if (empty == 0) return List.of(new SpawnOutcome(this, 1));
        List<SpawnOutcome> outcomes = new ArrayList<>(empty * 2);
        for (int i = 0; i < 16; i++) if (cells[i] == 0) {
            for (byte exponent = 1; exponent <= 2; exponent++) {
                byte[] next = cells.clone(); next[i] = exponent;
                outcomes.add(new SpawnOutcome(new Board(next, score, moves),
                        (exponent == 1 ? TWO_PROBABILITY : 1 - TWO_PROBABILITY) / empty));
            }
        }
        return List.copyOf(outcomes);
    }

    public int legalMask() {
        int mask = 0;
        for (Direction direction : Direction.values())
            if (slide(direction) != this) mask |= 1 << direction.ordinal();
        return mask;
    }
    public boolean gameOver() { return legalMask() == 0; }
}
