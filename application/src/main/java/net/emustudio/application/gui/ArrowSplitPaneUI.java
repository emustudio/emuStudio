/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import com.formdev.flatlaf.ui.FlatSplitPaneUI;
import com.formdev.flatlaf.util.UIScale;

import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.*;
import java.awt.geom.Path2D;

/**
 * Split pane with larger arrows, which are highlighted under the mouse. FlatLaf has no settings for it.
 * <p>
 * FlatLaf.properties sets it for all split panes.
 */
public final class ArrowSplitPaneUI extends FlatSplitPaneUI {
    /**
     * Size of a divider where the arrows fit.
     */
    public static final int DIVIDER_SIZE = 12;

    private static final float ARROW_LENGTH = 10;
    private static final float ARROW_DEPTH = 5;
    private static final float ARROW_THICKNESS = 2;
    private static final float HIGHLIGHT_ARC = 6;

    // Swing calls it by reflection
    @SuppressWarnings("unused")
    public static ComponentUI createUI(JComponent component) {
        return new ArrowSplitPaneUI();
    }

    @Override
    public BasicSplitPaneDivider createDefaultDivider() {
        return new ArrowDivider(this);
    }

    private final class ArrowDivider extends FlatSplitPaneDivider {
        private ArrowDivider(BasicSplitPaneUI ui) {
            super(ui);
        }

        @Override
        protected JButton createLeftOneTouchButton() {
            return new ArrowButton(true);
        }

        @Override
        protected JButton createRightOneTouchButton() {
            return new ArrowButton(false);
        }

        private final class ArrowButton extends FlatOneTouchButton {
            private ArrowButton(boolean left) {
                super(left);
            }

            @Override
            public void updateStyle(String type, Color foreground, Color disabledForeground, Color hoverForeground,
                                    Color hoverBackground, Color pressedForeground, Color pressedBackground) {
                super.updateStyle(
                        type, foreground, disabledForeground,
                        hoverForeground, UIManager.getColor("SplitPaneDivider.oneTouchHoverBackground"),
                        pressedForeground, UIManager.getColor("SplitPaneDivider.oneTouchPressedBackground")
                );
            }

            @Override
            protected void paintBackground(Graphics2D g) {
                int arc = Math.round(UIScale.scale(HIGHLIGHT_ARC));
                g.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
            }

            @Override
            protected void paintArrow(Graphics2D g) {
                float length = UIScale.scale(ARROW_LENGTH) / 2;
                float depth = UIScale.scale(ARROW_DEPTH) / 2;
                boolean vertical = getDirection() == NORTH || getDirection() == SOUTH;
                float tip = (getDirection() == NORTH || getDirection() == WEST) ? -depth : depth;
                float x = getWidth() / 2f;
                float y = getHeight() / 2f;

                Path2D arrow = new Path2D.Float();
                arrow.moveTo(vertical ? x - length : x - tip, vertical ? y - tip : y - length);
                arrow.lineTo(vertical ? x : x + tip, vertical ? y + tip : y);
                arrow.lineTo(vertical ? x + length : x - tip, vertical ? y - tip : y + length);

                Stroke stroke = g.getStroke();
                g.setStroke(new BasicStroke(
                        UIScale.scale(ARROW_THICKNESS), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Object strokeControl = g.getRenderingHint(RenderingHints.KEY_STROKE_CONTROL);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.draw(arrow);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, strokeControl);
                g.setStroke(stroke);
            }
        }
    }
}
