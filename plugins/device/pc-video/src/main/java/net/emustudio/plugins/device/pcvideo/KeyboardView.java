/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcvideo;

import java.util.Set;

/**
 * On-screen keyboard in the window of the display.
 */
interface KeyboardView {

    void visible(boolean visible);

    /**
     * Shows Ctrl, Shift and Alt as released. It does not tell it to the keyboard.
     */
    void clearModifiers();

    /**
     * Shows which keys are held on the keyboard of the host.
     *
     * @param scanCodes XT make codes of all held keys
     */
    void showHostKeys(Set<Integer> scanCodes);
}
