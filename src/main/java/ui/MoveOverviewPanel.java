package ui;

import game.*;
import learning.Learner;
import javax.swing.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/** How good each direction is on the visible board, what the next move changes, and a running tally for the game. */
public final class MoveOverviewPanel extends JPanel {
    /** Gap to the best estimate, relative to it, below which two moves are treated as about equal / slightly worse. */
    static final double EQUAL = .01, SLIGHT = .05;
    private final double[] values = new double[4];
    private int legal, chosen = -1;
    private boolean learned;
    private final JTextArea changes = ExplanationPanel.textArea(), tally = ExplanationPanel.textArea();
    private final Bars bars = new Bars();
    private int forced, clear, slight, close, counted;

    public MoveOverviewPanel() {
        setLayout(new BorderLayout(0, 6)); setBackground(Color.WHITE);
        JLabel title = Theme.label("How good is each move?", 14, Theme.INK); title.setFont(title.getFont().deriveFont(Font.BOLD));
        add(title, BorderLayout.NORTH);
        bars.setPreferredSize(new Dimension(320, 120)); add(bars);
        JPanel text = new JPanel(new GridLayout(2, 1, 0, 4)); text.setBackground(Color.WHITE);
        changes.setRows(2); tally.setRows(2); tally.setForeground(Theme.MUTED);
        text.add(changes); text.add(tally); add(text, BorderLayout.SOUTH);
    }

    /** A copy of the game tally, so the Workbench can step back. */
    public record Tally(int forced, int clear, int slight, int close, int counted) {}
    public Tally tally() { return new Tally(forced, clear, slight, close, counted); }
    public void restore(Tally t) {
        forced = t.forced(); clear = t.clear(); slight = t.slight(); close = t.close(); counted = t.counted();
    }
    /** Clears the game tally (new game, new model). */
    public void resetGame() { forced = clear = slight = close = counted = 0; }

    /** Records how clear the decision was for a move that is about to be played. */
    public void recordDecision(Board board, Learner learner, int action) {
        int mask = board.legalMask(); if (mask == 0 || learner == null) return;
        counted++;
        if (Integer.bitCount(mask) == 1) { forced++; return; }
        double[] v = learner.predictions(board); double best = v[action], second = Double.NEGATIVE_INFINITY;
        for (int a = 0; a < 4; a++) if (a != action && (mask & (1 << a)) != 0) second = Math.max(second, v[a]);
        double gap = relativeGap(best, second);
        if (gap < EQUAL) close++; else if (gap < SLIGHT) slight++; else clear++;
    }

    static double relativeGap(double best, double other) { return (best - other) / Math.max(1, Math.abs(best)); }

    static String verdict(double best, double value) {
        if (value == best) return "best";
        double gap = relativeGap(best, value);
        return gap < EQUAL ? "about equal" : gap < SLIGHT ? "slightly worse" : "clearly worse";
    }

    public void show(Board board, Learner learner, int next) {
        legal = board.legalMask(); chosen = next; learned = learner != null;
        Arrays.fill(values, 0);
        if (learner != null && legal != 0) System.arraycopy(learner.predictions(board), 0, values, 0, 4);
        changes.setText(next < 0 ? "Game over: no direction changes the board." : describeChanges(board, Direction.at(next)));
        tally.setText(counted == 0 ? "This game: no learned decisions yet." : String.format(Locale.ROOT,
                "This game: %d moves — %d clear choices, %d slightly better, %d close calls (within 1%%), %d forced (only one legal move).",
                counted, clear, slight, close, forced));
        bars.repaint();
    }

    /** Facts from the game engine: merges, empty cells and the largest tile. No model values involved. */
    static String describeChanges(Board board, Direction direction) {
        var outcome = board.analyze(direction); Board after = outcome.board();
        Map<Long, Integer> merges = new TreeMap<>(Comparator.reverseOrder());
        for (var motion : outcome.tiles()) if (motion.merged()) merges.merge(motion.value(), 1, Integer::sum);
        StringJoiner merged = new StringJoiner(", ");
        // Each merge appears twice in the motions (both source tiles), and value is the source tile value.
        merges.forEach((value, count) -> merged.add((count / 2 > 1 ? count / 2 + "× " : "") + value + "+" + value + " → " + value * 2));
        int emptyBefore = empty(board), emptyAfter = empty(after);
        long max = board.maxTile();
        boolean cornerBefore = inCorner(board, max), cornerAfter = inCorner(after, after.maxTile());
        return String.format(Locale.ROOT, "Next move %s: %s; empty cells %d → %d before the new tile; largest tile %s.",
                direction, merged.length() == 0 ? "no merges" : "merges " + merged, emptyBefore, emptyAfter,
                cornerBefore && cornerAfter ? "stays in a corner" : !cornerBefore && cornerAfter ? "moves into a corner"
                        : cornerBefore ? "leaves its corner" : "is not in a corner");
    }
    private static int empty(Board b) { int n = 0; for (byte c : b.cells()) if (c == 0) n++; return n; }
    private static boolean inCorner(Board b, long max) {
        return b.tile(0, 0) == max || b.tile(0, 3) == max || b.tile(3, 0) == max || b.tile(3, 3) == max;
    }

    private final class Bars extends JComponent {
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Integer[] order = {0, 1, 2, 3};
            Arrays.sort(order, (x, y) -> {
                boolean lx = (legal & (1 << x)) != 0, ly = (legal & (1 << y)) != 0;
                if (lx != ly) return lx ? -1 : 1;
                return Double.compare(values[y], values[x]);
            });
            double best = Double.NEGATIVE_INFINITY, low = Double.POSITIVE_INFINITY;
            for (int a = 0; a < 4; a++) if ((legal & (1 << a)) != 0) { best = Math.max(best, values[a]); low = Math.min(low, values[a]); }
            double floor = Math.min(0, low);
            int w = getWidth(), rowH = Math.max(20, getHeight() / 4), labelW = 58, textW = 200, barW = Math.max(40, w - labelW - textW - 10);
            g.setFont(Theme.BODY.deriveFont(12f));
            for (int i = 0; i < 4; i++) {
                int a = order[i], y = i * rowH; boolean ok = (legal & (1 << a)) != 0;
                g.setColor(a == chosen ? Theme.TEAL : Theme.INK);
                g.drawString(Direction.at(a).toString(), 0, y + rowH / 2 + 5);
                if (!ok) { g.setColor(Theme.MUTED); g.drawString("unavailable", labelW, y + rowH / 2 + 5); continue; }
                if (!learned) { g.setColor(Theme.MUTED); g.drawString("random choice", labelW, y + rowH / 2 + 5); continue; }
                double fraction = best == floor ? 1 : (values[a] - floor) / (best - floor);
                int len = (int) Math.round(Math.max(2, fraction * barW));
                g.setColor(a == chosen ? Theme.TEAL : new Color(0xB8C4C8));
                g.fillRoundRect(labelW, y + 4, len, rowH - 8, 6, 6);
                g.setColor(a == chosen ? Theme.TEAL : Theme.INK);
                String gap = values[a] == best ? "" : String.format(Locale.ROOT, " (%,.0f)", values[a] - best);
                g.drawString(String.format(Locale.ROOT, "%,.0f%s", values[a], gap), labelW + barW + 8, y + rowH / 2 - 1);
                g.setColor(Theme.MUTED); g.drawString(verdict(best, values[a]), labelW + barW + 8, y + rowH / 2 + 12);
            }
            g.dispose();
        }
    }
}
