/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.device.simh.CpmUtils;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

import static net.emustudio.plugins.device.simh.CpmUtils.cpmCommandLine;

/**
 * Puts a tape to the paper tape device. The CP/M command line has the host file name. The program reads the result then:
 * 0 if the tape was attached, 1 if not.
 */
abstract class AttachTape implements Command {
    private int lastStatus;

    @Override
    public final void reset(Control control) {
        lastStatus = 0;
    }

    @Override
    public final byte read(Control control) {
        byte result = (byte) lastStatus;
        control.clearCommand();
        return result;
    }

    @Override
    public final void start(Control control) {
        lastStatus = 1;
        PaperTapeContext tape = control.getPaperTape().orElse(null);
        if (tape != null) {
            try {
                attach(tape, readPath(control));
                lastStatus = 0;
            } catch (IOException | InvalidPathException ignored) {
                // The program gets the status
            }
        }
        control.clearWriteCommand();
    }

    protected abstract void attach(PaperTapeContext tape, Path path) throws IOException;

    private static Path readPath(Control control) {
        CpmUtils.readCPMCommandLine(control.getMemory());
        String line = String.valueOf(cpmCommandLine);
        return Path.of(line.substring(0, line.indexOf(0)));
    }
}
