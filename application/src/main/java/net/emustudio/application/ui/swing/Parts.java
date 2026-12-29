/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.PanelWidget;
import net.emustudio.application.ui.ToggleWidget;
import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.geom.AffineTransform;
import java.util.Objects;

/**
 * Small helpers of views.
 */
final class Parts {
    private static final String SHORTCUT = "emustudio.shortcut";

    // Buttons in tiles are close to each other and all of them have the same size
    private static final Insets TILE_MARGIN = new Insets(4, 4, 4, 4);
    private static final Insets NARROW_TILE_MARGIN = new Insets(4, 2, 4, 2);

    private Parts() {
    }

    /**
     * Makes margins of a button smaller if it is a tile.
     *
     * @param button button
     * @param widget widget of the button
     */
    static void tileMargin(AbstractButton button, AbstractWidget<?> widget) {
        AbstractWidget<?> parent = widget.getParent();
        if (parent instanceof PanelWidget && ((PanelWidget) parent).getLayout() == PanelWidget.Layout.TILES) {
            boolean narrow = button.getVerticalTextPosition() == SwingConstants.BOTTOM;
            button.setMargin(narrow ? NARROW_TILE_MARGIN : TILE_MARGIN);
        }
    }

    /**
     * Makes a picture as large as a component allows, in its middle.
     *
     * @param component component which draws the picture
     * @param width     width of the picture
     * @param height    height of the picture
     * @return transformation from the picture to the component
     */
    static AffineTransform fit(Component component, double width, double height) {
        double scale = Math.min(component.getWidth() / width, component.getHeight() / height);
        AffineTransform transform = AffineTransform.getTranslateInstance(
                (component.getWidth() - width * scale) / 2, (component.getHeight() - height * scale) / 2
        );
        transform.scale(scale, scale);
        return transform;
    }

    /**
     * Makes the window as large as a component wants, after a change of its content.
     *
     * @param component component in a window
     */
    static void fitWindow(Component component) {
        DockPane pane = DockPane.of(component);
        SwingWindow window = (pane == null) ? null : pane.getHost();
        if (window != null) {
            window.fit(pane);
        }
    }

    /**
     * Tells the widget when the user presses and holds a button.
     *
     * @param button button
     * @param widget widget of the button
     */
    static void onPress(AbstractButton button, ButtonWidget widget) {
        button.addActionListener(e -> widget.userPressed());
        button.getModel().addChangeListener(new ChangeListener() {
            private boolean held;

            @Override
            public void stateChanged(ChangeEvent e) {
                boolean pressed = button.getModel().isPressed();
                if (pressed != held) {
                    held = pressed;
                    widget.userHeld(pressed);
                }
            }
        });
    }

    /**
     * Tells the widget when the user clicks a toggle.
     *
     * @param button  button which stays pressed, or a check box
     * @param widget  widget of the toggle
     * @param refresh shows the state of the widget again
     */
    static void onToggle(AbstractButton button, ToggleWidget widget, Runnable refresh) {
        button.addActionListener(e -> {
            // A toggle which only looks pressed was not changed by the click as Swing did it
            widget.userChanged(widget.isPressed() ? !widget.isOn() : button.isSelected());
            refresh.run();
        });
    }

    /**
     * Releases a button which can be still held, because it is going to disappear. It is not a click.
     *
     * @param button button
     */
    static void release(AbstractButton button) {
        button.getModel().setArmed(false);
        button.getModel().setPressed(false);
    }

    /**
     * Returns the color of texts in the closest panel with its own colors.
     *
     * @param widget widget in the panel, or the panel itself
     * @return color; null if there is no such panel
     */
    static Color panelText(AbstractWidget<?> widget) {
        for (AbstractWidget<?> w = widget; w != null; w = w.getParent()) {
            if (w instanceof PanelWidget) {
                PanelWidget.Colors colors = ((PanelWidget) w).getColors();
                if (colors != null) {
                    return new Color(colors.text);
                }
            }
        }
        return null;
    }

    /**
     * Returns a text for a Swing label or tooltip, which shows more lines and never interprets HTML of the plugin.
     *
     * @param text text from a plugin
     * @return text for Swing
     */
    static String text(String text) {
        if (!text.contains("\n") && !text.regionMatches(true, 0, "<html>", 0, 6)) {
            return text;
        }
        StringBuilder html = new StringBuilder("<html>");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '<':
                    html.append("&lt;");
                    break;
                case '>':
                    html.append("&gt;");
                    break;
                case '&':
                    html.append("&amp;");
                    break;
                case '\n':
                    html.append("<br>");
                    break;
                default:
                    html.append(c);
            }
        }
        return html.append("</html>").toString();
    }

    /**
     * Sets a tooltip of a renderer.
     *
     * @param renderer component of the renderer
     * @param tooltip  tooltip; empty for none
     */
    static void setTooltip(Component renderer, String tooltip) {
        if (renderer instanceof JComponent) {
            ((JComponent) renderer).setToolTipText(tooltip.isEmpty() ? null : text(tooltip));
        }
    }

    /**
     * Lets a key press a button while its window is focused.
     *
     * @param button button
     * @param old    key used so far; can be null
     * @param key    new key; can be null
     */
    static void shortcut(AbstractButton button, Key old, Key key) {
        if (Objects.equals(old, key)) {
            return;
        }
        InputMap keys = button.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        if (old != null) {
            SwingKeys.toKeyStroke(old).ifPresent(keys::remove);
        }
        if (key != null) {
            SwingKeys.toKeyStroke(key).ifPresent(stroke -> keys.put(stroke, SHORTCUT));
            button.getActionMap().put(SHORTCUT, new AbstractAction() {
                @Override
                public boolean isEnabled() {
                    // Docked windows can have the same shortcut; a disabled action leaves the key to the others
                    DockPane pane = DockPane.of(button);
                    return pane == null || pane.isActive();
                }

                @Override
                public void actionPerformed(ActionEvent e) {
                    if (button.isEnabled() && button.isShowing()) {
                        button.doClick(0);
                    }
                }
            });
        }
    }

    /**
     * Returns a tooltip which tells the shortcut.
     *
     * @param text     tooltip; can be empty
     * @param shortcut shortcut; can be null
     * @return tooltip
     */
    static String withShortcut(String text, Key shortcut) {
        if (shortcut == null) {
            return text;
        }
        return text.isEmpty() ? "(" + shortcut + ")" : text + " (" + shortcut + ")";
    }
}
