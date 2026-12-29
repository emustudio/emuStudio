/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.ui.KeyListener;

import java.util.Set;

/**
 * XT keyboard which gets keys from a display. The {@link KeyListener} passes keys of the host; when the display loses the
 * focus, it releases only those.
 */
public interface XtKeyboardContext extends Context, KeyListener {

    /**
     * Presses or releases an on-screen key.
     *
     * @param scanCode XT make code
     * @param down     true if the key is pressed
     */
    void setOverlayKey(int scanCode, boolean down);

    /**
     * Returns keys which are held on the keyboard of the host.
     *
     * @return their XT make codes
     */
    Set<Integer> getHostKeys();

    /**
     * Releases all held host and on-screen keys.
     */
    void releaseKeys();
}
