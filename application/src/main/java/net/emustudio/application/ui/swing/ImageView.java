/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.swing;

import net.emustudio.application.ui.ImageWidget;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.util.List;

/**
 * Picture. Each of its keys is an invisible button, so keys work also with assistive technologies.
 */
final class ImageView extends SwingView<ImageWidget> {
    private final Picture picture = new Picture();
    private ImageIcon hovered; // null if there is none
    private ImageIcon pressed; // null if there is none

    ImageView(ImageWidget widget, FrameScheduler scheduler) {
        super(widget, scheduler);
    }

    @Override
    JComponent component() {
        return picture;
    }

    @Override
    boolean fillsWidth() {
        return widget.getWidth() > 0; // it is smaller if the place is narrower
    }

    @Override
    boolean isScaledPicture() {
        return widget.getWidth() > 0;
    }

    @Override
    void update() {
        ImageIcon icon = SwingIcons.load(widget.getImage());
        if (icon != picture.getIcon()) {
            picture.setIcon(icon);
        }
        int width = widget.getWidth();
        if (width > 0) {
            Dimension size = new Dimension(width, widget.getHeight());
            if (!picture.isPreferredSizeSet() || !size.equals(picture.getPreferredSize())) {
                picture.setPreferredSize(size);
                picture.setMinimumSize(new Dimension(0, size.height));
                picture.revalidate();
            }
        }
        hovered = SwingIcons.load(widget.getHoveredImage());
        pressed = SwingIcons.load(widget.getPressedImage());

        List<ImageWidget.Key> keys = widget.getKeys();
        for (int i = picture.getComponentCount(); i < keys.size(); i++) {
            picture.add(new KeyButton(keys.get(i)));
            picture.revalidate();
        }
        for (Component component : picture.getComponents()) {
            KeyButton button = (KeyButton) component;
            button.setSelected(widget.isLocked(button.key));
            button.setPressedByProgram(widget.isPressed(button.key));
        }
    }

    @Override
    void enabledChanged() {
        for (Component button : picture.getComponents()) {
            button.setEnabled(isShownEnabled());
        }
    }

    @Override
    void dispose() {
        super.dispose();
        for (Component button : picture.getComponents()) {
            ((KeyButton) button).getModel().setPressed(false); // the mouse button can be still down
        }
    }

    private final class Picture extends JLabel {

        /**
         * @return transformation from the picture to this component
         */
        private AffineTransform transform() {
            return Parts.fit(this, getIcon().getIconWidth(), getIcon().getIconHeight());
        }

        @Override
        public void doLayout() {
            AffineTransform transform = transform();
            for (Component component : getComponents()) {
                ImageWidget.Key key = ((KeyButton) component).key;
                component.setBounds(transform.createTransformedShape(
                        new Rectangle(key.x, key.y, key.width, key.height)
                ).getBounds());
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (widget.getWidth() == 0 && getComponentCount() == 0) {
                super.paintComponent(g);
                return;
            }
            AffineTransform transform = transform();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.transform(transform);
                g2.drawImage(((ImageIcon) getIcon()).getImage(), 0, 0, null);
                for (Component component : getComponents()) {
                    KeyButton button = (KeyButton) component;
                    ImageIcon state = button.state();
                    if (state != null) {
                        Graphics2D key = (Graphics2D) g2.create();
                        key.clipRect(button.key.x, button.key.y, button.key.width, button.key.height);
                        key.drawImage(state.getImage(), 0, 0, null);
                        key.dispose();
                    }
                }
            } finally {
                g2.dispose();
            }
        }
    }

    private final class KeyButton extends JToggleButton {
        private final ImageWidget.Key key;
        private boolean down;
        private boolean pressedByProgram;

        private KeyButton(ImageWidget.Key key) {
            this.key = key;
            if (key.locking) {
                addActionListener(e -> widget.userKey(key, isSelected()));
            } else {
                setModel(new DefaultButtonModel()); // it does not stay pressed
                addChangeListener(e -> pressedChanged());
            }
            setFocusable(false);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorder(null);
            setRolloverEnabled(true);
            setEnabled(isShownEnabled());
            getAccessibleContext().setAccessibleName(key.name);
        }

        private void pressedChanged() {
            boolean newDown = getModel().isPressed();
            if (newDown != down) {
                down = newDown;
                widget.userKey(key, down);
            }
        }

        private void setPressedByProgram(boolean newPressed) {
            if (newPressed != pressedByProgram) {
                pressedByProgram = newPressed;
                repaint();
            }
        }

        /**
         * @return picture with the state of the key; null for a key which nobody uses
         */
        private ImageIcon state() {
            if (isSelected() || getModel().isPressed() || pressedByProgram) {
                return pressed;
            }
            return getModel().isRollover() ? hovered : null;
        }
    }
}
