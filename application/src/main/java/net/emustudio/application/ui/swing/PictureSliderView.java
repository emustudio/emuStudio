/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.SliderWidget;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/**
 * Slider in a picture, which the user drags up or down. In a circle it turns like a knob.
 */
final class PictureSliderView extends SwingView<SliderWidget> {
    private static final double DEGREES = 270; // between the lowest and the highest value
    private static final double REACH = 1.5; // the mouse can be a bit out of the slider
    private static final double DRAG_PIXELS = 150; // between the lowest and the highest value
    private static final double WHEEL_STEP = 0.08; // of the whole range

    private final PicturePlace place;
    private final Knob knob = new Knob();

    PictureSliderView(SliderWidget widget, PicturePlace place, FrameScheduler scheduler) {
        super(widget, scheduler);
        this.place = place;
        Rectangle reach = place.areaBounds();
        reach.grow((int) Math.ceil(reach.width * (REACH - 1) / 2), (int) Math.ceil(reach.height * (REACH - 1) / 2));
        place.setBounds(reach);
        Mouse mouse = new Mouse();
        knob.addMouseListener(mouse);
        knob.addMouseMotionListener(mouse);
        knob.addMouseWheelListener(mouse);
        knob.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        knob.getAccessibleContext().setAccessibleName(widget.getLabel());
    }

    @Override
    JComponent component() {
        return knob;
    }

    @Override
    void update() {
        knob.repaint();
    }

    @Override
    String tooltip(String tooltip) {
        return tooltip.isEmpty() ? widget.getLabel() : tooltip;
    }

    private double range() {
        return (double) widget.getMax() - widget.getMin();
    }

    private void move(double value) {
        widget.userMoved((int) Math.round(Math.max(widget.getMin(), Math.min(widget.getMax(), value))));
        knob.repaint();
    }

    private final class Mouse extends MouseAdapter {
        private boolean dragged;
        private int startY;
        private double startValue;
        private double wheelRest; // touchpads send less than one step

        @Override
        public void mousePressed(MouseEvent e) {
            place.focusScreen();
            if (knob.isEnabled() && SwingUtilities.isLeftMouseButton(e)) {
                dragged = true;
                startY = e.getY();
                startValue = widget.getValue();
            }
        }

        @Override
        public void mouseDragged(MouseEvent e) {
            if (dragged && knob.isEnabled()) {
                move(startValue + (startY - e.getY()) * range() / DRAG_PIXELS);
            }
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (SwingUtilities.isLeftMouseButton(e)) {
                dragged = false;
            }
        }

        @Override
        public void mouseWheelMoved(MouseWheelEvent e) {
            if (knob.isEnabled()) {
                wheelRest -= WHEEL_STEP * range() * e.getPreciseWheelRotation();
                int change = (int) wheelRest;
                wheelRest -= change;
                move((double) widget.getValue() + change);
            }
        }
    }

    private final class Knob extends JComponent {

        @Override
        public boolean contains(int x, int y) {
            return super.contains(x, y) && place.isShown() && place.contains(this, x, y, REACH);
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (place.isShown() && place.isCircle() && range() > 0) {
                double position = (widget.getValue() - widget.getMin()) / range(); // the picture shows the middle
                place.paintTurned(g, this, DEGREES * (position - 0.5));
            }
        }

        @Override
        public AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                    @Override
                    public AccessibleRole getAccessibleRole() {
                        return AccessibleRole.SLIDER;
                    }
                };
            }
            return accessibleContext;
        }
    }
}
