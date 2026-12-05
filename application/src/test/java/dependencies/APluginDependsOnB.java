/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package dependencies;

import dependencies.hidden.BdependsOnC;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;

public class APluginDependsOnB implements Device {
    private final BdependsOnC b = new BdependsOnC();

    public APluginDependsOnB(long pid, ApplicationApi applicationApi, PluginSettings settings) {

    }

    public void hi() {
        b.hi();
    }

}
