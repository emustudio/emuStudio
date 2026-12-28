/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.cpu.ssem;

/**
 * Registers of the CPU for tests in other packages.
 */
public final class CpuAccess {

    private CpuAccess() {
    }

    public static int getAccumulator(CpuImpl cpu) {
        return cpu.getAccumulator();
    }

    public static void setAccumulator(CpuImpl cpu, int value) {
        cpu.setAccumulator(value);
    }

    public static int getInstructionLocation(CpuImpl cpu) {
        return cpu.getInstructionLocation();
    }
}
