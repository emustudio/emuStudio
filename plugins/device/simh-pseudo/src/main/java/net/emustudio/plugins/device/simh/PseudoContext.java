/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.CpuClockControl;
import net.emustudio.plugins.device.simh.commands.Command;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

import java.util.Map;

import static net.emustudio.plugins.device.simh.Commands.unknownCmd;

/**
 * SIMH PseudoContext
 * <p>
 * Z80 or 8080 programs communicate with the SIMH pseudo device via port 0xfe.
 * The following principles apply:
 * <p>
 * 1)  For commands that do not require parameters and do not return results
 * ld  a,<cmd>
 * out (0feh),a
 * Special case is the reset command which needs to be send 128 times to make
 * sure that the internal state is properly reset.
 * <p>
 * 2)  For commands that require parameters and do not return results
 * ld  a,<cmd>
 * out (0feh),a
 * ld  a,<p1>
 * out (0feh),a
 * ld  a,<p2>
 * out (0feh),a
 * ...
 * Note: The calling program must send all parameter bytes. Otherwise
 * the pseudo device is left in an undefined state.
 * <p>
 * 3)  For commands that do not require parameters and return results
 * ld  a,<cmd>
 * out (0feh),a
 * in  a,(0feh)    ; <A> contains first byte of result
 * in  a,(0feh)    ; <A> contains second byte of result
 * ...
 * Note: The calling program must request all bytes of the result. Otherwise
 * the pseudo device is left in an undefined state.
 * <p>
 * 4)  Commands requiring parameters and returning results do not exist currently.
 */
class PseudoContext implements DeviceContext<Integer, Integer>, Command.Control {
    @Override public Class<Integer> getReadType() { return Integer.class; }
    @Override public Class<Integer> getWriteType() { return Integer.class; }

    private ByteMemoryContext memory;
    private Context8080 cpu;
    private CpuClockControl cpuClockControl;
    private PaperTapeContext paperTape;

    private Commands lastReadCommand = unknownCmd;
    private Commands lastWriteCommand = unknownCmd;
    private final Map<Integer, Command> commands = Commands.forDevice(frequency -> cpuClockControl.setCPUFrequency(frequency));


    @Override
    public void clearCommand() {
        lastReadCommand = unknownCmd;
        lastWriteCommand = unknownCmd;
    }

    @Override
    public void clearReadCommand() {
        lastReadCommand = unknownCmd;
    }

    @Override
    public void clearWriteCommand() {
        lastWriteCommand = unknownCmd;
    }

    @Override
    public ByteMemoryContext getMemory() {
        return memory;
    }

    void setMemory(ByteMemoryContext mem) {
        this.memory = mem;
    }

    @Override
    public Context8080 getCpu() {
        return cpu;
    }

    void setCpu(Context8080 cpu) {
        this.cpu = cpu;
    }

    void setCpuClockControl(CpuClockControl cpuClockControl) {
        this.cpuClockControl = cpuClockControl;
    }

    @Override
    public PaperTapeContext getPaperTape() {
        return paperTape;
    }

    void setPaperTape(PaperTapeContext paperTape) {
        this.paperTape = paperTape;
    }

    void reset() {
        clearCommand();
        commands.values().forEach(c -> c.reset(this));
    }


    @Override
    public Integer readData(int portAddress) {
        int lastCommandOrdinal = lastReadCommand.ordinal();
        if (!commands.containsKey(lastCommandOrdinal)) {
            consoleOutput().printf("SIMH: Unknown command (%d) to SIMH pseudo device ignored.\n", lastCommandOrdinal);
            clearCommand();
        } else {
            return commands.get(lastReadCommand.ordinal()).read(this) & 0xFF;
        }
        return 0;
    }

    @Override
    public void writeData(int portAddress, Integer data) {
        int lastCommandOrdinal = lastWriteCommand.ordinal();
        if (!commands.containsKey(lastCommandOrdinal)) {
            if (!commands.containsKey(data & 0xFF)) {
                consoleOutput().printf("SIMH: Unknown command (%d) to SIMH pseudo device ignored.\n", data);
            } else {
                lastReadCommand = Commands.fromInt(data.byteValue());
                lastWriteCommand = lastReadCommand;
                commands.get(lastWriteCommand.ordinal()).start(this);
            }
        } else {
            commands.get(lastCommandOrdinal).write(data.byteValue(), this);
        }
    }

    @Override
    public String getName() {
        return "SIMH-pseudo context";
    }
}
