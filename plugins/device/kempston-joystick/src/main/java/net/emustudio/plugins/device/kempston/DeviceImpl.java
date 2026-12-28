/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.kempston;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.ui.Key;
import net.emustudio.plugins.device.kempston.gui.JoystickWindow;
import net.emustudio.plugins.device.zxspectrum.bus.api.ZxSpectrumBus;
import net.jcip.annotations.ThreadSafe;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

/**
 * Kempston joystick interface. The user presses keys in the window of the ULA, or in the window of the joystick.
 */
@ThreadSafe
public class DeviceImpl extends AbstractPlugin implements Device {
    public static final String UP_KEY = "up_key";
    public static final String DOWN_KEY = "down_key";
    public static final String LEFT_KEY = "left_key";
    public static final String RIGHT_KEY = "right_key";
    public static final String FIRE_KEY = "fire_key";
    private static final Path INPUT_DEVICES = Path.of("/dev/input");

    private volatile ZxSpectrumBus bus;
    private volatile KempstonJoystick joystick;
    private volatile LinuxGamepad gamepad; // null if it is not used

    private JoystickWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        ZxSpectrumBus newBus = applicationApi.getContextPool().getOrThrow(ZxSpectrumBus.class);
        Map<Key.Code, Integer> keys = new EnumMap<>(Key.Code.class);
        addKey(keys, UP_KEY, Key.Code.UP, KempstonJoystick.UP);
        addKey(keys, DOWN_KEY, Key.Code.DOWN, KempstonJoystick.DOWN);
        addKey(keys, LEFT_KEY, Key.Code.LEFT, KempstonJoystick.LEFT);
        addKey(keys, RIGHT_KEY, Key.Code.RIGHT, KempstonJoystick.RIGHT);
        addKey(keys, FIRE_KEY, Key.Code.SPACE, KempstonJoystick.FIRE);

        LinuxGamepad pad = applicationApi.getRunMode().isGui() && LinuxGamepad.isSupported()
                ? new LinuxGamepad(INPUT_DEVICES)
                : null;
        gamepad = pad;
        joystick = new KempstonJoystick(keys, pad == null ? () -> 0 : pad::getState, newBus::isRomOverlaid);
        bus = newBus;
        newBus.attachDevice(KempstonJoystick.PORT, joystick);
        newBus.setJoystickKeys(joystick);
    }

    private void addKey(Map<Key.Code, Integer> keys, String setting, Key.Code defaultKey, int bit)
            throws PluginInitializationException {
        String name = settings.getString(setting).orElse(defaultKey.toString());
        Key.Code key = Arrays.stream(Key.Code.values())
                .filter(code -> code.toString().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new PluginInitializationException(setting + ": unknown key '" + name + "'"));
        keys.merge(key, bit, (a, b) -> a | b);
    }

    @Override
    public void reset() {
        // the joystick has no state
    }

    @Override
    public void destroy() {
        ZxSpectrumBus current = bus;
        if (current != null) {
            bus = null;
            current.setJoystickKeys(null);
            current.detachDevice(KempstonJoystick.PORT, joystick);
            if (gamepad != null) {
                gamepad.close();
            }
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return applicationApi.getRunMode().isGui();
    }

    @Override
    public void showGUI() {
        if (bus == null || !isGuiSupported()) {
            return;
        }
        if (window == null) {
            window = new JoystickWindow(getDescriptor().getTitle(), applicationApi.getGUI(), joystick);
        }
        window.show();
    }
}
