/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80.api;

import net.emustudio.emulib.plugin.Context;

/** Optional memory capability for peripherals that decode the Z80 M1 fetch cycle. */
public interface OpcodeMemory extends Context {
    byte readOpcode(int address);
}
