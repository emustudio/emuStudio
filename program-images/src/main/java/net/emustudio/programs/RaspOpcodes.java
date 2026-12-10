/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.programs;

public final class RaspOpcodes {
    public static final int READ = 1;
    public static final int JMP = 15;
    public static final int JZ = 16;
    public static final int JGTZ = 17;
    public static final int HALT = 18;

    private RaspOpcodes() {
    }
}
