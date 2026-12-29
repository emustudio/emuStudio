/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Window;

import javax.print.PrintException;
import javax.print.PrintService;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Window with bytes which were sent to the printers. They can be saved, printed or cleared.
 */
final class PrinterWindow {
    private static final int REFRESH_MILLIS = 250;
    private static final String TITLE_SAVE = "Save printer output";
    private static final String TITLE_PRINT = "Print";
    private static final List<FileType> FILE_TYPES = List.of(new FileType("Printer output", "prn", "raw", "txt"));

    private final ApplicationApi applicationApi;
    private final Map<DeviceImpl.Port, PrinterCapture> captures;
    private final Window window;
    private final Choice<DeviceImpl.Port> port;
    private final Label status;
    private final List<Button> actions = new ArrayList<>();
    private volatile DeviceImpl.Port selected;
    private volatile boolean running;
    private ScheduledExecutorService refreshing; // null if the window is closed

    PrinterWindow(String title, ApplicationApi applicationApi, Map<DeviceImpl.Port, PrinterCapture> captures) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.captures = Objects.requireNonNull(captures);
        this.window = applicationApi.getGUI().window(title);

        List<DeviceImpl.Port> ports = new ArrayList<>(captures.keySet());
        selected = ports.get(0);
        port = window.row().choice("I/O port", ports).select(selected);
        port.onChange(value -> {
            selected = value;
            refresh();
        });
        status = window.label("");
        Panel buttons = window.row();
        actions.add(buttons.button("Save...", this::save));
        if (applicationApi.getRunMode().isGui()) {
            // The print dialog of Java needs a graphical interface
            actions.add(buttons.button("Print text...", this::printText)
                    .tooltip("Print the bytes as DOS text (code page 437)"));
        }
        actions.add(buttons.button("Send to a printer...", this::sendRaw)
                .tooltip("Send the original bytes, including the control codes, to a printer of this computer"));
        actions.add(buttons.button("Clear", this::clear));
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
                Thread thread = new Thread(runnable, "pc-parallel-status");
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
        PrinterCapture capture = captures.get(selected);
        int size = capture.size();
        String text = size + " bytes printed";
        if (!capture.hasRoom()) {
            text += ", the buffer is full";
        }
        if (capture.failure() != null) {
            text += ", cannot write the output file: " + capture.failure().getMessage();
        }
        status.text(text);
        boolean available = size > 0 && !running;
        actions.forEach(action -> action.enabled(available));
    }

    private void save() {
        applicationApi.getDialogs().saveFile(TITLE_SAVE, null, FILE_TYPES).ifPresent(file -> {
            byte[] bytes = captures.get(selected).snapshot();
            runInBackground(TITLE_SAVE, () -> {
                checkNotCaptured(file);
                Files.write(file, bytes);
            });
        });
    }

    private void checkNotCaptured(Path file) throws IOException {
        for (PrinterCapture capture : captures.values()) {
            if (capture.usesPath(file)) {
                throw new IOException("The file is the output file of a printer port: " + file);
            }
        }
    }

    private void printText() {
        PrinterJob job = PrinterJob.getPrinterJob();
        if (job.getPrintService() == null) {
            applicationApi.getDialogs().showError("This computer has no printer.", TITLE_PRINT);
            return;
        }
        job.setPrintable(PrinterOutput.text(captures.get(selected).snapshot()));
        if (job.printDialog()) {
            runInBackground(TITLE_PRINT, job::print);
        }
    }

    private void sendRaw() {
        List<PrintService> queues = List.of(PrinterOutput.rawQueues());
        Dialogs dialogs = applicationApi.getDialogs();
        if (queues.isEmpty()) {
            dialogs.showError("This computer has no printer which accepts the original bytes.", TITLE_PRINT);
            return;
        }
        Optional<PrintService> queue =
                dialogs.choose("Printer", TITLE_PRINT, queues, queues.get(0), PrintService::getName);
        queue.ifPresent(service -> {
            byte[] bytes = captures.get(selected).snapshot();
            runInBackground(TITLE_PRINT, () -> PrinterOutput.sendRaw(service, bytes));
        });
    }

    private void clear() {
        Dialogs dialogs = applicationApi.getDialogs();
        if (dialogs.ask("Clear the output of port " + selected + "?", "Clear") != Dialogs.Answer.YES) {
            return;
        }
        if (!captures.get(selected).clear()) {
            dialogs.showInfo("The output file is still being written. Try it again later.", "Clear");
        }
        refresh();
    }

    private void runInBackground(String title, Action action) {
        running = true;
        refresh();
        Thread thread = new Thread(() -> {
            try {
                action.run();
            } catch (IOException | PrinterException | PrintException | RuntimeException e) {
                applicationApi.getDialogs().showError(e.getMessage(), title);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                running = false;
                refresh();
            }
        }, "pc-parallel-output");
        thread.setDaemon(true);
        thread.start();
    }

    @FunctionalInterface
    private interface Action {
        void run() throws IOException, PrinterException, PrintException, InterruptedException;
    }
}
