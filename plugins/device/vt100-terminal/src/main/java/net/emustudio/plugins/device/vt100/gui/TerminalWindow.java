/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100.gui;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.vt100.ContextVt100;
import net.emustudio.plugins.device.vt100.Display;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.StringTokenizer;

public final class TerminalWindow extends DialogBase {
    private static final String ICONS = "/net/emustudio/plugins/device/vt100/gui/icons/";
    private static final ImageIcon IDLE_ICON = GUI.loadIcon(ICONS + "indicator-blue.png", TerminalWindow.class);
    private static final ImageIcon INPUT_REQUESTED_ICON = GUI.loadIcon(ICONS + "indicator-red.png", TerminalWindow.class);
    private static final ImageIcon ASCII_ICON = GUI.loadIcon(ICONS + "ascii.png", TerminalWindow.class);

    private final GUI gui;
    private final Dialogs dialogs;
    private final ContextVt100 context;
    private final DisplayCanvas canvas;
    private final JLabel lblStatus = new JLabel();
    private final JButton btnAscii = new JButton();

    public TerminalWindow(JFrame parent, String title, Display display, ContextVt100 context, Dialogs dialogs, GUI gui) {
        super(parent, title, false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.context = context;
        this.canvas = new DisplayCanvas(display);

        context.setInputRequestListener(requested -> SwingUtilities.invokeLater(() -> showInputRequested(requested)));
        buildContent();
        GUI.addKeyListenerRecursively(this, new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                type(e.getKeyChar());
            }
        });
        setLocationRelativeTo(parent);
    }

    @Override
    protected boolean shouldCloseOnEscape() {
        return false;
    }

    @Override
    protected JComponent initializeComponents() {
        Dimension canvasSize = new Dimension(900, 700);
        canvas.setPreferredSize(canvasSize);
        canvas.setMinimumSize(canvasSize);

        lblStatus.setVerticalAlignment(SwingConstants.TOP);
        showInputRequested(false);

        btnAscii.setIcon(ASCII_ICON);
        btnAscii.setToolTipText("Input by ASCII code");
        btnAscii.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        btnAscii.setVerticalAlignment(SwingConstants.TOP);
        btnAscii.addActionListener(e -> typeAsciiCodes());

        JPanel panelStatus = gui.panel("insets 2 6 2 6", "[20!]6[]push", "[24!]");
        panelStatus.add(lblStatus);
        panelStatus.add(btnAscii);

        JPanel content = gui.panel("insets 0", "[grow]", "[grow]0[]");
        content.add(canvas, "grow, wrap");
        content.add(panelStatus, "growx");
        return content;
    }

    private void showInputRequested(boolean requested) {
        lblStatus.setIcon(requested ? INPUT_REQUESTED_ICON : IDLE_ICON);
        lblStatus.setToolTipText(requested ? "Input requested from keyboard" : "Input not requested");
        btnAscii.setEnabled(requested);
    }

    private void typeAsciiCodes() {
        dialogs.readString("Enter ASCII codes separated with spaces:", "Add ASCII codes", "").ifPresent(codes -> {
            StringTokenizer tokenizer = new StringTokenizer(codes);
            try {
                while (tokenizer.hasMoreTokens()) {
                    type(Numbers.parseRadix(tokenizer.nextToken()));
                }
            } catch (NumberFormatException e) {
                dialogs.showError("Invalid number format in the input: " + e.getMessage(), "Add ASCII codes");
            }
        });
    }

    private void type(int code) {
        if (code >= 0 && code < 0xFF) {
            context.keyPressed((byte) code);
        }
    }
}
