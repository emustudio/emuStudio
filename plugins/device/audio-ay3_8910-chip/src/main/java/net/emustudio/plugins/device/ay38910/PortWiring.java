/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.plugins.device.zxspectrum.bus.api.ModelProfile;
import net.jcip.annotations.Immutable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Ports of the chip. Computers do not decode all bits of the address, so each port has many aliases.
 */
@Immutable
class PortWiring {
    static final String PORT_WIRING = "port_wiring";
    static final String SELECT_PORT = "select_port";
    static final String DATA_PORT = "data_port";
    static final String READ_PORTS = "read_ports";
    static final String PORT_MASK = "port_mask";

    static final PortWiring SPECTRUM = new PortWiring(0xFFFD, 0xBFFD, List.of(0xFFFD), 0xC002);
    static final PortWiring AMSTRAD = new PortWiring(0xFFFD, 0xBFFD, List.of(0xFFFD, 0xBFFD), 0xC002);
    static final PortWiring TIMEX = new PortWiring(0xF5, 0xF6, List.of(0xF6), 0xFF);

    private final int selectPort;
    private final int dataPort;
    private final List<Integer> readPorts;
    private final int mask;

    PortWiring(int selectPort, int dataPort, List<Integer> readPorts, int mask) {
        this.selectPort = selectPort;
        this.dataPort = dataPort;
        this.readPorts = List.copyOf(readPorts);
        this.mask = mask;
    }

    /**
     * Loads the ports from settings.
     *
     * @param settings settings of the plugin
     * @param profile  model of the computer
     * @return ports
     * @throws PluginInitializationException if the settings are not valid
     */
    static PortWiring load(PluginSettings settings, ModelProfile profile) throws PluginInitializationException {
        String name = settings.getString(PORT_WIRING).orElse("automatic");
        switch (name) {
            case "automatic":
                return forModel(profile);
            case "spectrum":
                return SPECTRUM;
            case "amstrad":
                return AMSTRAD;
            case "timex":
                return TIMEX;
            case "custom":
                return loadCustom(settings);
            default:
                throw new PluginInitializationException(PORT_WIRING + ": unknown value '" + name + "'");
        }
    }

    boolean isSelect(int port) {
        return matches(port, selectPort, mask);
    }

    boolean isData(int port) {
        return matches(port, dataPort, mask);
    }

    boolean isRead(int port) {
        return isRead(port, mask);
    }

    /**
     * Tells whether some port with given low byte belongs to the chip.
     *
     * @param lowByte low byte of the port, 0 - 255
     * @return true if it does
     */
    boolean usesLowByte(int lowByte) {
        int lowMask = mask & 0xFF;
        return matches(lowByte, selectPort, lowMask) || matches(lowByte, dataPort, lowMask) || isRead(lowByte, lowMask);
    }

    private boolean isRead(int port, int mask) {
        for (int readPort : readPorts) {
            if (matches(port, readPort, mask)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(int address, int port, int mask) {
        return ((address ^ port) & mask) == 0;
    }

    private static PortWiring forModel(ModelProfile profile) {
        switch (profile.paging) {
            case AMSTRAD:
                return AMSTRAD;
            case TIMEX:
                return TIMEX;
            default:
                return SPECTRUM;
        }
    }

    private static PortWiring loadCustom(PluginSettings settings) throws PluginInitializationException {
        List<Integer> readPorts = new ArrayList<>();
        Optional<List<String>> values = settings.getList(READ_PORTS, String.class);
        if (values.isPresent()) {
            for (String value : values.get()) {
                readPorts.add(parse(READ_PORTS, value));
            }
        } else {
            readPorts.addAll(SPECTRUM.readPorts);
        }
        PortWiring wiring = new PortWiring(
                loadPort(settings, SELECT_PORT, SPECTRUM.selectPort),
                loadPort(settings, DATA_PORT, SPECTRUM.dataPort),
                readPorts,
                loadPort(settings, PORT_MASK, SPECTRUM.mask));
        if (wiring.isSelect(wiring.dataPort)) {
            throw new PluginInitializationException(
                    PORT_MASK + ": " + SELECT_PORT + " and " + DATA_PORT + " are the same under this mask");
        }
        return wiring;
    }

    private static int loadPort(PluginSettings settings, String setting, int defaultValue)
            throws PluginInitializationException {
        Optional<String> value = settings.getString(setting);
        return value.isPresent() ? parse(setting, value.get()) : defaultValue;
    }

    private static int parse(String setting, String value) throws PluginInitializationException {
        String digits = value.strip().replaceFirst("^0[xX]", "");
        if (!digits.matches("[0-9a-fA-F]{1,4}")) {
            throw new PluginInitializationException(
                    setting + ": '" + value + "' is not a hexadecimal number 0 - FFFF");
        }
        return Integer.parseInt(digits, 16);
    }
}
