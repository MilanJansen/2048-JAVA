package ui;

import learning.RankingCatalog;
import training.RankingReport;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import java.awt.*;
import java.util.List;
import java.util.Locale;

/** Browses detached coefficients. Never receives a running learner. */
public final class RankingsPanel extends JPanel {
    private RankingCatalog catalog = new RankingCatalog("No model loaded",List.of());
    private String provenance = "No model loaded";
    private java.nio.file.Path modelPath;
    private final JLabel source = Theme.label("Open a saved model to inspect its learned factors.",12,Theme.MUTED);
    private final DefaultListModel<RankingCatalog.Factor> choices = new DefaultListModel<>();
    private final JList<RankingCatalog.Factor> factors = new JList<>(choices);
    private final JTextField search = new JTextField(22);
    private final JComboBox<String> contexts = new JComboBox<>();
    private final JTextArea explanation = ExplanationPanel.textArea(), referenceLabel = ExplanationPanel.textArea();
    private final JLabel title = Theme.label("Learned factor",16,Theme.INK);
    private final JLabel selected = Theme.label("Select a value to compare.",12,Theme.INK);
    private final JButton useReference = new JButton("Use selected as reference"), export = new JButton("Save readable overview...");
    private List<RankingCatalog.Entry> entries = List.of();
    private int reference;
    private boolean changing;
    private final AbstractTableModel rows = new AbstractTableModel() {
        private final String[] names = {"Value or pattern", "Contribution", "Difference", "Update exposure"};
        public int getRowCount() { return entries.size(); }
        public int getColumnCount() { return names.length; }
        public String getColumnName(int column) { return names[column]; }
        public Class<?> getColumnClass(int column) { return column == 0 ? String.class : Double.class; }
        public Object getValueAt(int row, int column) {
            var e = entries.get(row);
            return switch (column) {
                case 0 -> e.condition(); case 1 -> e.points();
                case 2 -> e.points() - entries.get(reference).points();
                default -> Double.isNaN(e.exposure()) ? null : e.exposure();
            };
        }
    };
    private final JTable table = new JTable(rows);
    public RankingsPanel() {
        setLayout(new BorderLayout(10,8)); setBorder(BorderFactory.createEmptyBorder(10,0,0,0));
        JPanel heading = new JPanel(new BorderLayout(12,4));
        heading.add(source); heading.add(export,BorderLayout.EAST); add(heading,BorderLayout.NORTH);
        JPanel left = new JPanel(new BorderLayout(0,6)); left.setPreferredSize(new Dimension(300,280));
        left.setMinimumSize(new Dimension(250,160));
        JPanel find = new JPanel(new BorderLayout(0,4)); find.add(new JLabel("Find a factor"),BorderLayout.NORTH); find.add(search); left.add(find,BorderLayout.NORTH);
        factors.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); factors.setFixedCellHeight(27);
        factors.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean chosen,boolean focus) {
                JLabel label = (JLabel)super.getListCellRendererComponent(list,value,index,chosen,focus);
                if (value instanceof RankingCatalog.Factor f) { label.setText(f.name()); label.setToolTipText(f.group() + ": " + f.name()); }
                return label;
            }
        });
        left.add(new JScrollPane(factors));
        JPanel right = new JPanel(new BorderLayout(0,7)); JPanel detail = new JPanel(new BorderLayout(0,5));
        right.setMinimumSize(new Dimension(400,160));
        detail.add(title,BorderLayout.NORTH); explanation.setRows(3); detail.add(explanation);
        contexts.setPrototypeDisplayValue("Largest tile: 2048 — additional context"); detail.add(contexts,BorderLayout.SOUTH); right.add(detail,BorderLayout.NORTH);
        table.setRowHeight(25); table.setFillsViewportHeight(true); table.setAutoCreateRowSorter(true); table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setGridColor(Theme.GRID); table.setShowVerticalLines(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(420);
        for (int c = 1; c < 4; c++) table.getColumnModel().getColumn(c).setPreferredWidth(115);
        table.setDefaultRenderer(Double.class,new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable view,Object value,boolean chosen,boolean focus,int row,int column) {
                super.getTableCellRendererComponent(view,value,chosen,focus,row,column); setHorizontalAlignment(SwingConstants.RIGHT);
                setText(value == null ? "Unavailable" : String.format(Locale.ROOT,column == 3 ? "%,.1f" : "%+,.1f",(Double)value));
                return this;
            }
        });
        JScrollPane values = new JScrollPane(table); values.setColumnHeaderView(table.getTableHeader()); right.add(values);
        table.getTableHeader().setToolTipText("Contribution: this factor's model points. Difference: contribution minus the reference row. " + RankingCatalog.EXPOSURE);
        JPanel bottom = new JPanel(new BorderLayout(8,4)); referenceLabel.setRows(2);
        bottom.add(referenceLabel); bottom.add(useReference,BorderLayout.EAST); bottom.add(selected,BorderLayout.SOUTH); right.add(bottom,BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,right); split.setResizeWeight(0); split.setBorder(null); split.setDividerLocation(300); add(split);
        JTextArea units = ExplanationPanel.textArea(); units.setText(RankingCatalog.UNITS); units.setRows(2); units.setBackground(Theme.BACKGROUND); add(units,BorderLayout.SOUTH);
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { filter(); } public void removeUpdate(DocumentEvent e) { filter(); } public void changedUpdate(DocumentEvent e) { filter(); }
        });
        factors.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) selectFactor(); });
        contexts.addActionListener(e -> { if (!changing) selectContext(); });
        table.getSelectionModel().addListSelectionListener(e -> describeSelection());
        useReference.addActionListener(e -> {
            if (table.getSelectedRow() < 0) return;
            reference = table.convertRowIndexToModel(table.getSelectedRow()); rows.fireTableDataChanged(); showReference();
        });
        export.addActionListener(e -> saveOverview());
        useReference.setEnabled(false); export.setEnabled(false);
    }
    public void setData(RankingCatalog data, String label) {
        catalog = data; provenance = label; modelPath = null; source.setText(label); source.setToolTipText(label); export.setEnabled(!data.factors().isEmpty()); filter();
        if (data.factors().isEmpty()) explanation.setText("This model has no interpretable factor tables. Load an interpretable checkpoint to use this view.");
    }
    public void identify(java.nio.file.Path path) {
        modelPath = path.toAbsolutePath().normalize(); source.setToolTipText(modelPath + " — " + provenance);
    }
    public void setTraining(boolean training) {
        source.setText(provenance + (training ? " — saved snapshot; refreshes after training finishes" : ""));
    }
    private void filter() {
        String selectedName = factors.getSelectedValue() == null ? "" : factors.getSelectedValue().name();
        String query = search.getText().strip().toLowerCase(Locale.ROOT); choices.clear(); int restore = 0;
        for (var f : catalog.factors()) if ((f.name() + " " + f.group()).toLowerCase(Locale.ROOT).contains(query)) {
            if (f.name().equals(selectedName)) restore = choices.size(); choices.addElement(f);
        }
        if (!choices.isEmpty()) factors.setSelectedIndex(restore); else {
            entries = List.of(); rows.fireTableDataChanged(); title.setText("No matching factor"); explanation.setText("");
            changing = true; contexts.removeAllItems(); changing = false; referenceLabel.setText(""); describeSelection();
        }
    }
    private void selectFactor() {
        var f = factors.getSelectedValue(); if (f == null) return;
        title.setText(f.name()); title.setToolTipText(f.name()); explanation.setText(f.explanation());
        table.getColumnModel().getColumn(1).setHeaderValue(f.unit().equals("model points") ? "Contribution" : "Trust (%)");
        table.getTableHeader().repaint();
        changing = true; contexts.removeAllItems(); for (String context : f.contexts()) contexts.addItem(context);
        contexts.setSelectedIndex(f.initialContext()); changing = false; selectContext();
    }
    private void selectContext() {
        var f = factors.getSelectedValue(); if (f == null || contexts.getSelectedIndex() < 0) return;
        entries = f.entries().apply(contexts.getSelectedIndex()); reference = Math.min(f.initialReference(),Math.max(0,entries.size()-1));
        table.getRowSorter().setSortKeys(null); rows.fireTableDataChanged(); showReference();
        if (!entries.isEmpty()) table.setRowSelectionInterval(Math.min(reference+1,entries.size()-1),Math.min(reference+1,entries.size()-1));
    }
    private void showReference() {
        referenceLabel.setText(entries.isEmpty() ? "No stored entries yet." : "Reference: " + entries.get(reference).condition() + ". Differences subtract this row's contribution.");
        referenceLabel.setToolTipText(RankingCatalog.EXPOSURE); describeSelection();
    }
    private void describeSelection() {
        int selectedRow = table.getSelectedRow(); useReference.setEnabled(selectedRow >= 0 && !entries.isEmpty());
        if (selectedRow < 0 || selectedRow >= table.getRowCount() || entries.isEmpty()) { selected.setText("Select a row; the full condition appears here as a tooltip."); return; }
        var e = entries.get(table.convertRowIndexToModel(selectedRow)); var base = entries.get(reference);
        var factor = factors.getSelectedValue(); String unit = factor == null ? "model points" : factor.unit();
        selected.setText(String.format(Locale.ROOT,"Selected value: %+,.1f %s versus reference%s",e.points()-base.points(),unit,
                e.exposure() == 0 || base.exposure() == 0 ? " — some update support is missing" : ""));
        selected.setToolTipText(e.condition());
    }
    private void saveOverview() {
        JFileChooser chooser = new JFileChooser(); chooser.setSelectedFile(new java.io.File("learned-rankings.md"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try { RankingReport.write(chooser.getSelectedFile().toPath(),catalog,(modelPath == null ? "" : modelPath + "\n\n") + provenance); }
        catch (Exception e) { JOptionPane.showMessageDialog(this,e.getMessage(),"Could not save overview",JOptionPane.ERROR_MESSAGE); }
    }
}
