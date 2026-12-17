/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.kempston.KempstonJoystick.Control;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.EnumMap;
import java.util.Map;

final class SettingsDialog extends DialogBase {
    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsDialog.class);

    private final KempstonJoystick joystick;
    private final GUI gui;
    private final Dialogs dialogs;

    SettingsDialog(Window parent, KempstonJoystick joystick, GUI gui, Dialogs dialogs) {
        super(parent, "Kempston Joystick Settings", false);
        this.joystick = joystick;
        this.gui = gui;
        this.dialogs = dialogs;
        buildContent();
    }

    @Override
    protected JComponent initializeComponents() {
        JPanel panel = gui.panel("insets dialog, wrap 2", "[][grow]", "");
        panel.add(gui.label("Select a field, then press a key."), "span");
        Map<Control, Integer> bindings = new EnumMap<>(Control.class);
        for (Control control : Control.values()) {
            int key = joystick.getKey(control);
            bindings.put(control, key);
            JTextField field = gui.textField(KeyEvent.getKeyText(key), 12);
            field.setEditable(false);
            field.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent event) {
                    if (event.getKeyCode() != KeyEvent.VK_UNDEFINED) {
                        bindings.put(control, event.getKeyCode());
                        field.setText(KeyEvent.getKeyText(event.getKeyCode()));
                        event.consume();
                    }
                }
            });
            JLabel label = gui.label(control.label());
            label.setLabelFor(field);
            panel.add(label);
            panel.add(field, "growx");
        }

        JButton ok = gui.buttonMakePrimary(gui.button(UIManager.getString("OptionPane.okButtonText")));
        JButton cancel = gui.button(UIManager.getString("OptionPane.cancelButtonText"));
        ok.addActionListener(event -> {
            dispose();
            try {
                joystick.setKeys(bindings);
            } catch (CannotUpdateSettingException e) {
                LOGGER.error("Could not save Kempston key bindings", e);
                dialogs.showError("Could not save Kempston key bindings.", getTitle());
            }
        });
        cancel.addActionListener(event -> dispose());
        getRootPane().setDefaultButton(ok);
        JPanel buttons = gui.panel("insets 0", "[]rel[]", "");
        buttons.add(ok);
        buttons.add(cancel);
        panel.add(buttons, "span, align right, gaptop 8");
        return panel;
    }
}
