/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.settings.CannotUpdateSettingException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.ui.components.DialogBase;
import net.emustudio.plugins.device.zxspectrum.ula.gui.DisplayWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

final class KempstonJoystick extends WindowAdapter implements DeviceContext<Integer, Integer> {
    static final int PORT = 0x1F;
    private static final Logger LOGGER = LoggerFactory.getLogger(KempstonJoystick.class);
    private static final Icon JOYSTICK_ICON = GUI.loadIcon("joystick.png", KempstonJoystick.class);

    enum Control {
        RIGHT("Right", 0x01, KeyEvent.VK_RIGHT),
        LEFT("Left", 0x02, KeyEvent.VK_LEFT),
        DOWN("Down", 0x04, KeyEvent.VK_DOWN),
        UP("Up", 0x08, KeyEvent.VK_UP),
        FIRE("Fire", 0x10, KeyEvent.VK_SPACE);

        final String label;
        final int mask;
        private final int defaultKey;

        Control(String label, int mask, int defaultKey) {
            this.label = label;
            this.mask = mask;
            this.defaultKey = defaultKey;
        }

        private String setting() {
            return name().toLowerCase(Locale.ROOT) + "Key";
        }
    }

    private final PluginSettings settings;
    private final Path gamepadDirectory;
    private final Dialogs dialogs;
    private final GUI gui;
    private final Map<Control, Integer> keys = new EnumMap<>(Control.class);
    private volatile int keyboardState;
    private volatile LinuxGamepad gamepad;
    private boolean active;
    private DialogBase bindingsDialog;

    KempstonJoystick(PluginSettings settings, Dialogs dialogs, GUI gui) {
        this(settings, LinuxGamepad.defaultDirectory(), dialogs, gui);
    }

    KempstonJoystick(PluginSettings settings, Path gamepadDirectory) {
        this(settings, gamepadDirectory, null, null);
    }

    private KempstonJoystick(PluginSettings settings, Path gamepadDirectory, Dialogs dialogs, GUI gui) {
        this.settings = settings;
        this.gamepadDirectory = gamepadDirectory;
        this.dialogs = dialogs;
        this.gui = gui;
        for (Control control : Control.values()) {
            keys.put(control, settings.getInt(control.setting()).orElse(control.defaultKey));
        }
    }

    synchronized void setActive(boolean active) {
        if (this.active == active) {
            return;
        }
        this.active = active;
        if (active) {
            if (gamepadDirectory != null) {
                gamepad = new LinuxGamepad(gamepadDirectory);
            }
        } else {
            keyboardState = 0;
            LinuxGamepad previous = gamepad;
            gamepad = null;
            if (previous != null) {
                previous.close();
            }
        }
    }

    synchronized int getKey(Control control) {
        return keys.get(control);
    }

    synchronized void setKeys(Map<Control, Integer> bindings) {
        keyboardState = 0;
        for (Control control : Control.values()) {
            int key = bindings.get(control);
            settings.set(control.setting(), key);
            keys.put(control, key);
        }
    }

    synchronized boolean onKeyEvent(KeyEvent event) {
        boolean pressed = event.getID() == KeyEvent.KEY_PRESSED;
        if (!active || (!pressed && event.getID() != KeyEvent.KEY_RELEASED)) {
            return false;
        }
        int mask = 0;
        for (Control control : Control.values()) {
            if (keys.get(control) == event.getKeyCode()) {
                mask |= control.mask;
            }
        }
        keyboardState = pressed ? keyboardState | mask : keyboardState & ~mask;
        return mask != 0;
    }

    @Override
    public Integer readData(int portAddress) {
        LinuxGamepad pad = gamepad;
        return keyboardState | (pad == null ? 0 : pad.state());
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        // The interface only responds to reads.
    }

    @Override public Class<Integer> getReadType() { return Integer.class; }
    @Override public Class<Integer> getWriteType() { return Integer.class; }
    @Override public String getName() { return "Kempston joystick"; }

    @Override
    public void windowOpened(WindowEvent windowEvent) {
        if (!(windowEvent.getWindow() instanceof DisplayWindow)) {
            return;
        }
        DisplayWindow display = (DisplayWindow) windowEvent.getWindow();
        display.addInputControls(this::onKeyEvent, (toolbar, releaseKeyboard) -> {
            Action toggleJoystick = new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent event) {
                    releaseKeyboard.run();
                    setActive(((AbstractButton) event.getSource()).isSelected() && display.isFocused());
                }
            };
            toggleJoystick.putValue(Action.SMALL_ICON, JOYSTICK_ICON);
            toggleJoystick.putValue(Action.SHORT_DESCRIPTION, "Enable joystick");
            JButton mode = gui.toolbarButton(toggleJoystick);
            mode.setModel(new JToggleButton.ToggleButtonModel());
            mode.addItemListener(event -> toggleJoystick.putValue(Action.SHORT_DESCRIPTION,
                    mode.isSelected() ? "Disable joystick" : "Enable joystick"));
            mode.setFocusable(false);
            display.addWindowFocusListener(new WindowAdapter() {
                @Override
                public void windowGainedFocus(WindowEvent event) {
                    setActive(mode.isSelected());
                }

                @Override
                public void windowLostFocus(WindowEvent event) {
                    setActive(false);
                }
            });
            toolbar.addSeparator();
            toolbar.add(mode);
        });
    }

    @Override
    public void windowClosed(WindowEvent event) {
        setActive(false);
    }

    void showBindings(Window parent) {
        if (bindingsDialog == null || !bindingsDialog.isDisplayable()) {
            bindingsDialog = createBindingsDialog(parent);
        }
        bindingsDialog.setVisible(true);
    }

    private DialogBase createBindingsDialog(Window parent) {
        JPanel panel = gui.panel("insets dialog", "[][grow]", "");
        panel.add(new JLabel("Select a field, then press a key."), "span 2, wrap");
        Map<Control, Integer> bindings = new EnumMap<>(Control.class);
        for (Control control : Control.values()) {
            int currentKey = getKey(control);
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
        String title = "Kempston Joystick Settings";
        return new DialogBase(parent, title, false) {
            {
                buildContent();
            }

            @Override
            protected JComponent initializeComponents() {
                JButton ok = gui.buttonMakePrimary(gui.button(UIManager.getString("OptionPane.okButtonText")));
                JButton cancel = gui.button(UIManager.getString("OptionPane.cancelButtonText"));
                ok.addActionListener(event -> {
                    dispose();
                    try {
                        setKeys(bindings);
                    } catch (CannotUpdateSettingException e) {
                        LOGGER.error("Could not save Kempston key bindings", e);
                        dialogs.showError("Could not save Kempston key bindings.", title);
                    }
                });
                cancel.addActionListener(event -> dispose());
                getRootPane().setDefaultButton(ok);
                JPanel buttons = gui.panel("insets 0", "[]rel[]", "");
                buttons.add(ok);
                buttons.add(cancel);
                panel.add(buttons, "span 2, align right, gaptop 8");
                return panel;
            }
        };
    }

    void closeBindings() {
        if (bindingsDialog != null) bindingsDialog.dispose();
        bindingsDialog = null;
    }
}
