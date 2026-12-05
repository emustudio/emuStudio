/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.cpu.brainduck.BrainCPUContext;
import net.emustudio.plugins.device.vt100.api.ContextVt100;
import net.emustudio.plugins.device.vt100.api.Keyboard;
import net.emustudio.plugins.device.vt100.gui.SettingsDialog;
import net.emustudio.plugins.device.vt100.gui.TerminalWindow;
import net.emustudio.plugins.device.vt100.interaction.Cursor;
import net.emustudio.plugins.device.vt100.interaction.DisplayImpl;
import net.emustudio.plugins.device.vt100.interaction.KeyboardFromFile;
import net.emustudio.plugins.device.vt100.interaction.KeyboardGui;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "VT100 Terminal",
        description = "Emulates a DEC VT100 text terminal with ANSI cursor and screen controls. "
                + "Use it to type into guest programs and view their output. The terminal also supports file-based input and output.",
        documentationUrl = "https://www.emustudio.net/documentation/user/brainduck/terminal"
)
@SuppressWarnings("unused")
public class DeviceImpl extends AbstractPlugin implements Device {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);

    private final TerminalSettings terminalSettings;
    private final ContextVt100 context;
    private final Keyboard keyboard;
    private final DisplayImpl display;

    private boolean guiIOset = false;
    private TerminalWindow terminalGUI;

    private SettingsDialog settingsDialog;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.terminalSettings = new TerminalSettings(settings, applicationApi.getDialogs());

        Cursor cursor = new Cursor(terminalSettings.getColumns(), terminalSettings.getRows());
        this.display = new DisplayImpl(cursor, terminalSettings);

        if (terminalSettings.isGuiSupported()) {
            LOGGER.debug("Creating GUI-based keyboard");
            this.keyboard = new KeyboardGui();
        } else {
            LOGGER.debug("Creating file-based keyboard ({})", terminalSettings.getInputPath());
            this.keyboard = new KeyboardFromFile(terminalSettings);
        }
        this.context = new ContextVt100(keyboard);

        applicationApi.getContextPool().register(pluginID, context, DeviceContext.class);
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            BrainCPUContext cpu = applicationApi.getContextPool().get(pluginID, BrainCPUContext.class);
            cpu.attachDevice(context);
        } catch (ContextNotFoundException e) {
            context.setExternalDevice(applicationApi.getContextPool().getDevice(pluginID, Byte.class, Byte.class));
        }
        context.setDisplay(display);
        terminalSettings.addSizeChangedObserver(display::setSize);
        keyboard.process();
    }

    @Override
    public void reset() {
        context.reset();
    }

    @Override
    public void destroy() {
        SettingsDialog dialog = settingsDialog;
        settingsDialog = null;
        if (dialog != null) SwingUtilities.invokeLater(dialog::dispose);
        terminalSettings.destroy();
        keyboard.close();
        if (terminalGUI != null) {
            terminalGUI.dispose();
        }
        display.close();
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!isShowSettingsSupported()) return;
        if (settingsDialog != null && settingsDialog.isDisplayable()) {
            settingsDialog.toFront();
            return;
        }
        settingsDialog = new SettingsDialog(parent, terminalSettings, applicationApi.getDialogs(), applicationApi.getGUI());
        settingsDialog.setVisible(true);
    }

    @Override
    public boolean isShowSettingsSupported() {
        return terminalSettings.isGuiSupported();
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiIOset) {
            terminalGUI.setVisible(true);
        } else if (terminalSettings.isGuiSupported()) {
            terminalGUI = new TerminalWindow(parent, display, applicationApi.getDialogs(), (KeyboardGui) keyboard, applicationApi.getGUI());
            GUI.addKeyListenerRecursively(terminalGUI, (KeyboardGui) keyboard);
            guiIOset = true;
            terminalGUI.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return terminalSettings.isGuiSupported();
    }

}
