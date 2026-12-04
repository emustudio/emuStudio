/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;

import java.util.LinkedHashMap;
import java.util.Map;

final class TapePorts {
    private static final String STATUS_PORT = "statusPort";
    private static final String DATA_PORT = "dataPort";
    static final TapePorts DEFAULT = new TapePorts(PaperTapeUnit.STATUS_PORT, PaperTapeUnit.DATA_PORT);

    final int status;
    final int data;

    private TapePorts(int status, int data) {
        if (status < 0 || status > 0xFF || data < 0 || data > 0xFF) {
            throw new IllegalArgumentException("CPU port addresses must be between 00h and FFh");
        }
        if (status == data) {
            throw new IllegalArgumentException("Status and data ports must have different addresses");
        }
        this.status = status;
        this.data = data;
    }

    static TapePorts load(PluginSettings settings) {
        return new TapePorts(settings.getInt(STATUS_PORT).orElse(DEFAULT.status),
                settings.getInt(DATA_PORT).orElse(DEFAULT.data));
    }

    static TapePorts parse(String status, String data) {
        return new TapePorts(Numbers.parseRadix(status.strip()), Numbers.parseRadix(data.strip()));
    }

    void save(PluginSettings settings, TapePorts savedPorts) {
        Map<String, Integer> previousValues = new LinkedHashMap<>();
        try {
            if (status != savedPorts.status) {
                setPort(settings, STATUS_PORT, status, previousValues);
            }
            if (data != savedPorts.data) {
                setPort(settings, DATA_PORT, data, previousValues);
            }
        } catch (RuntimeException error) {
            previousValues.forEach((key, value) -> {
                try {
                    settings.set(key, value);
                } catch (RuntimeException rollbackError) {
                    if (rollbackError != error) {
                        error.addSuppressed(rollbackError);
                    }
                }
            });
            throw error;
        }
    }

    private static void setPort(PluginSettings settings, String key, int port, Map<String, Integer> previousValues) {
        previousValues.put(key, settings.getInt(key).orElse(null));
        settings.set(key, port);
    }
}
