package ui;

import game.*;
import learning.BoardFacts;
import training.LearningInsights;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.List;
import java.util.Locale;

/** Read-only milestone comparisons on identical diagnostic boards. */
public final class InsightsPanel extends JPanel {
    private List<LearningInsights.Snapshot> snapshots = List.of();
    private final JComboBox<LearningInsights.Example> examples = new JComboBox<>(LearningInsights.EXAMPLES.toArray(LearningInsights.Example[]::new));
    private final JComboBox<LearningInsights.Snapshot> milestones = new JComboBox<>();
    private final JComboBox<Direction> alternative = new JComboBox<>();
    private final JComboBox<String> chartMode = new JComboBox<>(new String[]{"Move advantages", "Remaining score estimates"});
    private final BoardView board = new BoardView(LearningInsights.EXAMPLES.get(0).board());
    private final JLabel verdict = Theme.label("Train an interpretable model to record explanation milestones.", 13, Theme.INK);
    private final DefaultTableModel rows = new DefaultTableModel(new String[]{"Learned reason group", "Selected contribution", "Compared contribution", "Advantage"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    private final Curve curve = new Curve();
    private boolean changing;
    public InsightsPanel() {
        setLayout(new BorderLayout(12, 10)); setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        controls.add(new JLabel("Example")); controls.add(examples); controls.add(milestones);
        controls.add(new JLabel("Compare with")); controls.add(alternative); controls.add(chartMode); add(controls, BorderLayout.NORTH);
        JPanel left = new JPanel(new BorderLayout(0, 8)); left.setPreferredSize(new Dimension(255, 300)); left.add(board);
        JTextArea note = ExplanationPanel.textArea(); note.setBackground(Theme.BACKGROUND);
        note.setText("The same board at every milestone. These boards never provide training rewards. The graph shows changing predictions, not measured playing strength. For relational models, neighbour and movement groups include per-tile changes and border context.");
        note.setRows(7); left.add(note, BorderLayout.SOUTH); add(left, BorderLayout.WEST);
        JPanel right = new JPanel(new BorderLayout(0, 8)); curve.setPreferredSize(new Dimension(640, 200)); right.add(curve, BorderLayout.NORTH);
        JTable table = new JTable(rows); table.setRowHeight(23); table.setFillsViewportHeight(true); table.setGridColor(Theme.GRID);
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        JScrollPane tableScroll = new JScrollPane(table); tableScroll.setColumnHeaderView(table.getTableHeader()); right.add(tableScroll); add(right);
        add(verdict, BorderLayout.SOUTH);
        examples.addActionListener(e -> select()); milestones.addActionListener(e -> select());
        alternative.addActionListener(e -> showComparison());
        chartMode.addActionListener(e -> curve.repaint());
    }
    public void setData(List<LearningInsights.Snapshot> data) {
        if (!data.isEmpty() && data.size() == snapshots.size() && data.get(data.size() - 1) == snapshots.get(snapshots.size() - 1)) return;
        int previous = milestones.getSelectedIndex(); boolean latest = previous < 0 || previous == milestones.getItemCount() - 1;
        snapshots = List.copyOf(data); changing = true; milestones.removeAllItems();
        for (var snapshot : snapshots) milestones.addItem(snapshot);
        if (!snapshots.isEmpty()) milestones.setSelectedIndex(latest ? snapshots.size() - 1 : Math.min(previous, snapshots.size() - 1));
        changing = false; select();
    }
    private void select() {
        if (changing) return;
        board.setBoard(LearningInsights.EXAMPLES.get(examples.getSelectedIndex()).board());
        changing = true; alternative.removeAllItems();
        var snapshot = (LearningInsights.Snapshot) milestones.getSelectedItem();
        if (snapshot != null) {
            var probe = snapshot.probes().get(examples.getSelectedIndex()); int runner = -1;
            for (int a = 0; a < 4; a++) if (a != probe.selected() && Double.isFinite(probe.estimates()[a])) {
                alternative.addItem(Direction.at(a));
                if (runner < 0 || probe.estimates()[a] > probe.estimates()[runner]) runner = a;
            }
            if (runner >= 0) alternative.setSelectedItem(Direction.at(runner));
        }
        changing = false; showComparison(); curve.repaint();
    }
    private void showComparison() {
        if (changing) return;
        rows.setRowCount(0);
        curve.repaint();
        var snapshot = (LearningInsights.Snapshot) milestones.getSelectedItem();
        Direction compared = (Direction) alternative.getSelectedItem();
        if (snapshot == null || compared == null) { verdict.setText("No explanation milestones in this checkpoint. New interpretable runs record them during evaluation."); return; }
        var probe = snapshot.probes().get(examples.getSelectedIndex()); int a = probe.selected(), b = compared.ordinal();
        for (var group : BoardFacts.Group.values()) {
            double x = probe.groups()[a][group.ordinal()], y = probe.groups()[b][group.ordinal()];
            rows.addRow(new Object[]{group.label, String.format(Locale.ROOT, "%+,.1f", x), String.format(Locale.ROOT, "%+,.1f", y), String.format(Locale.ROOT, "%+,.1f", x - y)});
        }
        int ties = Integer.bitCount(probe.bestMask());
        verdict.setText(ties > 1 ? String.format(Locale.ROOT,
                "After %,d games: %d moves tied; %s selected randomly. Versus %s: %+.1f points.",
                snapshot.game(), ties, Direction.at(a), compared, probe.estimates()[a] - probe.estimates()[b])
                : String.format(Locale.ROOT, "After %,d games: %s preferred (%,.1f points); %s (%,.1f). Estimated advantage: %+.1f points.",
                snapshot.game(), Direction.at(a), probe.estimates()[a], compared, probe.estimates()[b], probe.estimates()[a] - probe.estimates()[b]));
        verdict.setToolTipText("Highest estimates: " + BoardFacts.directions(probe.bestMask()));
    }
    private final class Curve extends JPanel {
        private final Color[] colors = {Theme.TEAL, Theme.ORANGE, new Color(0x8666ad), new Color(0x618d48)};
        Curve() { setBackground(Color.WHITE); }
        private double value(LearningInsights.Probe probe, int action) {
            Direction compared = (Direction) alternative.getSelectedItem();
            return probe.estimates()[action] - (chartMode.getSelectedIndex() == 0 && compared != null ? probe.estimates()[compared.ordinal()] : 0);
        }
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics); Graphics2D g = (Graphics2D) graphics.create(); Theme.quality(g);
            int left = 62, right = getWidth() - 18, top = 32, bottom = getHeight() - 36;
            g.setFont(Theme.BODY.deriveFont(11f));
            for (int a = 0; a < 4; a++) { g.setColor(colors[a]); g.drawString(Direction.at(a).toString(), left + a * 100, 17); }
            if (snapshots.isEmpty() || right <= left || bottom <= top) { g.dispose(); return; }
            int p = examples.getSelectedIndex(), maxGame = Math.max(1, snapshots.get(snapshots.size() - 1).game());
            double low = 0, high = 100;
            for (var snapshot : snapshots) for (int a = 0; a < 4; a++) {
                double value = value(snapshot.probes().get(p), a);
                if (Double.isFinite(value)) { low = Math.min(low, value); high = Math.max(high, value); }
            }
            high = Math.ceil(high / 100) * 100; low = Math.floor(low / 100) * 100;
            for (int tick = 0; tick <= 4; tick++) {
                int y = bottom - (bottom - top) * tick / 4;
                g.setColor(Theme.GRID); g.drawLine(left, y, right, y); g.setColor(Theme.MUTED);
                g.drawString(String.format(Locale.ROOT, "%,.0f", low + (high - low) * tick / 4), 3, y + 4);
                g.drawString(String.valueOf(maxGame * tick / 4), left + (right - left) * tick / 4 - 5, bottom + 17);
            }
            g.drawString(chartMode.getSelectedIndex() == 0 ? "Training games - estimated advantage over " + alternative.getSelectedItem() + " (points)"
                    : "Training games - predicted remaining score on this fixed board", left, bottom + 32);
            var selected = (LearningInsights.Snapshot) milestones.getSelectedItem();
            if (selected != null) { int x = left + (int) ((right - left) * (double) selected.game() / maxGame); g.setColor(Theme.GRID); g.drawLine(x, top, x, bottom); }
            g.setStroke(new BasicStroke(2));
            for (int a = 0; a < 4; a++) {
                Path2D path = new Path2D.Double(); boolean started = false; g.setColor(colors[a]);
                for (var snapshot : snapshots) {
                    double value = value(snapshot.probes().get(p), a); if (!Double.isFinite(value)) continue;
                    int x = left + (int) ((right - left) * (double) snapshot.game() / maxGame);
                    int y = bottom - (int) ((bottom - top) * (value - low) / (high - low));
                    if (started) path.lineTo(x, y); else { path.moveTo(x, y); started = true; }
                    g.fillOval(x - 2, y - 2, 4, 4);
                }
                g.draw(path);
            }
            g.dispose();
        }
    }
}
