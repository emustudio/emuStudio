/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import net.emustudio.plugins.device.ibmxt.api.XtExpansionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class XtExpansionPorts implements XtExpansionContext {
    private volatile List<Range> ranges = List.of();

    @Override
    public String getName() {
        return "PC/XT expansion I/O ports";
    }

    @Override
    public synchronized Attachment attach(int base, int count, PortDevice device) {
        if (base < 0x100 || base > 0xffff || count < 1 || count > 0x10000 - base) {
            throw new IllegalArgumentException("Invalid expansion I/O port range");
        }
        int end = base + count;
        for (Range range : ranges) {
            if (base < range.end && range.base < end) {
                throw new IllegalArgumentException(String.format("I/O port range %04X–%04X is already assigned", base, end - 1));
            }
        }
        Range range = new Range(base, end, Objects.requireNonNull(device));
        var updated = new ArrayList<>(ranges);
        updated.add(range);
        ranges = List.copyOf(updated);
        return () -> detach(range);
    }

    private synchronized void detach(Range range) {
        var updated = new ArrayList<>(ranges);
        updated.remove(range);
        ranges = List.copyOf(updated);
    }

    int read(int port) {
        Range range = find(port);
        return range == null ? 0xff : range.device.read(port - range.base);
    }

    void write(int port, int data) {
        Range range = find(port);
        if (range != null) range.device.write(port - range.base, data);
    }

    void advance(int cycles, int clockKhz) {
        var attached = ranges;
        for (int i = 0; i < attached.size(); i++) {
            attached.get(i).device.advance(cycles, clockKhz);
        }
    }

    private Range find(int port) {
        for (Range range : ranges) {
            if (range.base <= port && port < range.end) return range;
        }
        return null;
    }

    private static final class Range {
        private final int base;
        private final int end;
        private final PortDevice device;

        private Range(int base, int end, PortDevice device) {
            this.base = base;
            this.end = end;
            this.device = device;
        }
    }
}
