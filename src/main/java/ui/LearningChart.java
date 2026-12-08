package ui;

import training.TrainingState;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.List;

public final class LearningChart extends JPanel {
    private List<TrainingState.GameResult> games = List.of();
    private List<TrainingState.Evaluation> evaluations = List.of();
    public LearningChart() {
        setBackground(Color.WHITE); setPreferredSize(new Dimension(800, 260));
        setToolTipText("<html>Each green point is the average score of the most recent 100 training games at that point."
                + "<br>Before game 100, it averages all completed games. The chart shows the whole run.</html>");
    }
    public void setData(List<TrainingState.GameResult> games, List<TrainingState.Evaluation> evaluations) {
        this.games = List.copyOf(games); this.evaluations = List.copyOf(evaluations); repaint();
    }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create(); Theme.quality(g);
        int left = 60, right = getWidth() - 24, top = 38, bottom = getHeight() - 34;
        if (bottom <= top || right <= left) { g.dispose(); return; }
        g.setFont(Theme.BODY.deriveFont(11f));
        legend(g, left, 16, Theme.TEAL, "Training: rolling average (100 games)");
        legend(g, left + 220, 16, Theme.ORANGE, "Frozen model evaluation");
        legend(g, left + 440, 16, Theme.MUTED, "Random baseline");
        if (games.isEmpty() && evaluations.isEmpty()) {
            g.setColor(Theme.MUTED);
            g.drawString("Start a run or open a checkpoint to see measured progress.", left + 70, (top + bottom) / 2);
            g.dispose(); return;
        }
        int total = Math.max(1, games.size());
        double[] rolling = new double[games.size()];
        double sum = 0, peak = 100;
        for (int i = 0; i < games.size(); i++) {
            sum += games.get(i).score();
            if (i >= 100) sum -= games.get(i - 100).score();
            rolling[i] = sum / Math.min(i + 1, 100);
            peak = Math.max(peak, rolling[i]);
        }
        for (var e : evaluations) peak = Math.max(peak, Math.max(e.mean() + e.margin95(), e.baseline()));
        double ceiling = Math.ceil(peak / 500) * 500;
        for (int tick = 0; tick <= 4; tick++) {
            int y = bottom - (bottom - top) * tick / 4;
            g.setColor(Theme.GRID); g.drawLine(left, y, right, y);
            g.setColor(Theme.MUTED); g.drawString(String.format("%,.0f", ceiling * tick / 4), 5, y + 4);
            int x = left + (right - left) * tick / 4;
            g.drawString(String.format("%,d", total * tick / 4), x - 8, bottom + 20);
        }
        g.setColor(Theme.MUTED); g.drawString("Training games", (left + right) / 2 - 35, bottom + 33);
        if (!evaluations.isEmpty()) {
            var first = evaluations.get(0);
            int y = y(first.baseline(), ceiling, top, bottom);
            g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{5, 5}, 0));
            g.drawLine(left, y, right, y);
            Path2D band = new Path2D.Double();
            for (int i = 0; i < evaluations.size(); i++) {
                var e = evaluations.get(i);
                int x = x(e.game(), total, left, right), high = y(e.mean() + e.margin95(), ceiling, top, bottom);
                if (i == 0) band.moveTo(x, high); else band.lineTo(x, high);
            }
            for (int i = evaluations.size() - 1; i >= 0; i--) {
                var e = evaluations.get(i);
                band.lineTo(x(e.game(), total, left, right), y(Math.max(0, e.mean() - e.margin95()), ceiling, top, bottom));
            }
            band.closePath(); g.setColor(new Color(215, 131, 70, 35)); g.fill(band);
        }
        g.setStroke(new BasicStroke(2.4f)); g.setColor(Theme.TEAL);
        Path2D line = new Path2D.Double();
        int stride = Math.max(1, games.size() / Math.max(1, right - left));
        for (int i = 0; i < rolling.length; i += stride) {
            int x = x(i + 1, total, left, right), y = y(rolling[i], ceiling, top, bottom);
            if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
        }
        g.draw(line);
        g.setColor(Theme.ORANGE); line.reset();
        for (int i = 0; i < evaluations.size(); i++) {
            var e = evaluations.get(i);
            int x = x(e.game(), total, left, right), y = y(e.mean(), ceiling, top, bottom);
            if (i == 0) line.moveTo(x, y); else line.lineTo(x, y);
            g.fillOval(x - 3, y - 3, 6, 6);
        }
        g.draw(line); g.dispose();
    }
    private static int x(int value, int max, int left, int right) { return left + (int) ((right - left) * (double) value / max); }
    private static int y(double value, double max, int top, int bottom) { return bottom - (int) ((bottom - top) * value / max); }
    private static void legend(Graphics2D g, int x, int y, Color color, String text) {
        g.setColor(color); g.fillRoundRect(x, y - 7, 15, 4, 4, 4); g.drawString(text, x + 21, y);
    }
}
