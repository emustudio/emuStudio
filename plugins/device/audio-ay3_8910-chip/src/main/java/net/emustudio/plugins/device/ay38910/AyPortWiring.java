/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ay38910;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

public final class AyPortWiring {
    private static final String SETTINGS_KEY = "portWiring";
    public static final int SPECTRUM_SELECT = 0xFFFD;
    public static final int SPECTRUM_DATA = 0xBFFD;

    public enum Preset {
        SINCLAIR("Sinclair ZX Spectrum 128K / grey +2", spectrum(SPECTRUM_SELECT)),
        MELODIK("ZX Spectrum 48K + Didaktik Melodik", SINCLAIR.wiring),
        AMSTRAD("Amstrad ZX Spectrum +2A / +3", spectrum(SPECTRUM_SELECT, SPECTRUM_DATA)),
        TIMEX("Timex Sinclair TS2068", new AyPortWiring(0x00F5, 0x00F6, List.of(0x00F6), 0x00FF));

        private final String label;
        public final AyPortWiring wiring;

        Preset(String label, AyPortWiring wiring) {
            this.label = label;
            this.wiring = wiring;
        }

        @Override
        public String toString() {
            return label;
        }

        private static AyPortWiring spectrum(Integer... readback) {
            return new AyPortWiring(SPECTRUM_SELECT, SPECTRUM_DATA, List.of(readback), 0xC002);
        }
    }

    public enum Field {
        SELECT_PORT("Register-select port"),
        DATA_PORT("Data-write port"),
        READBACK_PORTS("Readback ports"),
        ADDRESS_MASK("Address mask");

        public final String label;

        Field(String label) {
            this.label = label;
        }
    }

    public static final class InvalidWiringException extends IllegalArgumentException {
        public final Field field;

        private InvalidWiringException(Field field, String message) {
            super(message);
            this.field = field;
        }
    }

    private final int selectPort;
    private final int dataPort;
    private final List<Integer> readbackPorts;
    private final int mask;

    private AyPortWiring(int selectPort, int dataPort, List<Integer> readbackPorts, int mask) {
        this.selectPort = selectPort;
        this.dataPort = dataPort;
        this.readbackPorts = List.copyOf(readbackPorts);
        this.mask = mask;
    }

    // Stored as one setting so all four fields are saved together.
    public static AyPortWiring load(PluginSettings settings) {
        List<String> values = settings.getArray(SETTINGS_KEY);
        if (values.isEmpty()) {
            return Preset.SINCLAIR.wiring;
        }
        if (values.size() != 4) {
            throw new IllegalArgumentException("AY port wiring requires four settings fields.");
        }
        return parse(values.get(0), values.get(1), values.get(2), values.get(3));
    }

    public Optional<Preset> matchingPreset() {
        Set<Integer> readback = Set.copyOf(readbackPorts);
        // Sinclair and Melodik share the same wiring. Prefer the first match.
        return Arrays.stream(Preset.values())
                .filter(preset -> preset.wiring.selectPort == selectPort
                        && preset.wiring.dataPort == dataPort
                        && preset.wiring.mask == mask
                        && readback.equals(Set.copyOf(preset.wiring.readbackPorts)))
                .findFirst();
    }

    public void save(PluginSettings settings) {
        if (selectsRegister(dataPort)) {
            throw new InvalidWiringException(Field.ADDRESS_MASK,
                    "The register-select and data-write ports match under this mask. Change the mask or one of the ports.");
        }
        settings.set(SETTINGS_KEY, List.of(selectText(), dataText(), readbackText(), maskText()));
    }

    public static AyPortWiring parse(String select, String data, String readback, String mask) {
        return new AyPortWiring(parseHex(select, Field.SELECT_PORT), parseHex(data, Field.DATA_PORT),
                Arrays.stream(readback.split(",", -1))
                        .map(port -> parseHex(port, Field.READBACK_PORTS)).collect(Collectors.toList()),
                parseHex(mask, Field.ADDRESS_MASK));
    }

    private static int parseHex(String value, Field field) {
        String text = value.strip();
        if (!text.regionMatches(true, 0, "0x", 0, 2)) {
            text = "0x" + text;
        }
        try {
            if (text.length() <= 6) {
                return Numbers.parseRadix(text);
            }
        } catch (NumberFormatException ignored) {
            // Report the field and the format it accepts.
        }
        throw new InvalidWiringException(field, field.label + " accepts up to four hexadecimal digits, such as 0xFFFD.");
    }

    public String selectText() {
        return formatHex(selectPort);
    }

    public String dataText() {
        return formatHex(dataPort);
    }

    public String readbackText() {
        return readbackPorts.stream().map(AyPortWiring::formatHex).collect(Collectors.joining(", "));
    }

    public String maskText() {
        return formatHex(mask);
    }

    private static String formatHex(int port) {
        return "0x" + Numbers.formatHex(port, 4);
    }

    boolean decodesLowPort(int port) {
        int lowMask = mask & 0xFF;
        return matchesWrite(port, lowMask) || matchesReadback(port, lowMask);
    }

    boolean readsRegister(int port) {
        return matchesReadback(port, mask);
    }

    boolean selectsRegister(int port) {
        return matches(port, selectPort, mask);
    }

    boolean acceptsWrite(int port) {
        return matchesWrite(port, mask);
    }

    private boolean matchesWrite(int port, int addressMask) {
        return matches(port, selectPort, addressMask) || matches(port, dataPort, addressMask);
    }

    private boolean matchesReadback(int port, int addressMask) {
        for (int readbackPort : readbackPorts) {
            if (matches(port, readbackPort, addressMask)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(int address, int port, int addressMask) {
        return (address & addressMask) == (port & addressMask);
    }
}
