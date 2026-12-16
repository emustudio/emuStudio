/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo.api;

import net.emustudio.emulib.plugin.Context;

import java.awt.event.KeyEvent;

/**
 * XT keyboard input for a connected display.
 */
public interface XtKeyboardContext extends Context {
    /**
     * Handle a host key press and consume the event if it maps to an XT key.
     */
    void keyPressed(KeyEvent event);

    /**
     * Handle a host key release and consume the event if the key was held.
     */
    void keyReleased(KeyEvent event);

    /**
     * Press or release an on-screen key identified by its XT make code.
     */
    void setOverlayKey(int scanCode, boolean down);

    /**
     * Release all held host and on-screen keys.
     */
    void releaseKeys();
}
