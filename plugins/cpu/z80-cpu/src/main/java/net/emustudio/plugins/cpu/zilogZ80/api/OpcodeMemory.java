/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80.api;

/** Optional memory capability for peripherals that decode the Z80 M1 fetch cycle. */
public interface OpcodeMemory {
    byte readOpcode(int address);
}
