/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.adm3a;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.plugins.device.adm3a.api.ContextAdm3A;
import net.emustudio.plugins.device.adm3a.api.Display;
import net.emustudio.plugins.device.adm3a.api.Keyboard;
import net.emustudio.plugins.device.adm3a.gui.SettingsDialog;
import net.emustudio.plugins.device.adm3a.gui.TerminalWindow;
import net.emustudio.plugins.device.adm3a.interaction.Cursor;
import net.emustudio.plugins.device.adm3a.interaction.DisplayImpl;
import net.emustudio.plugins.device.adm3a.interaction.KeyboardFromFile;
import net.emustudio.plugins.device.adm3a.interaction.KeyboardGui;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;

import static net.emustudio.plugins.device.adm3a.gui.DisplayFont.fromTerminalFont;

@PluginRoot(
        type = PLUGIN_TYPE.DEVICE,
        title = "LSI ADM-3A terminal",
        description = "Emulates the Lear Siegler ADM-3A text terminal used by the bundled Altair configurations. "
                + "Use its keyboard and display to interact with guest programs through the serial board. It interprets ADM-3A cursor and screen control codes.",
        documentationUrl = "https://www.emustudio.net/documentation/user/altair8800/adm3a-terminal"
)
public class DeviceImpl extends AbstractPlugin implements Device, TerminalSettings.ChangedObserver {
    private static final Logger LOGGER = LoggerFactory.getLogger(DeviceImpl.class);
    public static final int DEFAULT_COLUMNS = 80;
    public static final int DEFAULT_ROWS = 24;

    private final TerminalSettings terminalSettings;
    private final ContextAdm3A context;
    private final Keyboard keyboard;
    private final Display display;
    private boolean guiIOset = false;
    private TerminalWindow terminalGUI;

    public DeviceImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.terminalSettings = new TerminalSettings(settings, applicationApi.getDialogs());

        Cursor cursor = new Cursor(DEFAULT_COLUMNS, DEFAULT_ROWS);
        this.display = new DisplayImpl(cursor, terminalSettings);

        if (terminalSettings.isGuiSupported()) {
            LOGGER.debug("Creating GUI-based keyboard");
            this.keyboard = new KeyboardGui(cursor);
        } else {
            LOGGER.debug("Creating file-based keyboard ({})", terminalSettings.getInputPath());
            this.keyboard = new KeyboardFromFile(terminalSettings);
        }
        this.context = new ContextAdm3A(terminalSettings::isHalfDuplex);
        this.keyboard.addOnKeyHandler(context::onKeyFromKeyboard);

        applicationApi.getContextPool().register(pluginID, context, DeviceContext.class);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        try {
            // get serial I/O board
            DeviceContext<?> device = applicationApi.getContextPool().get(
                    pluginID, DeviceContext.class, terminalSettings.getDeviceIndex()
            );
            if (device.getDataType() != Byte.class) {
                throw new PluginInitializationException(
                        "Unexpected device data type. Expected Byte but was: " + device.getDataType()
                );
            }
            @SuppressWarnings("unchecked")
            DeviceContext<Byte> byteDevice = (DeviceContext<Byte>) device;
            context.setExternalDevice(byteDevice);
            context.setDisplay(display);
        } catch (ContextNotFoundException e) {
            LOGGER.warn("The terminal is not connected to any I/O device.", e);
        }
        terminalSettings.addChangedObserver(this);
    }

    @Override
    public void showGUI(JFrame parent) {
        if (guiIOset) {
            terminalGUI.setVisible(true);
        } else if (terminalSettings.isGuiSupported()) {
            terminalGUI = new TerminalWindow(parent, display, fromTerminalFont(terminalSettings.getFont()));
            terminalGUI.setAlwaysOnTop(terminalSettings.isAlwaysOnTop());
            GUI.addKeyListenerRecursively(terminalGUI, (KeyboardGui) keyboard);
            terminalGUI.startPainting();
            guiIOset = true;
            terminalGUI.setVisible(true);
        }
    }

    @Override
    public boolean isGuiSupported() {
        return terminalSettings.isGuiSupported();
    }

    @Override
    public void reset() {
        if (terminalGUI != null) {
            terminalGUI.clearScreen();
        }
        keyboard.process();
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public void destroy() {
        terminalSettings.removeChangedObserver(this);
        if (terminalGUI != null) {
            terminalGUI.destroy();
        }
        keyboard.close();
        try {
            display.close();
        } catch (Exception e) {
            LOGGER.error("Could not close ADM-3A display", e);
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (isShowSettingsSupported()) {
            new SettingsDialog(parent, terminalSettings, terminalGUI, applicationApi.getDialogs(), applicationApi.getGUI()).setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return terminalSettings.isGuiSupported();
    }

    @Override
    public void settingsChanged() {
        if (terminalGUI != null) {
            terminalGUI.setAlwaysOnTop(terminalSettings.isAlwaysOnTop());
        }
    }

}
