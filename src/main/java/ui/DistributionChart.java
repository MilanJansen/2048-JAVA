package ui;

import training.TrainingState;
import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.TreeMap;

final class DistributionChart extends JPanel {
    private List<TrainingState.GameResult> games = List.of();
    private boolean scores = true;
    DistributionChart() { setBackground(Color.WHITE); setPreferredSize(new Dimension(280, 180)); }
    void setGames(List<TrainingState.GameResult> games) { this.games = List.copyOf(games); repaint(); }
    void setScores(boolean scores) { this.scores = scores; repaint(); }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create(); Theme.quality(g); g.setFont(Theme.BODY.deriveFont(11f));
        TreeMap<Long, Integer> counts = new TreeMap<>();
        long width = Math.max(100, (long) Math.ceil((games.stream().mapToLong(TrainingState.GameResult::score).max().orElse(0) + 1) / 800.0) * 100);
        for (var game : games) counts.merge(scores ? game.score() / width * width : game.maxTile(), 1, Integer::sum);
        if (counts.isEmpty()) { g.setColor(Theme.MUTED); g.drawString("Completed games will appear here.", 8, 50); g.dispose(); return; }
        int max = counts.values().stream().mapToInt(Integer::intValue).max().orElse(1);
        int height = Math.min(28, (getHeight() - 8) / counts.size()), row = 0;
        for (var entry : counts.entrySet()) {
            int y = row++ * height + 5;
            g.setColor(Theme.MUTED); g.drawString(scores ? entry.getKey() + "-" + (entry.getKey() + width - 1) : String.valueOf(entry.getKey()), 0, y + 13);
            int left = scores ? 88 : 50;
            int barWidth = Math.max(1, (getWidth() - left - 45) * entry.getValue() / max);
            g.setColor(Theme.TEAL); g.fillRoundRect(left, y, barWidth, Math.max(3, height - 7), 5, 5);
            g.setColor(Theme.MUTED); g.drawString(String.valueOf(entry.getValue()), left + 8 + barWidth, y + 13);
        }
        g.dispose();
    }
}
