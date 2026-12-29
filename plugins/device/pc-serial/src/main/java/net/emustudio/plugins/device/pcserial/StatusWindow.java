/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcserial;

import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.ui.Cell;
import net.emustudio.emulib.ui.Column;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.TableModel;
import net.emustudio.emulib.ui.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;

/**
 * Window with the line parameters and registers of the UART.
 */
final class StatusWindow {
    private static final int REFRESH_MILLIS = 100;
    private static final int MAX_BAUD_RATE = 115200;
    private static final int COLUMN_HEX = 9;
    private static final Register[] REGISTERS = Register.values();
    private static final List<Column> COLUMNS = columns();

    private final Uart8250 uart;
    private final String connectedDevice; // null if there is none
    private final Window window;
    private final Label connection;
    private final Label speed;
    private final Label frame;
    private final Label interrupt;
    private final Table table;
    private volatile Uart8250.Status status;
    private ScheduledExecutorService refreshing; // null if the window is closed

    StatusWindow(String title, GUI gui, Uart8250 uart, DeviceImpl.Port port, String connectedDevice) {
        this.uart = Objects.requireNonNull(uart);
        this.connectedDevice = connectedDevice;
        this.status = uart.snapshot();
        this.window = gui.window(title + " " + port);

        Panel line = window.row().grid(2);
        value(line, "Port").text(Numbers.formatHex(port.base, 12) + ", IRQ " + port.irq);
        connection = value(line, "Connected to");
        speed = value(line, "Speed");
        frame = value(line, "Frame");
        interrupt = value(line, "Pending interrupt");
        table = window.table(new RegistersModel()).wholeRows().grow();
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
                Thread thread = new Thread(runnable, "pc-serial-status");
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
        Uart8250.Status current = uart.snapshot();
        status = current;
        connection.text(current.connected ? connectedDevice : "Nothing");
        speed.text(formatSpeed(current.divisor));
        frame.text(formatFrame(current.lineControl));
        interrupt.text(formatInterrupt(current.interrupt, current.modemControl));
        table.update();
    }

    static String formatSpeed(int divisor) {
        if (divisor == 0) {
            return "Not set";
        }
        return Math.round((double) MAX_BAUD_RATE / divisor) + " Bd (divisor " + divisor + ")";
    }

    static String formatFrame(int lineControl) {
        int dataBits = 5 + (lineControl & 3);
        String stopBits = "1 stop bit";
        if ((lineControl & 4) != 0) {
            stopBits = dataBits == 5 ? "1.5 stop bits" : "2 stop bits";
        }
        return dataBits + " data bits, " + formatParity(lineControl) + " parity, " + stopBits;
    }

    private static String formatParity(int lineControl) {
        if ((lineControl & 0x08) == 0) {
            return "no";
        }
        boolean even = (lineControl & 0x10) != 0;
        boolean stick = (lineControl & 0x20) != 0;
        if (stick) {
            return even ? "space" : "mark";
        }
        return even ? "even" : "odd";
    }

    static String formatInterrupt(int interrupt, int modemControl) {
        if (interrupt == Uart8250.NO_INTERRUPT) {
            return "None";
        }
        String source = formatInterruptSource(interrupt);
        return (modemControl & Uart8250.OUT2) == 0 ? source + " (blocked, OUT2 is 0)" : source;
    }

    private static String formatInterruptSource(int interrupt) {
        switch (interrupt) {
            case Uart8250.LINE_INTERRUPT:
                return "Line status";
            case Uart8250.RECEIVER_INTERRUPT:
                return "Received data";
            case Uart8250.TRANSMITTER_INTERRUPT:
                return "Transmitter empty";
            default:
                return "Modem status";
        }
    }

    private static Label value(Panel panel, String name) {
        panel.label(name).style(Style.MUTED);
        return panel.label("");
    }

    private final class RegistersModel implements TableModel {

        @Override
        public int getRowCount() {
            return REGISTERS.length;
        }

        @Override
        public List<Column> getColumns() {
            return COLUMNS;
        }

        @Override
        public Cell getCell(int row, int column) {
            Register register = REGISTERS[row];
            if (column == 0) {
                return Cell.of(register.title);
            }
            int value = register.value.applyAsInt(status);
            if (column == COLUMN_HEX) {
                return Cell.of(Numbers.formatHex(value, 8));
            }
            int bit = bit(column);
            if (bit >= register.bits.length) {
                return Cell.of("");
            }
            boolean set = (value & (1 << bit)) != 0;
            return Cell.of(register.bits[bit][0])
                    .tooltip(register.bits[bit][1] + ": " + (set ? "1" : "0"))
                    .style(set ? Style.BOLD : Style.MUTED);
        }
    }

    private static List<Column> columns() {
        List<Column> columns = new ArrayList<>();
        columns.add(Column.of("Register").length(16));
        for (int column = 1; column < COLUMN_HEX; column++) {
            columns.add(Column.of("Bit " + bit(column)).length(6));
        }
        columns.add(Column.of("Value").length(5));
        return List.copyOf(columns);
    }

    private static int bit(int column) {
        return COLUMN_HEX - 1 - column;
    }

    private enum Register {
        INTERRUPT_ENABLE("Interrupt enable", status -> status.interruptEnable, new String[][]{
                {"ERBFI", "Interrupt when data is received"},
                {"ETBEI", "Interrupt when the transmitter is empty"},
                {"ELSI", "Interrupt on a line error"},
                {"EDSSI", "Interrupt on a modem status change"}
        }),
        LINE_CONTROL("Line control", status -> status.lineControl, new String[][]{
                {"WLS0", "Number of data bits, lower bit"},
                {"WLS1", "Number of data bits, upper bit"},
                {"STB", "More than 1 stop bit"},
                {"PEN", "Parity enabled"},
                {"EPS", "Even parity"},
                {"STICK", "Constant parity bit"},
                {"BREAK", "Send break"},
                {"DLAB", "Access to the divisor"}
        }),
        MODEM_CONTROL("Modem control", status -> status.modemControl, new String[][]{
                {"DTR", "Data terminal ready"},
                {"RTS", "Request to send"},
                {"OUT1", "Output 1"},
                {"OUT2", "Output 2, lets interrupts reach the interrupt controller"},
                {"LOOP", "Diagnostic loopback"}
        }),
        LINE_STATUS("Line status", status -> status.lineStatus, new String[][]{
                {"DR", "Received data is ready"},
                {"OE", "Overrun error"},
                {"PE", "Parity error"},
                {"FE", "Framing error"},
                {"BI", "Break received"},
                {"THRE", "Holding register is empty"},
                {"TEMT", "Transmitter is empty"}
        }),
        MODEM_STATUS("Modem status", status -> status.modemStatus, new String[][]{
                {"DCTS", "Clear to send changed"},
                {"DDSR", "Data set ready changed"},
                {"TERI", "Ring ended"},
                {"DDCD", "Carrier detect changed"},
                {"CTS", "Clear to send"},
                {"DSR", "Data set ready"},
                {"RI", "Ring indicator"},
                {"DCD", "Carrier detect"}
        });

        private final String title;
        private final ToIntFunction<Uart8250.Status> value;
        private final String[][] bits; // name and description, from bit 0

        Register(String title, ToIntFunction<Uart8250.Status> value, String[][] bits) {
            this.title = title;
            this.value = value;
            this.bits = bits;
        }
    }
}
