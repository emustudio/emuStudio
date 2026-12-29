/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.AbstractWidget;
import net.emustudio.application.ui.ButtonWidget;
import net.emustudio.application.ui.ToggleWidget;
import net.emustudio.emulib.ui.Image;
import net.emustudio.emulib.ui.Key;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Button or toggle in a picture: a Swing button without its own look.
 */
final class PictureButtonView extends SwingView<AbstractWidget<?>> {
    private static final double OFF_DEGREES = -70;

    private final PicturePlace place;
    private final AbstractButton button;
    private Key shortcut;
    private boolean pressedByProgram;

    PictureButtonView(ButtonWidget widget, PicturePlace place, FrameScheduler scheduler) {
        this(widget, new PartButton(), place, scheduler);
        Parts.onPress(button, widget);
    }

    PictureButtonView(ToggleWidget widget, PicturePlace place, FrameScheduler scheduler) {
        this(widget, new PartToggle(), place, scheduler);
        Parts.onToggle(button, widget, this::refresh);
        if (place.isCircle()) {
            button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
    }

    private PictureButtonView(AbstractWidget<?> widget, AbstractButton button, PicturePlace place, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.place = place;
        this.button = button;
        ((Part) button).show(this);
        button.setFocusable(false);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(null);
        button.setRolloverEnabled(true);
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                place.focusScreen();
            }
        });
    }

    @Override
    JComponent component() {
        return button;
    }

    @Override
    void update() {
        Key newShortcut;
        String text;
        if (widget instanceof ToggleWidget) {
            ToggleWidget toggle = (ToggleWidget) widget;
            button.setSelected(toggle.isShownOn());
            newShortcut = toggle.getShortcut();
            text = toggle.getText();
        } else {
            ButtonWidget plain = (ButtonWidget) widget;
            pressedByProgram = plain.isPressed();
            newShortcut = plain.getShortcut();
            text = plain.getText();
        }
        button.getAccessibleContext().setAccessibleName(text);
        Parts.shortcut(button, shortcut, newShortcut);
        shortcut = newShortcut;
        button.repaint();
    }

    @Override
    String tooltip(String tooltip) {
        boolean turns = widget instanceof ToggleWidget && place.isCircle();
        String text = (tooltip.isEmpty() && turns) ? ((ToggleWidget) widget).getText() : tooltip;
        return Parts.withShortcut(text, shortcut);
    }

    @Override
    void dispose() {
        super.dispose();
        Parts.release(button);
    }

    private void paint(Graphics g) {
        if (!place.isShown()) {
            return;
        }
        ButtonModel model = button.getModel();
        boolean on = button.isSelected() || pressedByProgram;
        if (place.hasState(Image.State.PRESSED)) {
            if (on || model.isPressed()) {
                place.paintState(g, button, Image.State.PRESSED);
                return;
            }
        } else if (widget instanceof ToggleWidget && place.isCircle() && !on) {
            place.paintTurned(g, button, OFF_DEGREES);
            return;
        }
        if (model.isRollover()) {
            place.paintState(g, button, Image.State.HOVERED);
        }
    }

    private boolean contains(int x, int y) {
        return !place.isShown() || !place.isCircle() || place.contains(button, x, y, 1);
    }

    private interface Part {
        void show(PictureButtonView view);
    }

    private static final class PartButton extends JButton implements Part {
        private PictureButtonView view;

        @Override
        public void show(PictureButtonView view) {
            this.view = view;
        }

        @Override
        protected void paintComponent(Graphics g) {
            view.paint(g);
        }

        @Override
        public boolean contains(int x, int y) {
            return super.contains(x, y) && view.contains(x, y);
        }
    }

    private static final class PartToggle extends JToggleButton implements Part {
        private PictureButtonView view;

        @Override
        public void show(PictureButtonView view) {
            this.view = view;
        }

        @Override
        protected void paintComponent(Graphics g) {
            view.paint(g);
        }

        @Override
        public boolean contains(int x, int y) {
            return super.contains(x, y) && view.contains(x, y);
        }
    }
}
