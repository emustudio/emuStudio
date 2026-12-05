/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88sio;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * SIO "unit" is basically a device capable of communicating with:
 * - 8080/Z80 CPU from one side according to the protocol described in 88-SIO manual
 * - Any Byte device from the other side
 * <p>
 * A SIO unit allocates one or two CPU ports (status, data).
 * A device is connected with SIO unit using special port.
 */
public class SioUnit implements AutoCloseable {
    private final SioUnitSettings settings;
    private final UART uart;
    private final ControlChannel controlChannel;
    private final DataChannel dataChannel;
    private final Context8080 cpu;

    private final Map<Integer, DeviceContext<Integer, Integer>> attachedPorts = new LinkedHashMap<>();
    private boolean closed;

    public SioUnit(SioUnitSettings settings, Context8080 cpu) {
        this.settings = Objects.requireNonNull(settings);
        this.cpu = Objects.requireNonNull(cpu);
        this.uart = new UART(cpu, settings);
        this.controlChannel = new ControlChannel(uart);
        this.dataChannel = new DataChannel(settings, uart);
    }

    void reset(boolean guiSupported) {
        uart.reset(guiSupported);
    }

    public UART getUART() {
        return uart;
    }

    public synchronized boolean attach() {
        if (closed) {
            return false;
        }
        detach();
        boolean statusAttached = attach(settings.getStatusPorts(), controlChannel);
        boolean dataAttached = attach(settings.getDataPorts(), dataChannel);
        return statusAttached && dataAttached;
    }

    private boolean attach(List<Integer> ports, DeviceContext<Integer, Integer> channel) {
        boolean allAttached = true;
        for (int port : ports) {
            if (cpu.attachDevice(port, channel)) {
                attachedPorts.put(port, channel);
            } else {
                allAttached = false;
            }
        }
        return allAttached;
    }

    public synchronized void detach() {
        attachedPorts.forEach(cpu::detachDevice);
        attachedPorts.clear();
    }

    @Override
    public synchronized void close() {
        closed = true;
        detach();
    }
}
