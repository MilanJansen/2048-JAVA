package ui;

import game.*;
import learning.*;
import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;

/** Explanations for the currently visible, upcoming decision. Simulation never trains. */
public final class ExplanationPanel extends JPanel {
    private final JComboBox<Direction> chosen = new JComboBox<>(), alternative = new JComboBox<>();
    private final JCheckBox unchanged = new JCheckBox("Include unchanged facts");
    private final JCheckBox previews = new JCheckBox("Boards after each move", true);
    private final JTextArea narrative = textArea();
    private final JTextArea note = textArea();
    private final JLabel estimates = Theme.label("", 13, Theme.TEAL), sum = Theme.label("", 12, Theme.INK);
    private final JLabel firstTitle = new JLabel(), secondTitle = new JLabel();
    private final BoardView firstBoard = new BoardView(Board.of(new long[16])), secondBoard = new BoardView(Board.of(new long[16]));
    private final DefaultTableModel model = new DefaultTableModel(new String[]{"Reason / board fact", "Chosen", "Compared", "Advantage"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
        @Override public Class<?> getColumnClass(int col) { return col == 3 ? Double.class : Object.class; }
    };
    /** How reasons are combined into table rows. Group totals add up exactly, like the individual facts. */
    enum Grouping {
        TOPIC("Topic"), TILE("Tile, row or column"), NONE("Each fact");
        final String label; Grouping(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }
    private final JComboBox<Grouping> grouping = new JComboBox<>(Grouping.values());
    private final JComboBox<String> side = new JComboBox<>(new String[]{"Any advantage", "Favours chosen move", "Favours compared move"});
    private final JSpinner minimum = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 1_000_000.0, 0.5));
    private final JTextField find = new JTextField(10);
    private final TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
    /** Members behind each table row (one reason, or every reason of a group). */
    private final List<List<MoveExplanation.Reason>> members = new ArrayList<>();
    private Direction shownChosen, shownCompared;
    private double shownTotal = Double.NaN;
    private Board board;
    private Learner learner;
    private int selectedAction;
    private boolean changing;

    public ExplanationPanel() {
        setLayout(new BorderLayout(0, 8)); setBackground(Color.WHITE);
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12)); setMinimumSize(new Dimension(480, 350));
        JPanel top = new JPanel(new BorderLayout(10, 0)); top.setBackground(Color.WHITE);
        JPanel heading = new JPanel(); heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS)); heading.setBackground(Color.WHITE);
        JLabel title = Theme.label("Why this move?", 19, Theme.INK); title.setAlignmentX(LEFT_ALIGNMENT); heading.add(title);
        JPanel choices = new JPanel(new WrapLayout(FlowLayout.LEFT, 5, 2)); choices.setBackground(Color.WHITE); choices.setAlignmentX(LEFT_ALIGNMENT);
        choices.add(new JLabel("Evaluate")); choices.add(chosen); choices.add(new JLabel("versus")); choices.add(alternative);
        unchanged.setBackground(Color.WHITE); choices.add(unchanged);
        previews.setBackground(Color.WHITE); choices.add(previews); heading.add(choices); estimates.setAlignmentX(LEFT_ALIGNMENT); heading.add(estimates);
        add(heading, BorderLayout.NORTH);
        JScrollPane narrativeScroll = new JScrollPane(narrative); narrativeScroll.setBorder(BorderFactory.createEmptyBorder());
        narrativeScroll.setPreferredSize(new Dimension(300, 130)); top.add(narrativeScroll);
        JPanel outcomes = new JPanel(new GridLayout(1, 2, 10, 0)); outcomes.setBackground(Color.WHITE);
        outcomes.add(outcome(firstTitle, firstBoard)); outcomes.add(outcome(secondTitle, secondBoard));
        outcomes.setPreferredSize(new Dimension(250, 130)); top.add(outcomes, BorderLayout.EAST);
        previews.addActionListener(e -> { outcomes.setVisible(previews.isSelected()); revalidate(); repaint(); });
        JTable table = new JTable(model) {
            @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                int row = rowAtPoint(e.getPoint()), column = columnAtPoint(e.getPoint());
                return row < 0 || column < 0 ? null : String.valueOf(getValueAt(row, column));
            }
        };
        table.setRowSorter(sorter); sorter.setSortsOnUpdates(true);
        table.setDefaultRenderer(Double.class, new DefaultTableCellRenderer() {
            { setHorizontalAlignment(SwingConstants.RIGHT); }
            @Override protected void setValue(Object value) { setText(value instanceof Double d ? String.format(Locale.ROOT, "%+,.2f", d) : String.valueOf(value)); }
        });
        table.setRowHeight(23); table.setFillsViewportHeight(true); table.setGridColor(Theme.GRID);
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setPreferredWidth(110);
        table.getColumnModel().getColumn(2).setPreferredWidth(110);
        table.getColumnModel().getColumn(3).setPreferredWidth(80);
        JScrollPane tableScroll = new JScrollPane(table); tableScroll.setColumnHeaderView(table.getTableHeader());
        JPanel filters = new JPanel(new WrapLayout(FlowLayout.LEFT, 5, 2)); filters.setBackground(Color.WHITE);
        filters.add(new JLabel("Group by")); filters.add(grouping); filters.add(new JLabel("Show")); filters.add(side);
        filters.add(new JLabel("Min. advantage")); ((JSpinner.DefaultEditor) minimum.getEditor()).getTextField().setColumns(5); filters.add(minimum);
        filters.add(new JLabel("Find")); filters.add(find);
        grouping.setToolTipText("Topic: one row per kind of reason. Tile, row or column: one row per place on the board. Each fact: every learned reason.");
        side.setToolTipText("Keep only rows that favour one of the two moves"); minimum.setToolTipText("Hide rows whose advantage is smaller than this, either way");
        find.setToolTipText("Keep only rows whose name contains this text"); table.getTableHeader().setToolTipText("Click a column header to sort; click again to reverse");
        JPanel tablePanel = new JPanel(new BorderLayout(0, 5)); tablePanel.setBackground(Color.WHITE);
        tablePanel.add(filters, BorderLayout.NORTH); tablePanel.add(tableScroll);
        tablePanel.setMinimumSize(new Dimension(300, 120)); top.setMinimumSize(new Dimension(300, 60));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, tablePanel);
        split.setResizeWeight(.35); split.setBorder(BorderFactory.createEmptyBorder()); split.setContinuousLayout(true);
        split.setToolTipText("Drag the divider to give the reasons table more room"); add(split);
        JTextArea selectedReason = textArea(); selectedReason.setRows(3);
        selectedReason.setText("Select a row to read the board observations behind it.");
        table.getSelectionModel().addListSelectionListener(e -> {
            int view = table.getSelectedRow(), row = view < 0 ? -1 : table.convertRowIndexToModel(view);
            selectedReason.setText(row < 0 || row >= members.size() ? "Select a row to read the board observations behind it."
                    : detail(String.valueOf(model.getValueAt(row, 0)), members.get(row)));
            selectedReason.setCaretPosition(0);
        });
        JPanel footer = new JPanel(new BorderLayout(0, 5)); footer.setBackground(Color.WHITE); footer.add(sum, BorderLayout.NORTH);
        footer.add(new JScrollPane(selectedReason), BorderLayout.CENTER);
        note.setText("Previews are before the new tile. Contributions explain learned estimates; they are not proven rules or confidence levels.");
        note.setRows(2); footer.add(note, BorderLayout.SOUTH); add(footer, BorderLayout.SOUTH);
        chosen.addActionListener(e -> refresh()); alternative.addActionListener(e -> refresh()); unchanged.addActionListener(e -> refresh());
        grouping.addActionListener(e -> refresh()); side.addActionListener(e -> applyFilter()); minimum.addChangeListener(e -> applyFilter());
        find.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
        });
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
                ? "V14 values the board right after the slide: named board facts and exact rows, columns and 2x2 blocks (older v14 runs also a preview). Rows add up to the move's value. They are learned estimates, not proven rules or confidence levels."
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
        model.setRowCount(0); members.clear(); shownTotal = Double.NaN; sum.setText(" "); estimates.setText(" ");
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
        double total = 0; shownChosen = a; shownCompared = b;
        for (var reason : comparison.reasons()) total += reason.advantage();
        fill(comparison.reasons(), board.slide(a), board.slide(b));
        shownTotal = total; showSum();
        firstBoard.setBoard(board.slide(a)); secondBoard.setBoard(board.slide(b));
        firstTitle.setText(a + ", before new tile"); secondTitle.setText(b + ", before new tile");
    }

    private static boolean differs(MoveExplanation.Reason r) {
        return Math.abs(r.advantage()) > 1e-7 || !r.chosenFact().equals(r.alternativeFact());
    }
    /** Builds the rows for the selected grouping. Each group's points are the exact sum of its facts. */
    private void fill(List<MoveExplanation.Reason> reasons, Board first, Board second) {
        Grouping g = (Grouping) grouping.getSelectedItem();
        if (g == Grouping.NONE) {
            for (var r : reasons) if (unchanged.isSelected() || differs(r)) {
                model.addRow(new Object[]{r.name(), r.chosenFact(), r.alternativeFact(), r.advantage()}); members.add(List.of(r));
            }
        } else {
            Map<String, List<MoveExplanation.Reason>> groups = new LinkedHashMap<>();
            for (var r : reasons) groups.computeIfAbsent(g == Grouping.TOPIC ? r.group().label : place(r, board, first, second), k -> new ArrayList<>()).add(r);
            List<Map.Entry<String, List<MoveExplanation.Reason>>> sorted = new ArrayList<>(groups.entrySet());
            sorted.sort(Comparator.comparingDouble((Map.Entry<String, List<MoveExplanation.Reason>> e) -> -Math.abs(advantage(e.getValue()))));
            for (var e : sorted) {
                List<MoveExplanation.Reason> list = e.getValue(); long changed = list.stream().filter(ExplanationPanel::differs).count();
                if (!unchanged.isSelected() && changed == 0) continue;
                double x = 0, y = 0; for (var r : list) { x += r.chosenPoints(); y += r.alternativePoints(); }
                model.addRow(new Object[]{e.getKey() + "  (" + changed + " of " + list.size() + " facts differ)",
                        String.format(Locale.ROOT, "%+,.1f pts", x), String.format(Locale.ROOT, "%+,.1f pts", y), x - y});
                List<MoveExplanation.Reason> inside = new ArrayList<>(list);
                inside.sort(Comparator.comparingDouble((MoveExplanation.Reason r) -> -Math.abs(r.advantage())));
                members.add(inside);
            }
        }
        applyFilter();
    }
    private static double advantage(List<MoveExplanation.Reason> list) { double s = 0; for (var r : list) s += r.advantage(); return s; }
    private static final Pattern CELL = Pattern.compile("r(\\d)c(\\d)");
    private static final Pattern LINE = Pattern.compile("(?i)\\b(row|column) (\\d)");
    /** Where on the board a reason looks: a starting tile, a cell after the slide, a row/column, a 2x2 block, or the whole board. */
    static String place(MoveExplanation.Reason r, Board before, Board first, Board second) {
        String name = r.name();
        List<Integer> cells = new ArrayList<>(); Matcher m = CELL.matcher(name);
        while (m.find()) cells.add((m.group(1).charAt(0) - '1') * 4 + (m.group(2).charAt(0) - '1'));
        if (name.startsWith("Two-by-two pattern at") && cells.size() == 1) return "2x2 block from " + BoardFacts.cell(cells.get(0));
        if (name.startsWith("Resulting tile value and borders from") && cells.size() == 1) {
            int c = cells.get(0); return "Tile " + value(before.cells()[c]) + " that starts at " + BoardFacts.cell(c);
        }
        if (cells.size() == 2) {
            int x = cells.get(0), y = cells.get(1);
            if (x / 4 == y / 4) return "Row " + (x / 4 + 1); if (x % 4 == y % 4) return "Column " + (x % 4 + 1);
        }
        Matcher line = LINE.matcher(name);
        if (cells.isEmpty() && line.find() && !name.startsWith("Equal pairs")) {
            String kind = line.group(1).toLowerCase(Locale.ROOT); return (kind.equals("row") ? "Row " : "Column ") + line.group(2);
        }
        if (cells.size() == 1) {
            int c = cells.get(0);
            return "Cell " + BoardFacts.cell(c) + " after the move (" + value(first.cells()[c]) + " vs " + value(second.cells()[c]) + ")";
        }
        return "Whole board: " + r.group().label.toLowerCase(Locale.ROOT);
    }
    private static String value(byte exponent) { return exponent == 0 ? "empty" : Long.toString(1L << exponent); }
    private void applyFilter() {
        double least = ((Number) minimum.getValue()).doubleValue(); int direction = side.getSelectedIndex();
        String text = find.getText().trim().toLowerCase(Locale.ROOT);
        sorter.setRowFilter(new RowFilter<>() {
            @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                double advantage = (Double) entry.getValue(3);
                if (Math.abs(advantage) < least) return false;
                if (direction == 1 && advantage <= 1e-7 || direction == 2 && advantage >= -1e-7) return false;
                return text.isEmpty() || entry.getStringValue(0).toLowerCase(Locale.ROOT).contains(text);
            }
        });
        showSum();
    }
    private void showSum() {
        if (Double.isNaN(shownTotal)) return;
        sum.setText(String.format(Locale.ROOT, "All contributions total: %+,.2f points. Showing %d of %d rows.", shownTotal, sorter.getViewRowCount(), model.getRowCount()));
    }
    private String detail(String title, List<MoveExplanation.Reason> list) {
        StringBuilder text = new StringBuilder(title).append('\n');
        if (list.size() == 1) {
            var r = list.get(0);
            return text.append(shownChosen).append(": ").append(r.chosenFact()).append(String.format(Locale.ROOT, " (%+,.2f points)", r.chosenPoints()))
                    .append('\n').append(shownCompared).append(": ").append(r.alternativeFact()).append(String.format(Locale.ROOT, " (%+,.2f points)", r.alternativePoints()))
                    .append(String.format(Locale.ROOT, "%nLearned advantage: %+,.2f points", r.advantage())).toString();
        }
        int shown = 0;
        for (var r : list) if (unchanged.isSelected() || differs(r)) {
            if (shown++ == 40) { text.append("... more facts in the 'Each fact' view\n"); break; }
            text.append(String.format(Locale.ROOT, "%+,.2f  %s. %s: %s; %s: %s%n", r.advantage(), r.name(), shownChosen, r.chosenFact(), shownCompared, r.alternativeFact()));
        }
        return text.toString();
    }
}
