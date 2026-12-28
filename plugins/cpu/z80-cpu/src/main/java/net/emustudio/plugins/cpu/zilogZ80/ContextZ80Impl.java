/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;

import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceArray;

@ThreadSafe
final class ContextZ80Impl extends AbstractCPUContext implements ContextZ80 {
    private static final Logger LOGGER = LoggerFactory.getLogger(ContextZ80Impl.class);
    private static final int PORTS = 256;

    private final CpuImpl cpu;
    private final AtomicReferenceArray<Port> ports = new AtomicReferenceArray<>(PORTS);

    ContextZ80Impl(CpuImpl cpu) {
        super(cpu);
        this.cpu = cpu;
    }

    @Override
    public Decoder getDecoder() {
        return cpu.getDecoder();
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Byte> device) {
        checkPort(port);
        Port attached = new Port(Objects.requireNonNull(device));
        if (ports.compareAndSet(port, null, attached)) {
            LOGGER.debug("Device {} is attached to port {}", device, port);
            return true;
        }
        LOGGER.debug("Device {} cannot be attached to port {}, it is taken by {}", device, port, ports.get(port).device);
        return false;
    }

    @Override
    public void detachDevice(int port) {
        checkPort(port);
        if (ports.getAndSet(port, null) != null) {
            LOGGER.debug("Device is detached from port {}", port);
        }
    }

    @Override
    public void signalInterrupt(byte[] data) {
        cpu.signalInterrupt(data);
    }

    @Override
    public void cancelInterrupt() {
        cpu.cancelInterrupt();
    }

    @Override
    public void signalNonMaskableInterrupt() {
        cpu.signalNonMaskableInterrupt();
    }

    @Override
    public void addWaitStates(int cycles) {
        cpu.addWaitStates(cycles);
    }

    @Override
    public void setInternalCyclesListener(InternalCyclesListener listener) {
        cpu.setInternalCyclesListener(listener);
    }

    void detachAll() {
        for (int port = 0; port < PORTS; port++) {
            ports.set(port, null);
        }
    }

    byte read(int address) {
        Port attached = ports.get(address & 0xFF);
        return (attached == null || !attached.readable) ? (byte) 0xFF : attached.device.read(address);
    }

    void write(int address, byte value) {
        Port attached = ports.get(address & 0xFF);
        if (attached != null && attached.writable) {
            attached.device.write(address, value);
        }
    }

    private static void checkPort(int port) {
        if (port < 0 || port >= PORTS) {
            throw new IllegalArgumentException("Port must be 0 - 255: " + port);
        }
    }

    private static final class Port {
        final DeviceContext<Byte> device;
        final boolean readable;
        final boolean writable;

        Port(DeviceContext<Byte> device) {
            this.device = device;
            this.readable = device.canRead();
            this.writable = device.canWrite();
        }
    }
}
