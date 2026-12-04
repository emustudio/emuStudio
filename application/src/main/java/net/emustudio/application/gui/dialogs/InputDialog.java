/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.swing.*;
import java.awt.*;
import java.util.Optional;

/**
 * Simple input dialog extending DialogBase so that ESC properly closes it.
 */
public class InputDialog extends DialogBase {
    private final String message;
    private final JTextField txtInput;
    private final GUI gui;
    private String result;

    private InputDialog(Component parent, String message, String title, Object initialValue, GUI gui) {
        super(dialogOwner(parent), title, true);
        this.message = message;
        this.txtInput = new JTextField(String.valueOf(initialValue), 20);
        this.gui = gui;
        setResizable(false);
        buildContent();
    }

    private static Window dialogOwner(Component parent) {
        Window owner = parent == null || parent instanceof Window
                ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        // A closed prompt can still be active when its caller opens the next prompt.
        while (active != null && !active.isShowing()) {
            active = active.getOwner();
        }
        // An input opened from modal settings must be owned by those settings to receive keyboard focus.
        if (active instanceof Dialog && ((Dialog) active).isModal()) {
            for (Window window = active; window != null; window = window.getOwner()) {
                if (window == owner || owner == null) {
                    return active;
                }
            }
        }
        return owner;
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog", "[grow]", "[]6[]6[]");
        panel.add(gui.label(message), "wrap, gapbottom 5");
        panel.add(txtInput, "growx, wrap, gapbottom 10");

        JButton btnOk = new JButton("OK");
        JButton btnCancel = new JButton("Cancel");
        btnOk.addActionListener(e -> {
            result = txtInput.getText();
            dispose();
        });
        btnCancel.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(btnOk);

        JPanel buttonPanel = gui.panel("insets 0", "push[][]", "[]");
        buttonPanel.add(btnCancel);
        buttonPanel.add(btnOk);
        panel.add(buttonPanel, "growx, align right");

        SwingUtilities.invokeLater(txtInput::selectAll);
        return panel;
    }

    /**
     * Shows an input dialog and returns the user's input, or empty if cancelled/ESC.
     */
    public static Optional<String> showInputDialog(Component parent, String message, String title, Object initialValue, GUI gui) {
        InputDialog dialog = new InputDialog(parent, message, title, initialValue, gui);
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.result);
    }
}
