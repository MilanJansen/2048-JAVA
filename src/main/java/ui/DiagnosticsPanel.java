package ui;

import learning.ExplorationSchedule;
import training.TrainingState;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;
import java.util.Locale;

/** Bounded historical summaries; no model evaluation or training on the Swing thread. */
final class DiagnosticsPanel extends JPanel {
    private final DefaultTableModel rows = new DefaultTableModel(new String[]{"Group", "Games", "Mean score", "Mean moves", "Random selections", "Changed choice"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTextArea details = new JTextArea();
    private final JLabel timing = Theme.label("No completed games", 13, Theme.INK);
    DiagnosticsPanel() {
        setLayout(new BorderLayout(12, 12)); setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));
        JPanel top = new JPanel(new GridLayout(3, 1, 0, 6));
        top.add(Theme.label("Exploration, replay and score accuracy", 18, Theme.INK)); top.add(timing);
        top.add(Theme.label("Most recent 1,000 games. Group averages describe different experiences; they do not prove which moves were good.", 12, Theme.MUTED));
        add(top, BorderLayout.NORTH);
        JTable table = new JTable(rows); table.setRowHeight(28); table.setFillsViewportHeight(true);
        JScrollPane scroll = new JScrollPane(table); scroll.setColumnHeaderView(table.getTableHeader());
        add(scroll, BorderLayout.CENTER);
        details.setEditable(false); details.setLineWrap(true); details.setWrapStyleWord(true);
        details.setFont(Theme.label("", 13, Theme.INK).getFont()); details.setRows(9); details.setOpaque(false);
        add(new JScrollPane(details), BorderLayout.SOUTH);
    }
    void setData(List<TrainingState.GameResult> games, long millis, long moves, String status) {
        rows.setRowCount(0);
        for (var group : ExplorationSchedule.Group.values()) {
            int count = 0; long score = 0, steps = 0, random = 0, changed = 0;
            boolean recorded = true;
            for (int i = Math.max(0, games.size() - 1000); i < games.size(); i++) {
                var game = games.get(i); var report = game.explorationReport();
                if (report.group() != group) continue;
                count++; score += game.score(); steps += game.moves(); random += report.selections(); changed += report.deviations();
                recorded &= report.recorded();
            }
            if (count > 0) rows.addRow(new Object[]{group.label(), count, String.format(Locale.ROOT, "%,.0f", score / (double) count),
                    String.format(Locale.ROOT, "%,.0f", steps / (double) count), !recorded ? "Not recorded" : String.format(Locale.ROOT, "%.2f%% (%d)", random * 100.0 / Math.max(1, steps), random), recorded ? changed : "Not recorded"});
        }
        timing.setText(String.format(Locale.ROOT, "Active training: %.1f min   |   %.3f ms per observed move (includes evaluation and saves)", millis / 60000.0, millis / (double) Math.max(1, moves)));
        details.setText(status.replace(" | ", "\n\n") + "\n\nNONE-game score accuracy compares predictions recorded during play with actual points earned afterward; games are weighted equally. Positive bias means overestimating the score. Replay target errors may instead contain estimated continuation values. Neither measure is a probability of success. Preview observations remain conditional.");
        details.setCaretPosition(0);
    }
}
