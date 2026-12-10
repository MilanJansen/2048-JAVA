package ui;

import javax.swing.*;
import java.awt.*;

/** A FlowLayout whose preferred size wraps onto extra lines instead of cutting off controls in narrow windows. */
final class WrapLayout extends FlowLayout {
    WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }
    @Override public Dimension preferredLayoutSize(Container target) { return size(target, true); }
    @Override public Dimension minimumLayoutSize(Container target) {
        Dimension d = size(target, false); d.width -= getHgap() + 1; return d;
    }
    private Dimension size(Container target, boolean preferred) {
        synchronized (target.getTreeLock()) {
            Container sized = target;
            while (sized.getSize().width == 0 && sized.getParent() != null) sized = sized.getParent();
            int available = sized.getSize().width == 0 ? Integer.MAX_VALUE : sized.getSize().width;
            Insets insets = target.getInsets(); int hgap = getHgap(), vgap = getVgap();
            int max = available - insets.left - insets.right - hgap * 2;
            int width = 0, height = 0, rowWidth = 0, rowHeight = 0;
            for (Component c : target.getComponents()) {
                if (!c.isVisible()) continue;
                Dimension d = preferred ? c.getPreferredSize() : c.getMinimumSize();
                if (rowWidth > 0 && rowWidth + hgap + d.width > max) {
                    width = Math.max(width, rowWidth); height += rowHeight + vgap; rowWidth = 0; rowHeight = 0;
                }
                rowWidth += (rowWidth > 0 ? hgap : 0) + d.width; rowHeight = Math.max(rowHeight, d.height);
            }
            width = Math.max(width, rowWidth); height += rowHeight;
            Dimension result = new Dimension(width + insets.left + insets.right + hgap * 2, height + insets.top + insets.bottom + vgap * 2);
            if (SwingUtilities.getAncestorOfClass(JScrollPane.class, target) != null && target.isValid()) result.width -= hgap + 1;
            return result;
        }
    }
}
