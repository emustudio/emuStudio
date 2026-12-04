/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88tap;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.application.settings.PluginSettings;

final class TapePorts {
    static final String SETTING = "cpuPorts";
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
        return settings.getString(SETTING).map(value -> {
            String[] addresses = value.split(",", -1);
            if (addresses.length != 2) {
                throw new IllegalArgumentException("cpuPorts must contain a status address and a data address");
            }
            return parse(addresses[0], addresses[1]);
        }).orElse(DEFAULT);
    }

    static TapePorts parse(String status, String data) {
        return new TapePorts(Numbers.parseRadix(status.strip()), Numbers.parseRadix(data.strip()));
    }

    String settingValue() {
        return String.format("0x%02X,0x%02X", status, data);
    }
}
