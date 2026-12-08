package ui;

import game.*;
import learning.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.Locale;

/** Explanations for the currently visible, upcoming decision. Simulation never trains. */
public final class ExplanationPanel extends JPanel {
    private final JComboBox<Direction> chosen = new JComboBox<>(), alternative = new JComboBox<>();
    private final JCheckBox unchanged = new JCheckBox("Include unchanged facts");
    private final JCheckBox previews = new JCheckBox("Result previews", true);
    private final JTextArea narrative = textArea();
    private final JTextArea note = textArea();
    private final JLabel estimates = Theme.label("", 13, Theme.TEAL), sum = Theme.label("", 12, Theme.INK);
    private final JLabel firstTitle = new JLabel(), secondTitle = new JLabel();
    private final BoardView firstBoard = new BoardView(Board.of(new long[16])), secondBoard = new BoardView(Board.of(new long[16]));
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Reason / board fact", "Chosen", "Compared", "Advantage"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
    };
    private Board board;
    private Learner learner;
    private int selectedAction;
    private boolean changing;

    public ExplanationPanel() {
        setLayout(new BorderLayout(0, 8)); setBackground(Color.WHITE);
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12)); setMinimumSize(new Dimension(480, 350));
        JPanel top = new JPanel(new BorderLayout(0, 6)); top.setBackground(Color.WHITE);
        JPanel heading = new JPanel(new GridLayout(0, 1, 0, 4)); heading.setBackground(Color.WHITE);
        heading.add(Theme.label("Why this move?", 19, Theme.INK));
        JPanel choices = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0)); choices.setBackground(Color.WHITE);
        choices.add(new JLabel("Evaluate")); choices.add(chosen); choices.add(new JLabel("versus")); choices.add(alternative);
        unchanged.setBackground(Color.WHITE); choices.add(unchanged);
        previews.setBackground(Color.WHITE); choices.add(previews); heading.add(choices); heading.add(estimates);
        top.add(heading, BorderLayout.NORTH);
        JScrollPane narrativeScroll = new JScrollPane(narrative); narrativeScroll.setBorder(BorderFactory.createEmptyBorder());
        narrativeScroll.setPreferredSize(new Dimension(400, 110)); top.add(narrativeScroll);
        JPanel outcomes = new JPanel(new GridLayout(1, 2, 10, 0)); outcomes.setBackground(Color.WHITE);
        outcomes.add(outcome(firstTitle, firstBoard)); outcomes.add(outcome(secondTitle, secondBoard));
        outcomes.setPreferredSize(new Dimension(400, 125)); top.add(outcomes, BorderLayout.SOUTH);
        previews.addActionListener(e -> { outcomes.setVisible(previews.isSelected()); revalidate(); repaint(); });
        add(top, BorderLayout.NORTH);
        JTable table = new JTable(model) {
            @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                int row = rowAtPoint(e.getPoint()), column = columnAtPoint(e.getPoint());
                return row < 0 || column < 0 ? null : String.valueOf(getValueAt(row, column));
            }
        };
        table.setRowHeight(23); table.setFillsViewportHeight(true); table.setGridColor(Theme.GRID);
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(110);
        table.getColumnModel().getColumn(3).setPreferredWidth(80);
        JScrollPane tableScroll = new JScrollPane(table); tableScroll.setColumnHeaderView(table.getTableHeader()); add(tableScroll);
        JTextArea selectedReason = textArea(); selectedReason.setRows(3);
        selectedReason.setText("Select a reason to read its complete board observations.");
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            selectedReason.setText(row < 0 ? "Select a reason to read its complete board observations."
                    : model.getValueAt(row, 0) + "\n" + chosen.getSelectedItem() + ": " + model.getValueAt(row, 1)
                    + "\n" + alternative.getSelectedItem() + ": " + model.getValueAt(row, 2)
                    + "\nLearned advantage: " + model.getValueAt(row, 3) + " points");
            selectedReason.setCaretPosition(0);
        });
        JPanel footer = new JPanel(new BorderLayout(0, 5)); footer.setBackground(Color.WHITE); footer.add(sum, BorderLayout.NORTH);
        footer.add(new JScrollPane(selectedReason), BorderLayout.CENTER);
        note.setText("Previews are before the new tile. Contributions explain learned estimates; they are not proven rules or confidence levels.");
        note.setRows(3); footer.add(note, BorderLayout.SOUTH); add(footer, BorderLayout.SOUTH);
        chosen.addActionListener(e -> refresh()); alternative.addActionListener(e -> refresh()); unchanged.addActionListener(e -> refresh());
    }
    static JTextArea textArea() {
        JTextArea area = new JTextArea(); area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true);
        area.setFont(Theme.BODY.deriveFont(12f)); area.setForeground(Theme.INK); area.setBackground(Color.WHITE); return area;
    }
    private static JPanel outcome(JLabel label, BoardView board) {
        JPanel panel = new JPanel(new BorderLayout()); panel.setBackground(Color.WHITE);
        label.setHorizontalAlignment(SwingConstants.CENTER); label.setFont(Theme.BODY.deriveFont(11f));
        panel.add(label, BorderLayout.NORTH); panel.add(board); return panel;
    }
    public void showDecision(Board board, Learner learner, int selectedAction) {
        this.board = board; this.learner = learner; this.selectedAction = selectedAction; changing = true;
        note.setText(learner != null && learner.onlineLearning()
                ? "V14 values the board right after the slide: named board facts, exact rows, columns and 2x2 blocks, and the preview. Rows add up to the move's value. They are learned estimates, not proven rules or confidence levels."
                : learner != null && learner.relativeLearning()
                ? "Relative models count the current reference once, then add board changes, transition terms and bounded preview differences. V13 separates base and size effects and checks one-spawn slide/merge risks. Observations show up to three changes per family. Imagined slides are not earned rewards."
                : "Previews are before the new tile. Position and neighbour changes follow each original tile through the slide and any merge. Contributions explain learned estimates; they are not proven rules or confidence levels.");
        chosen.removeAllItems(); alternative.removeAllItems();
        for (Direction d : Direction.values()) if ((board.legalMask() & (1 << d.ordinal())) != 0) { chosen.addItem(d); alternative.addItem(d); }
        if (learner != null && !board.gameOver()) {
            int preferred = selectedAction, compared = MoveExplanation.alternative(learner, board, preferred);
            chosen.setSelectedItem(Direction.at(preferred));
            if (compared >= 0) alternative.setSelectedItem(Direction.at(compared));
        }
        changing = false; refresh();
    }
    private void refresh() {
        if (changing || board == null) return;
        model.setRowCount(0); sum.setText(" "); estimates.setText(" ");
        firstBoard.setBoard(board); secondBoard.setBoard(board);
        firstTitle.setText("Current board"); secondTitle.setText("Current board");
        boolean available = learner != null && learner.kind() == Learner.Kind.INTERPRETABLE && !board.gameOver();
        chosen.setEnabled(available); alternative.setEnabled(available); unchanged.setEnabled(available);
        if (board.gameOver()) { narrative.setText("Game over: no direction changes the board."); return; }
        if (learner == null) { narrative.setText("Random baseline: the next move is selected uniformly from legal directions. Its reason is random selection, not a learned preference."); return; }
        if (!available) { narrative.setText("This saved neural model provides move estimates but has no named contribution tables. Start an Interpretable ranking run to inspect reasons grounded in its actual decision calculation."); return; }
        Direction a = (Direction) chosen.getSelectedItem(), b = (Direction) alternative.getSelectedItem();
        if (a == null || b == null || a == b) { narrative.setText("Choose two different legal directions to compare their estimates."); return; }
        var comparison = MoveExplanation.compare(learner, board, a, b);
        int tied = learner.bestMask(board);
        String selection = Integer.bitCount(tied) > 1 ? "Next move " + Direction.at(selectedAction)
                + " was selected randomly among tied highest estimates: " + BoardFacts.directions(tied) + ".\n" : "";
        String changed = "What changes on the board:\n• " + MoveOverviewPanel.describeChanges(board, a).replaceFirst("^Next move ", "")
                + "\n• " + MoveOverviewPanel.describeChanges(board, b).replaceFirst("^Next move ", "") + "\n";
        narrative.setText(selection + changed + comparison.narrative()); narrative.setCaretPosition(0);
        estimates.setText(String.format(Locale.ROOT, "%s: %,.1f  |  %s: %,.1f estimated remaining points", a, comparison.chosenEstimate(), b, comparison.alternativeEstimate()));
        double total = 0;
        for (var reason : comparison.reasons()) {
            total += reason.advantage();
            if (unchanged.isSelected() || Math.abs(reason.advantage()) > 1e-7 || !reason.chosenFact().equals(reason.alternativeFact()))
                model.addRow(new Object[]{reason.name(), reason.chosenFact(), reason.alternativeFact(), String.format(Locale.ROOT, "%+,.2f", reason.advantage())});
        }
        sum.setText(String.format(Locale.ROOT, "All contributions total: %+,.2f points", total));
        firstBoard.setBoard(board.slide(a)); secondBoard.setBoard(board.slide(b));
        firstTitle.setText(a + " - before new tile"); secondTitle.setText(b + " - before new tile");
    }
}
