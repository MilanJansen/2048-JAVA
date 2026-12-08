package ui;

import game.Board;
import javax.swing.*;
import java.awt.*;

public final class BoardView extends JPanel {
    private Board board;
    public BoardView(Board board) { this.board = board; setBackground(Theme.BACKGROUND); setPreferredSize(new Dimension(440, 440)); }
    public void setBoard(Board board) { this.board = board; repaint(); }
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create(); Theme.quality(g);
        int edge = Math.min(Math.min(getWidth(), getHeight()) - 16, 480);
        if (edge < 40) { g.dispose(); return; }
        int left = (getWidth() - edge) / 2, top = (getHeight() - edge) / 2;
        int gap = 10, tileSize = (edge - 5 * gap) / 4;
        g.setColor(new Color(0xb7c6c3)); g.fillRoundRect(left, top, edge, edge, 22, 22);
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) {
            long value = board.tile(r, c);
            int x = left + gap + c * (tileSize + gap), y = top + gap + r * (tileSize + gap);
            int exponent = value == 0 ? 0 : Long.numberOfTrailingZeros(value);
            g.setColor(tileColor(exponent)); g.fillRoundRect(x, y, tileSize, tileSize, 12, 12);
            if (value == 0) continue;
            String text = String.valueOf(value);
            int size = Math.min(36, Math.max(12, tileSize * 5 / Math.max(12, text.length() * 3)));
            g.setFont(Theme.BODY.deriveFont(Font.BOLD, size));
            while (g.getFontMetrics().stringWidth(text) > tileSize - 8 && size > 8) g.setFont(Theme.BODY.deriveFont(Font.BOLD, --size));
            g.setColor(exponent <= 2 ? Theme.INK : Color.WHITE);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(text, x + (tileSize - fm.stringWidth(text)) / 2, y + (tileSize - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
    }
    private Color tileColor(int exponent) {
        int[] palette = {0xd7e0db, 0xf0eee4, 0xe9ddbe, 0xe8af70, 0xe79558, 0xda7852, 0xcc6047,
                0xd5ad45, 0xb89835, 0x83a161, 0x348e80, 0x137a85};
        return exponent < palette.length ? new Color(palette[exponent])
                : Color.getHSBColor((0.48f + exponent * 0.03f) % 1, 0.65f, 0.55f);
    }
}
