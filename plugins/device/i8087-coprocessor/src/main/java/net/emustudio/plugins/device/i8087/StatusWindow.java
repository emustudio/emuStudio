/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Lamp;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Window;

import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with the register stack of the coprocessor, and below it the meaning of its control and status words.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 150;
    private static final int GROUP_GAP = 18;
    private static final int COLUMN_GAP = 48;
    // In the order of their bits, which are the same in the control and status word
    private static final String[] EXCEPTIONS = {
            "Invalid operation", "Denormal operand", "Division by zero", "Overflow", "Underflow", "Precision"
    };
    private static final String[] PRECISIONS = {"24 bits", "Reserved", "53 bits", "64 bits"};
    private static final String[] ROUNDINGS = {"To nearest", "Down", "Up", "Toward zero"};

    private final NumericCoprocessor coprocessor;
    private final Window window;
    private final Table table;

    private final Lamp[] exceptions = new Lamp[EXCEPTIONS.length];
    private final Label[] masks = new Label[EXCEPTIONS.length];

    private final Label control;
    private final Label precision;
    private final Label rounding;
    private final Label infinity;
    private final Label interrupts;

    private final Label status;
    private final Label conditions;
    private final Label top;
    private final Label tags;
    private final Lamp busy;
    private final Lamp interrupt;

    private volatile NumericCoprocessor.Snapshot snapshot;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, NumericCoprocessor coprocessor) {
        this.coprocessor = Objects.requireNonNull(coprocessor);
        this.snapshot = coprocessor.snapshot();
        this.window = gui.window(title);

        if (!coprocessor.isInstalled()) {
            window.label("Not installed (see the settings)").style(Style.WARNING);
        }
        Panel content = window.column().gap(GROUP_GAP).enabled(coprocessor.isInstalled()).grow();
        table = content.table(new StackTableModel(() -> snapshot)).wholeRows().grow();
        Panel groups = content.row().gap(COLUMN_GAP);

        Panel exceptionGroup = groups.grid(2);
        exceptionGroup.label("Exceptions").style(Style.BOLD);
        exceptionGroup.label(" ");
        for (int i = 0; i < EXCEPTIONS.length; i++) {
            exceptions[i] = exceptionGroup.lamp(EXCEPTIONS[i]).style(Style.ERROR);
            masks[i] = exceptionGroup.label("").style(Style.MUTED);
        }

        Panel controlGroup = groups.grid(2);
        control = register(controlGroup, "Control");
        precision = value(controlGroup, "Precision");
        rounding = value(controlGroup, "Rounding");
        infinity = value(controlGroup, "Infinity");
        interrupts = value(controlGroup, "Interrupts");

        Panel statusGroup = groups.grid(2);
        status = register(statusGroup, "Status");
        conditions = value(statusGroup, "C3 C2 C1 C0").style(Style.MONOSPACE);
        top = value(statusGroup, "Top").style(Style.MONOSPACE);
        tags = value(statusGroup, "Tags").style(Style.MONOSPACE);
        busy = statusGroup.lamp("Busy");
        statusGroup.label(" ");
        interrupt = statusGroup.lamp("Interrupt").tooltip("The coprocessor requests an interrupt");

        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        refresh();
        window.show();
        if (refreshing == null) {
            refreshing = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "i8087-status");
                thread.setDaemon(true);
                return thread;
            });
            refreshing.scheduleWithFixedDelay(this::refresh, REFRESH_MILLIS, REFRESH_MILLIS, TimeUnit.MILLISECONDS);
        }
    }

    private void closed() {
        if (refreshing != null) {
            refreshing.shutdownNow();
            refreshing = null;
        }
    }

    private void refresh() {
        NumericCoprocessor.Snapshot current = coprocessor.snapshot();
        snapshot = current;
        table.update();

        for (int i = 0; i < EXCEPTIONS.length; i++) {
            exceptions[i].on(isSet(current.status, i));
            masks[i].text(isSet(current.control, i) ? "Masked" : "Unmasked");
        }

        control.text(Numbers.formatHex(current.control, 16));
        precision.text(PRECISIONS[current.control >>> 8 & 3]);
        rounding.text(ROUNDINGS[current.control >>> 10 & 3]);
        infinity.text(isSet(current.control, 12) ? "Affine" : "Projective");
        interrupts.text(isSet(current.control, 7) ? "Masked" : "Unmasked");

        status.text(Numbers.formatHex(current.status, 16));
        conditions.text(bit(current.status, 14) + " " + bit(current.status, 10) + " "
                + bit(current.status, 9) + " " + bit(current.status, 8));
        top.text(String.valueOf(current.top));
        tags.text(Numbers.formatHex(current.tags, 16));
        busy.on(current.busy());
        interrupt.on(current.interrupt);
    }

    private static Label register(Panel grid, String name) {
        grid.label(name).style(Style.BOLD);
        return grid.label("").style(Style.MONOSPACE);
    }

    private static Label value(Panel grid, String name) {
        grid.label(name);
        return grid.label("");
    }

    private static boolean isSet(int word, int bit) {
        return bit(word, bit) != 0;
    }

    private static int bit(int word, int bit) {
        return word >>> bit & 1;
    }
}
