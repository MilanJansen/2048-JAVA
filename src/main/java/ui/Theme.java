package ui;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

final class Theme {
    static final Color BACKGROUND = new Color(0xf4f3ef), CARD = Color.WHITE;
    static final Color INK = new Color(0x263a40), MUTED = new Color(0x64777c);
    static final Color TEAL = new Color(0x087f8c), ORANGE = new Color(0xd78346), GRID = new Color(0xe6eae8);
    static final Font BODY = new Font("Segoe UI", Font.PLAIN, 13);
    static void install() {
        for (String key : new String[] {"Label.font", "Button.font", "TabbedPane.font", "Table.font", "TableHeader.font",
                "TextField.font", "Spinner.font", "ComboBox.font", "OptionPane.messageFont"}) UIManager.put(key, BODY);
        UIManager.put("Panel.background", BACKGROUND);
        UIManager.put("Label.foreground", INK);
        UIManager.put("TabbedPane.background", BACKGROUND);
    }
    static JLabel label(String text, int size, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(BODY.deriveFont((float) size)); label.setForeground(color);
        return label;
    }
    static JPanel card() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBackground(CARD); panel.setBorder(new EmptyBorder(16, 18, 16, 18));
        return panel;
    }
    static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }
}
