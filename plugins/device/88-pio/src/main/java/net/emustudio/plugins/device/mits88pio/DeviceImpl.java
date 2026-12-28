/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88pio;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88pio.api.PioContext;
import net.emustudio.plugins.device.mits88pio.gui.PioWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Parallel boards MITS 88-PIO and 88-4PIO. The setting {@link PioSettings#BOARD_TYPE} selects the board.
 * <p>
 * 88-4PIO is available to devices as {@link PioContext}, 88-PIO as a {@link DeviceContext} of bytes.
 */
public class DeviceImpl extends AbstractPlugin implements Device {
    private final PioSettings pioSettings;
    private final PioUnit unit; // null for 88-4PIO
    private final PioBoard board; // null for 88-PIO
    private final List<Integer> attachedPorts = new ArrayList<>();
    private Context8080 cpu;
    private PioWindow window; // UI thread only

    public DeviceImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        pioSettings = new PioSettings(settings);
        if (pioSettings.isFourPio()) {
            unit = null;
            board = new PioBoard(pioSettings.getBasePort(), pioSettings.getPiaCount());
            applicationApi.getContextPool().register(PioContext.class, board);
        } else {
            unit = new PioUnit(pioSettings.getBasePort());
            board = null;
            applicationApi.getContextPool().register(DeviceContext.class, unit.getPeripheral());
        }
    }

    @Override
    public void initialize() throws PluginInitializationException {
        cpu = applicationApi.getContextPool().getOrThrow(Context8080.class);

        byte[] rst = {(byte) (0xC7 | (pioSettings.getInterruptVector() << 3))};
        Runnable interrupt = () -> cpu.signalInterrupt(rst.clone());
        if (board != null) {
            board.setInterruptHandler(interrupt);
            attach(board, board.getPortCount());
        } else {
            unit.setInterruptHandler(interrupt);
            attach(unit, 2);
        }
    }

    private void attach(DeviceContext<Byte> device, int portCount) throws PluginInitializationException {
        for (int i = 0; i < portCount; i++) {
            int port = pioSettings.getBasePort() + i;
            if (!cpu.attachDevice(port, device)) {
                throw new PluginInitializationException(getDescriptor().getTitle() + " cannot use the port "
                        + Numbers.formatHex(port, 8) + ", another device uses it");
            }
            attachedPorts.add(port);
        }
    }

    @Override
    public void reset() {
        if (board != null) {
            board.reset();
        } else {
            unit.reset();
        }
    }

    @Override
    public void destroy() {
        if (cpu != null) {
            for (int port : attachedPorts) {
                cpu.detachDevice(port);
            }
            attachedPorts.clear();
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = board != null
                    ? PioWindow.of(applicationApi.getGUI(), board, pioSettings)
                    : PioWindow.of(applicationApi.getGUI(), unit, pioSettings);
        }
        window.show();
    }
}
