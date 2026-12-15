/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

public abstract class AbstractCpuPortContext extends AbstractCPUContext implements Context8080 {
    private static final byte NO_DATA = (byte) 0xFF;

    private final ConcurrentMap<Integer, DeviceContext<Integer, Integer>> devices = new ConcurrentHashMap<>();
    private final String cpuName;
    private final Logger logger;
    private boolean startupLogged;

    protected AbstractCpuPortContext(String cpuName, Logger logger) {
        this.cpuName = cpuName;
        this.logger = logger;
    }

    @Override
    public String getName() {
        return cpuName;
    }

    @Override
    public boolean attachDevice(int port, DeviceContext<Integer, Integer> device) {
        DeviceContext<Integer, Integer> owner = devices.putIfAbsent(port, device);
        if (owner != null) {
            logger.warn(portConflictMessage(cpuName, port, device, owner));
            return false;
        }
        logger.debug("[port={},device={}] Device was attached to CPU", port, device.getName());
        return true;
    }

    @Override
    public void detachDevice(int port, DeviceContext<Integer, Integer> device) {
        devices.computeIfPresent(port, (key, current) -> current == device ? null : current);
    }

    protected boolean removeDevice(int port) {
        return devices.remove(port) != null;
    }

    private DeviceContext<Integer, Integer> deviceAt(int portAddress) {
        return devices.get(portAddress & 0xFF);
    }

    public void writeIO(int portAddress, byte data) {
        DeviceContext<Integer, Integer> device = deviceAt(portAddress);
        if (device != null && device.acceptsWrite(portAddress)) {
            device.writeData(portAddress, data & 0xFF);
        }
    }

    public byte readIO(int portAddress) {
        DeviceContext<Integer, Integer> device = deviceAt(portAddress);
        return device != null && device.acceptsRead(portAddress) ? device.readData(portAddress).byteValue() : NO_DATA;
    }

    public void detachAllDevices() {
        devices.clear();
    }

    public synchronized void logStartupPorts() {
        if (!startupLogged) {
            startupLogged = true;
            logger.info("{} I/O ports{}  {}", cpuName, System.lineSeparator(),
                    describePortAssignments(devices, DeviceContext::getName));
        }
    }

    public static String portConflictMessage(String portSpace, int port, DeviceContext<Integer, Integer> requester, DeviceContext<Integer, Integer> owner) {
        return portSpace + " I/O port " + hexPort(port) + " rejected " + requester.getName()
                + ". Current owner is " + owner.getName() + ".";
    }

    public static <T> String describePortAssignments(Map<Integer, T> ports, Function<T, String> ownerName) {
        Map<String, List<Integer>> portsByOwner = new LinkedHashMap<>();
        new TreeMap<>(ports).forEach((port, owner) -> {
            String name = String.valueOf(ownerName.apply(owner));
            portsByOwner.computeIfAbsent(name, key -> new ArrayList<>()).add(port);
        });
        StringJoiner assignments = new StringJoiner(System.lineSeparator() + "  ").setEmptyValue("none");
        portsByOwner.forEach((owner, ownedPorts) -> assignments.add(describePorts(ownedPorts) + " -> " + owner));
        return assignments.toString();
    }

    private static String hexPort(int port) {
        return String.format("0x%02X", port);
    }

    private static String describePorts(List<Integer> ports) {
        int first = ports.get(0);
        int last = ports.get(ports.size() - 1);
        if (ports.size() != last - first + 1 && first >= 0 && last <= 0xFF) {
            int variableBits = 0;
            for (int port : ports) {
                variableBits |= first ^ port;
            }
            // The mask describes the set exactly only when every combination of variable bits is present.
            if (ports.size() == (1 << Integer.bitCount(variableBits))) {
                int mask = 0xFF ^ variableBits;
                return "(port & " + hexPort(mask) + ") == " + hexPort(first & mask);
            }
        }

        StringJoiner ranges = new StringJoiner("/");
        int start = first;
        int previous = first;
        for (int port : ports.subList(1, ports.size())) {
            if (port != previous + 1) {
                ranges.add(describeRange(start, previous));
                start = port;
            }
            previous = port;
        }
        ranges.add(describeRange(start, previous));
        return ranges.toString();
    }

    private static String describeRange(int first, int last) {
        return first == last ? hexPort(first) : hexPort(first) + "–" + hexPort(last);
    }
}
