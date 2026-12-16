/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.ula.api;

import net.emustudio.emulib.plugin.Context;

import java.awt.event.KeyEvent;

/**
 * Host input for a Kempston joystick attached to the display's Spectrum bus.
 */
public interface KempstonInputContext extends Context {
    void setActive(boolean active);

    boolean onKeyEvent(KeyEvent event);
}
