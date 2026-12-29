/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh;

import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.device.mits88tap.api.PaperTapeContext;
import net.emustudio.plugins.device.simh.commands.Command;
import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

import static net.emustudio.plugins.device.simh.Commands.COMMANDS_MAP;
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
class PseudoContext implements DeviceContext<Byte>, Command.Control {
    private static final Logger LOGGER = LoggerFactory.getLogger(PseudoContext.class);

    private ByteMemoryContext memory;
    private Context8080 cpu;
    private PaperTapeContext paperTape; // null if not connected

    private Commands lastReadCommand = unknownCmd;
    private Commands lastWriteCommand = unknownCmd;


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

    @Override
    public DeviceContext<Byte> getDevice() {
        return this;
    }

    @Override
    public Optional<PaperTapeContext> getPaperTape() {
        return Optional.ofNullable(paperTape);
    }

    void setPaperTape(PaperTapeContext paperTape) {
        this.paperTape = paperTape;
    }

    void reset() {
        clearCommand();
        COMMANDS_MAP.values().forEach(c -> c.reset(this));
    }


    @Override
    public boolean canRead() {
        return true;
    }

    @Override
    public boolean canWrite() {
        return true;
    }

    // The port is the only address of the device, so the address is not checked
    @Override
    public Byte read(int address) {
        int lastCommandOrdinal = lastReadCommand.ordinal();
        if (!COMMANDS_MAP.containsKey(lastCommandOrdinal)) {
            LOGGER.debug("SIMH: Unknown command ({}) to SIMH pseudo device ignored", lastCommandOrdinal);
            clearCommand();
        } else {
            return COMMANDS_MAP.get(lastReadCommand.ordinal()).read(this);
        }
        return 0;
    }

    @Override
    public void write(int address, Byte data) {
        int lastCommandOrdinal = lastWriteCommand.ordinal();
        if (!COMMANDS_MAP.containsKey(lastCommandOrdinal)) {
            if (!COMMANDS_MAP.containsKey(data & 0xFF)) {
                LOGGER.debug("SIMH: Unknown command ({}) to SIMH pseudo device ignored", data & 0xFF);
            } else {
                lastReadCommand = Commands.fromInt(data & 0xFF);
                lastWriteCommand = lastReadCommand;
                COMMANDS_MAP.get(lastWriteCommand.ordinal()).start(this);
            }
        } else {
            COMMANDS_MAP.get(lastCommandOrdinal).write(data, this);
        }
    }

    @Override
    public Class<Byte> getDataType() {
        return Byte.class;
    }
}
