/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
    public void signalNonMaskableInterrupt() {
        cpu.signalNonMaskableInterrupt();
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
