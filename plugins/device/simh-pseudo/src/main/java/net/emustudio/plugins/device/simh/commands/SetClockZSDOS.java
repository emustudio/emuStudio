/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.simh.commands;

import net.emustudio.plugins.memory.bytemem.api.ByteMemoryContext;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static net.emustudio.emulib.number.Numbers.bcd2bin;

public class SetClockZSDOS implements Command {
    public final static SetClockZSDOS INS = new SetClockZSDOS();
    public long ClockZSDOSDelta = 0; // delta between real clock and Altair clock
    private int setClockZSDOSPos = 0; // determines state for receiving address of parameter block
    private int setClockZSDOSAdr = 0; // address in M of 6 byte parameter block for setting time

    @Override
    public void reset(Control control) {
        ClockZSDOSDelta = 0;
        setClockZSDOSPos = 0;
    }

    @Override
    public void write(byte data, Control control) {
        if (setClockZSDOSPos == 0) {
            setClockZSDOSAdr = data & 0xFF;
            setClockZSDOSPos = 1;
        } else {
            setClockZSDOSAdr |= (data & 0xFF) << 8;
            setClockZSDOS(control.getMemory());
            setClockZSDOSPos = 0;
            control.clearCommand();
        }
    }

    @Override
    public void start(Control control) {
        setClockZSDOSPos = 0;
        control.clearReadCommand();
    }

    /* setClockZSDOSAdr points to 6 byte block in M: YY MM DD HH MM SS in BCD notation */
    private void setClockZSDOS(ByteMemoryContext mem) {
        int year = bcd2bin(mem.read(setClockZSDOSAdr));
        int tm_year = (year < 50 ? year + 100 : year) + 1900;
        int tm_mon = bcd2bin(mem.read(setClockZSDOSAdr + 1));
        int tm_mday = bcd2bin(mem.read(setClockZSDOSAdr + 2));
        int tm_hour = bcd2bin(mem.read(setClockZSDOSAdr + 3));
        int tm_min = bcd2bin(mem.read(setClockZSDOSAdr + 4));
        int tm_sec = bcd2bin(mem.read(setClockZSDOSAdr + 5));

        // Values out of range move to the next or previous unit as in SIMH, e.g. month 0 is the last month of the previous year
        LocalDateTime newTime = LocalDateTime.of(tm_year, 1, 1, 0, 0)
                .plusMonths(tm_mon - 1L)
                .plusDays(tm_mday - 1L)
                .plusHours(tm_hour)
                .plusMinutes(tm_min)
                .plusSeconds(tm_sec);
        ClockZSDOSDelta = newTime.toEpochSecond(ZoneOffset.UTC) - LocalDateTime.now().toEpochSecond(ZoneOffset.UTC);
    }
}
