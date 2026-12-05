/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.device.kempston.KempstonJoystick.Control;
import net.emustudio.plugins.device.zxspectrum.ula.api.SpectrumInputAccessory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.Component;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.EnumMap;
import java.util.Map;

final class KempstonControls implements SpectrumInputAccessory, DeviceContext<Integer, Integer> {
    private static final Logger LOGGER = LoggerFactory.getLogger(KempstonControls.class);

    private final KempstonJoystick joystick;
    private final Dialogs dialogs;
    private final GUI gui;

    KempstonControls(KempstonJoystick joystick, Dialogs dialogs, GUI gui) {
        this.joystick = joystick;
        this.dialogs = dialogs;
        this.gui = gui;
    }

    @Override public Integer readData(int portAddress) { return joystick.readData(portAddress); }
    @Override public void writeData(int portAddress, Integer data) { joystick.writeData(portAddress, data); }
    @Override public Class<Integer> getReadType() { return joystick.getReadType(); }
    @Override public Class<Integer> getWriteType() { return joystick.getWriteType(); }
    @Override public String getName() { return joystick.getName(); }

    @Override
    public void addControls(Window display, JToolBar toolbar, Runnable releaseKeyboard) {
        JToggleButton mode = new JToggleButton("Kempston");
        mode.setToolTipText("Toggle between Kempston joystick and Spectrum keyboard input");
        mode.setFocusable(false);
        mode.addActionListener(event -> {
            releaseKeyboard.run();
            joystick.setActive(mode.isSelected() && display.isFocused());
        });
        display.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(WindowEvent event) {
                joystick.setActive(mode.isSelected());
            }

            @Override
            public void windowLostFocus(WindowEvent event) {
                releaseInput();
            }
        });
        JButton bindKeys = new JButton("Bind keys…");
        bindKeys.setToolTipText("Change Kempston joystick keys");
        bindKeys.setFocusable(false);
        bindKeys.addActionListener(event -> showBindings(display));
        toolbar.addSeparator();
        toolbar.add(mode);
        toolbar.add(bindKeys);
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        return joystick.onKeyEvent(event);
    }

    @Override
    public void releaseInput() {
        joystick.setActive(false);
    }

    void showBindings(Component parent) {
        JPanel panel = gui.panel("insets 0", "[][grow]", "");
        panel.add(new JLabel("Select a field, then press a key."), "span 2, wrap");
        Map<Control, Integer> bindings = new EnumMap<>(Control.class);
        for (Control control : Control.values()) {
            int currentKey = joystick.getKey(control);
            bindings.put(control, currentKey);
            JTextField field = new JTextField(KeyEvent.getKeyText(currentKey), 12);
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
            JLabel label = new JLabel(control.label);
            label.setLabelFor(field);
            panel.add(label);
            panel.add(field, "growx, wrap");
        }
        if (JOptionPane.showConfirmDialog(parent, panel, "Kempston keys", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try {
                joystick.setKeys(bindings);
            } catch (CannotUpdateSettingException e) {
                LOGGER.error("Could not save Kempston key bindings", e);
                dialogs.showError("Could not save Kempston key bindings.", "Kempston keys");
            }
        }
    }
}
