/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.pcvideo.api.XtKeyboardContext;

import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Displays the MetaPost artwork and places an interactive button over each key. */
final class XtKeyboardPanel extends JPanel {
    private static final ImageIcon KEYBOARD = loadArtwork("keyboard.png");
    private static final ImageIcon HOVERED = loadArtwork("keyboard-hover.png");
    private static final ImageIcon PRESSED = loadArtwork("keyboard-pressed.png");
    private static final int EXPORT_SCALE = 2;
    private static final int WIDTH = KEYBOARD.getIconWidth() / EXPORT_SCALE;
    private static final int HEIGHT = KEYBOARD.getIconHeight() / EXPORT_SCALE;

    private final Map<AbstractButton, Rectangle> keys = new LinkedHashMap<>();
    private final List<JToggleButton> modifiers = new ArrayList<>();

    XtKeyboardPanel(GUI gui, XtKeyboardContext input) {
        super(null);
        setOpaque(false);
        setPreferredSize(new Dimension(WIDTH, HEIGHT));
        setMinimumSize(new Dimension(0, HEIGHT));
        String resource = "keyboard/keyboard-keys.tsv";
        InputStream layout = Objects.requireNonNull(XtKeyboardPanel.class.getResourceAsStream(resource), resource);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(layout, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split("\t", 7);
                int scan = Integer.parseInt(fields[0]);
                AbstractButton button = fields[1].equals("1") ? modifier(input, scan) : key(gui, input, scan);
                Rectangle bounds = new Rectangle(Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
                        Integer.parseInt(fields[4]), Integer.parseInt(fields[5]));
                button.setFocusable(false);
                button.setOpaque(false);
                button.setContentAreaFilled(false);
                button.setBorderPainted(false);
                button.setRolloverEnabled(true);
                button.getAccessibleContext().setAccessibleName(fields[6]);
                button.getModel().addChangeListener(event -> repaint(button.getBounds()));
                keys.put(button, bounds);
                add(button);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read XT keyboard layout", e);
        }
    }

    void clearModifiers() {
        modifiers.forEach(button -> button.setSelected(false));
    }

    @Override
    public void doLayout() {
        int width = Math.min(getWidth(), WIDTH);
        int left = (getWidth() - width) / 2;
        double scale = (double) width / WIDTH;
        keys.forEach((button, bounds) -> {
            int x = (int) Math.round(bounds.x * scale);
            int right = (int) Math.round((bounds.x + bounds.width) * scale);
            button.setBounds(left + x, bounds.y, right - x, bounds.height);
        });
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        int width = Math.min(getWidth(), WIDTH);
        int left = (getWidth() - width) / 2;
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(KEYBOARD.getImage(), left, 0, width, HEIGHT, this);
            for (AbstractButton button : keys.keySet()) {
                if (button.isSelected() || button.getModel().isPressed()) {
                    paintState(g, button, PRESSED, left, width);
                } else if (button.getModel().isRollover()) {
                    paintState(g, button, HOVERED, left, width);
                }
            }
        } finally {
            g.dispose();
        }
    }

    private void paintState(Graphics2D graphics, AbstractButton button, ImageIcon state, int left, int width) {
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            g.clip(button.getBounds());
            g.drawImage(state.getImage(), left, 0, width, HEIGHT, this);
        } finally {
            g.dispose();
        }
    }

    private static AbstractButton key(GUI gui, XtKeyboardContext input, int scan) {
        AbstractButton button = gui.button("");
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) input.setOverlayKey(scan, true);
            }

            @Override
            public void mouseReleased(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) input.setOverlayKey(scan, false);
            }
        });
        return button;
    }

    private JToggleButton modifier(XtKeyboardContext input, int scan) {
        JToggleButton button = new JToggleButton();
        button.addActionListener(event -> input.setOverlayKey(scan, button.isSelected()));
        modifiers.add(button);
        return button;
    }

    private static ImageIcon loadArtwork(String resource) {
        return Objects.requireNonNull(GUI.loadIcon("keyboard/" + resource, XtKeyboardPanel.class), resource);
    }
}
