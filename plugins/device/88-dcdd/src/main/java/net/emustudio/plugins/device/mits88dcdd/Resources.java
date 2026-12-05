/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.plugin.PluginDescriptor;

public class Resources {

    public static String getVersion() {
        return PluginDescriptor.forClass(DeviceImpl.class).map(PluginDescriptor::version).orElse("(unknown)");
    }

    public static String getCopyright() {
        return PluginDescriptor.forClass(DeviceImpl.class).map(PluginDescriptor::copyright).orElse("(unknown)");
    }
}
