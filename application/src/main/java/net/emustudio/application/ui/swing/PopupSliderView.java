/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.SliderWidget;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URL;
import java.util.Objects;

/**
 * Slider in a toolbar: a button which opens a vertical slider.
 */
final class PopupSliderView extends SwingView<SliderWidget> {
    private static final int MARGIN = 8;
    private static final int GAP = 6;

    private final JButton button = new JButton();
    private URL icon;
    private Popup popup; // null if it is closed
    private AWTEvent closingEvent;
    private boolean closedByPress;

    PopupSliderView(SliderWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
        button.setFocusable(false);
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                // Swing closes the popup before the button gets the event, so the button must not open it again
                closedByPress = closingEvent != null && closingEvent == EventQueue.getCurrentEvent();
                closingEvent = null;
            }
        });
        button.addActionListener(e -> togglePopup());
    }

    @Override
    JComponent component() {
        return button;
    }

    @Override
    void update() {
        URL newIcon = widget.getIcon();
        if (!Objects.equals(icon, newIcon)) {
            icon = newIcon;
            button.setIcon(SwingIcons.load(newIcon));
        }
        String text = (icon != null) ? "" : widget.getLabel();
        if (!text.equals(button.getText())) {
            button.setText(text);
        }
        if (popup != null) {
            popup.update();
        }
    }

    @Override
    String tooltip(String tooltip) {
        if (icon == null) {
            return tooltip;
        }
        return tooltip.isEmpty() ? widget.getLabel() : widget.getLabel() + "\n" + tooltip;
    }

    @Override
    void enabledChanged() {
        if (!isShownEnabled()) {
            closePopup();
        }
    }

    @Override
    void dispose() {
        super.dispose();
        closePopup();
    }

    private void togglePopup() {
        boolean wasOpen = closedByPress || popup != null;
        closedByPress = false;
        closePopup();
        if (!wasOpen) {
            popup = new Popup();
            popup.open();
        }
    }

    private void closePopup() {
        if (popup != null) {
            popup.menu.setVisible(false);
        }
    }

    private String format(int value) {
        return widget.getMin() == 0 && widget.getMax() == 100 ? value + "%" : String.valueOf(value);
    }

    /**
     * It is created for each opening, so it always has the current look and feel.
     */
    private final class Popup implements PopupMenuListener {
        private final JPopupMenu menu = new JPopupMenu();
        private final JSlider slider =
                new JSlider(SwingConstants.VERTICAL, widget.getMin(), widget.getMax(), widget.getValue());
        private final JLabel value = new JLabel("", SwingConstants.CENTER);

        Popup() {
            slider.setFocusable(false);
            slider.setOpaque(false);
            slider.addChangeListener(e -> {
                value.setText(format(slider.getValue()));
                if (!isUpdating()) {
                    widget.userMoved(slider.getValue());
                }
            });
            reserveWidthOfValue();

            JPanel content = new JPanel(new BorderLayout(0, GAP));
            content.setOpaque(false);
            content.setBorder(BorderFactory.createEmptyBorder(MARGIN, MARGIN, MARGIN, MARGIN));
            content.add(new JLabel(Parts.text(widget.getLabel()), SwingConstants.CENTER), BorderLayout.NORTH);
            content.add(slider, BorderLayout.CENTER);
            content.add(value, BorderLayout.SOUTH);
            menu.add(content);
            menu.addPopupMenuListener(this);
        }

        private void reserveWidthOfValue() {
            value.setText(format(widget.getMin()));
            Dimension lowest = value.getPreferredSize();
            value.setText(format(widget.getMax()));
            Dimension highest = value.getPreferredSize();
            value.setPreferredSize(new Dimension(Math.max(lowest.width, highest.width), highest.height));
            value.setText(format(slider.getValue()));
        }

        void open() {
            Dimension size = menu.getPreferredSize();
            int x = Math.max(0, (button.getWidth() - size.width) / 2);
            menu.show(button, x, isInLowerHalf() ? -size.height : button.getHeight());
        }

        private boolean isInLowerHalf() {
            JRootPane root = button.getRootPane();
            return SwingUtilities.convertPoint(button, 0, 0, root).y > root.getHeight() / 2;
        }

        void update() {
            int current = widget.getValue();
            if (slider.getValue() != current && !slider.getValueIsAdjusting()) {
                slider.setValue(current);
            }
        }

        @Override
        public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
        }

        @Override
        public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            closingEvent = EventQueue.getCurrentEvent();
            popup = null;
        }

        @Override
        public void popupMenuCanceled(PopupMenuEvent e) {
        }
    }
}
