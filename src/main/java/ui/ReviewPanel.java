package ui;

import game.Board;
import game.Direction;
import training.OutcomeReview;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

/** Historical review measurements; displaying them never invokes the learner. */
public final class ReviewPanel extends JPanel {
    private final JComboBox<OutcomeReview.Summary> games = new JComboBox<>();
    private final JTextArea summary = text(), explanation = text();
    private final BoardView board = new BoardView(Board.of(new long[16]));
    private final DefaultTableModel rows = new DefaultTableModel(new String[]{
            "Move", "Direction", "Exploration", "Predicted then", "Actual remaining", "Before training", "After training", "Change"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable table = new JTable(rows);
    private final JLabel learningStatus = Theme.label("", 11, Theme.MUTED);
    private boolean updating;

    public ReviewPanel() {
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel content = new ReviewContent();
        content.setLayout(new BorderLayout(12, 12));
        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.add(Theme.label("What changed after the completed game?", 18, Theme.INK), BorderLayout.NORTH);
        games.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                String label = value instanceof OutcomeReview.Summary s ? String.format("Game %,d   |   Score %,d", s.game(), s.score()) : "No reviewed games yet";
                return super.getListCellRendererComponent(list, label, index, selected, focus);
            }
        });
        top.add(games); top.add(summary, BorderLayout.SOUTH); content.add(top, BorderLayout.NORTH);
        table.setRowHeight(24); table.setFillsViewportHeight(true); table.setShowVerticalLines(false);
        String[] tips = {"Position in the completed game", "Move that was played", "Random exploration branch (can choose a preferred move)",
                "Estimate recorded just before this move was played", "Final score minus the score before this move",
                "Estimate immediately before mixed replay at the game boundary", "Estimate after the mixed replay updates",
                "Measured change in the estimate; shared weights can affect several moves together"};
        table.getTableHeader().addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                int column = table.columnAtPoint(e.getPoint());
                if (column >= 0) table.getTableHeader().setToolTipText(tips[table.convertColumnIndexToModel(column)]);
            }
        });
        JPanel examples = new JPanel(new BorderLayout(8, 8));
        examples.add(Theme.label("Example moves: the three lowest and three highest outcome errors", 12, Theme.MUTED), BorderLayout.NORTH);
        JScrollPane moveScroll = new JScrollPane(table);
        moveScroll.setColumnHeaderView(table.getTableHeader());
        examples.add(moveScroll);
        JPanel selected = new JPanel(new BorderLayout(12, 0)); board.setPreferredSize(new Dimension(140, 140));
        JScrollPane narrative = new JScrollPane(explanation); narrative.setBorder(BorderFactory.createEmptyBorder());
        narrative.setPreferredSize(new Dimension(600, 140)); narrative.getViewport().setOpaque(false); narrative.setOpaque(false);
        selected.add(board, BorderLayout.WEST); selected.add(narrative); examples.add(selected, BorderLayout.SOUTH);
        content.add(examples);
        JScrollPane scroll = new JScrollPane(content); scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(22); add(scroll);
        JPanel footer = new JPanel(new GridLayout(2, 1, 0, 4));
        footer.add(learningStatus);
        footer.add(Theme.label("Examples compare predictions with outcomes. Learning batches mix evidence from many games, so these rows are not causal verdicts.", 11, Theme.MUTED));
        add(footer, BorderLayout.SOUTH);
        games.addActionListener(e -> { if (!updating) showGame(); });
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showMove(); });
        setData(List.of(), true);
    }
    private static final class ReviewContent extends JPanel implements Scrollable {
        @Override public Dimension getPreferredSize() { return new Dimension(900, 475); }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return getParent() != null && getParent().getHeight() > 475; }
        @Override public int getScrollableUnitIncrement(Rectangle r, int orientation, int direction) { return 22; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int orientation, int direction) { return Math.max(22, r.height - 22); }
    }
    public void setLearningStatus(String status) {
        learningStatus.setText(status.length() > 170 ? status.substring(0, 165) + "... See Exploration & replay." : status);
        learningStatus.setToolTipText(status);
    }
    private static JTextArea text() {
        JTextArea area = new JTextArea(); area.setEditable(false); area.setOpaque(false);
        area.setLineWrap(true); area.setWrapStyleWord(true); area.setFont(Theme.label("", 13, Theme.INK).getFont());
        return area;
    }
    public void setData(List<OutcomeReview.Summary> history, boolean enabled) {
        OutcomeReview.Summary selected = (OutcomeReview.Summary) games.getSelectedItem();
        boolean followLatest = selected == null || games.getSelectedIndex() == 0;
        updating = true; games.removeAllItems();
        // All summaries remain in the checkpoint/CSV; bound the interactive dropdown for long runs.
        for (int i = history.size() - 1; i >= Math.max(0, history.size() - 1000); i--) games.addItem(history.get(i));
        if (!followLatest && selected != null) {
            for (int i = 0; i < games.getItemCount(); i++) if (games.getItemAt(i).game() == selected.game()) games.setSelectedIndex(i);
        }
        updating = false;
        if (history.isEmpty()) {
            summary.setText(enabled ? "Completed games will record prediction-versus-outcome examples here."
                    : "This checkpoint does not contain completed-game review records. Use 'Fork and record reviews...' to keep them in a separate run.");
            rows.setRowCount(0); explanation.setText(""); board.setBoard(Board.of(new long[16]));
        } else showGame();
    }
    private void showGame() {
        var game = (OutcomeReview.Summary) games.getSelectedItem(); if (game == null) return;
        String comparison = game.baselineCount() == 0 ? "No earlier games for comparison."
                : String.format("Previous %d games averaged %,.0f. This game: %,+.0f points relative to that average.", game.baselineCount(), game.baseline(), game.deviation());
        summary.setText(comparison + String.format("\nScore deviation index: %.2f / 5 (context, not a move reward).   %,d moves recorded; %,d exploratory.   %,d mixed replay updates.%s",
                game.priority(), game.moves(), game.exploratory(), game.updates(), game.replayedGame() == 0 ? "" : " Extra replay: game " + game.replayedGame() + "."));
        rows.setRowCount(0);
        for (var m : game.highlights()) rows.addRow(new Object[]{m.number(), Direction.at(m.step().action()), m.step().exploratory() ? "Yes" : "No",
                number(m.step().prediction()), number(m.remaining()), number(m.before()), number(m.after()), String.format("%+,.2f", m.change())});
        if (rows.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
    }
    private static String number(double value) { return String.format("%,.1f", value); }
    private void showMove() {
        var game = (OutcomeReview.Summary) games.getSelectedItem(); int row = table.getSelectedRow();
        if (game == null || row < 0 || row >= game.highlights().size()) return;
        var m = game.highlights().get(table.convertRowIndexToModel(row)); board.setBoard(m.step().board());
        explanation.setText(String.format("Move %d: %s from the board shown.\n\nAt the time, the model predicted %,.1f additional points. The rest of this game earned %,d points, including this move.\n\nBefore game-boundary training, its estimate was %,.1f. The eventual outcome was %,+.1f points relative to that expectation. Mixed replay changed its estimate by %,+.2f, to %,.1f.\n\nLater decisions and random tiles also contributed to this outcome.",
                m.number(), Direction.at(m.step().action()), m.step().prediction(), m.remaining(), m.before(), m.error(), m.change(), m.after()));
        if (m.error() * m.change() < 0) explanation.append("\n\nThis move supplied " + (m.error() < 0 ? "downward" : "upward")
                + " feedback, but other reviewed moves shifted shared board patterns in the opposite direction.");
        explanation.setCaretPosition(0);
    }
}
