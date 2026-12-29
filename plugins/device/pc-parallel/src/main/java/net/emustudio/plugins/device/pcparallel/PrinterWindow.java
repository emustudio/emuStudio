/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextArea;
import net.emustudio.emulib.ui.Window;

import javax.print.PrintException;
import javax.print.PrintService;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Window with the output of the printers. It can be read, saved, printed or cleared.
 */
final class PrinterWindow {
    private static final int REFRESH_MILLIS = 250;
    private static final int PREVIEW_BYTES = 64 * 1024;
    private static final int MESSAGE_WIDTH = 80;
    private static final String TITLE_SAVE = "Save printer output";
    private static final String TITLE_PRINT = "Print";
    private static final List<FileType> FILE_TYPES = List.of(new FileType("Printer output", "prn", "raw", "txt"));

    private final ApplicationApi applicationApi;
    private final Map<DeviceImpl.Port, PrinterCapture> captures;
    private final List<DeviceImpl.Port> ports;
    private final Window window;
    private final Choice<DeviceImpl.Port> port;
    private final Label count;
    private final Label file;
    private final TextArea preview;
    private final Label problem;
    private final Label result;
    private final List<Button> actions = new ArrayList<>();
    private volatile DeviceImpl.Port selected;
    private volatile boolean running;
    private ScheduledExecutorService refreshing; // null if the window is closed

    // What the preview shows, guarded by this
    private boolean previewing;
    private DeviceImpl.Port shownPort; // null if the preview must be filled again
    private String shownHint; // null if the preview shows the output
    private int shownStart;
    private int shownEnd;
    private boolean shownReturn; // the last shown byte is CR

    PrinterWindow(String title, ApplicationApi applicationApi, Map<DeviceImpl.Port, PrinterCapture> captures) {
        this.applicationApi = Objects.requireNonNull(applicationApi);
        this.captures = Objects.requireNonNull(captures);
        this.ports = List.copyOf(captures.keySet());
        this.window = applicationApi.getGUI().window(title);

        selected = ports.get(0);
        port = window.row("Port").choice("", ports).format(this::describe).select(selected);
        port.onChange(this::portChanged);
        Panel fileRow = window.row("Output file");
        fileRow.visible(captures.values().stream().anyMatch(capture -> capture.path() != null));
        file = fileRow.label("").shorten().grow();
        preview = window.textArea().grow();
        // Always visible, because the preview would stop following new output if its height changed
        Panel statusRow = window.row();
        count = statusRow.label("").style(Style.MUTED);
        result = statusRow.label("").shorten().grow();
        problem = window.label("").wrap(MESSAGE_WIDTH);

        Panel buttons = window.row();
        actions.add(buttons.button("Save...", this::save).shortcut(Key.ctrl('S'))
                .tooltip("Save the original bytes, including the control codes, to a file"));
        if (applicationApi.getRunMode().isGui()) {
            // The print dialog of Java needs a graphical interface
            actions.add(buttons.button("Print as text...", this::printText).shortcut(Key.ctrl('P'))
                    .tooltip("Print the output as DOS text (code page 437), on any printer"));
        }
        actions.add(buttons.button("Print original bytes...", this::sendRaw)
                .tooltip("Send the original bytes, including the control codes, to a printer which understands them"));
        buttons.label("").grow();
        actions.add(buttons.button("Clear", this::clear).tooltip("Remove the output of this port"));
        window.onClose(this::closed);
    }

    /**
     * Opens the window, or brings it to the front.
     */
    void show() {
        if (refreshing == null) {
            selectPortWithOutput();
        }
        refresh();
        window.show();
        // The preview follows new output only if it was filled in an open window
        synchronized (this) {
            previewing = true;
        }
        refresh();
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
        result.text("");
        synchronized (this) {
            previewing = false;
            shownPort = null;
            preview.text("");
        }
    }

    private void selectPortWithOutput() {
        if (captures.get(selected).size() > 0) {
            return;
        }
        ports.stream().filter(other -> captures.get(other).size() > 0).findFirst().ifPresent(other -> {
            selected = other;
            port.select(other);
        });
    }

    private void portChanged(DeviceImpl.Port value) {
        selected = value;
        if (!running) {
            result.text("");
        }
        refresh();
    }

    // BIOS numbers the installed ports in this order
    private String dosName(DeviceImpl.Port port) {
        return "LPT" + (ports.indexOf(port) + 1);
    }

    private String describe(DeviceImpl.Port port) {
        return dosName(port) + " (" + port + ")";
    }

    private synchronized void refresh() {
        DeviceImpl.Port current = selected;
        PrinterCapture capture = captures.get(current);
        int size = capture.size();
        if (previewing) {
            if (size == 0) {
                showHint(current);
            } else {
                showOutput(current, capture, size);
            }
        }
        count.text(bytesCount(size) + (shownStart > 0 ? " printed, showing the end" : " printed"));
        file.text(Objects.toString(capture.path(), "none"));
        showProblem(capture);
        boolean available = size > 0 && !running;
        actions.forEach(action -> action.enabled(available));
    }

    private void showHint(DeviceImpl.Port current) {
        String others = ports.stream().filter(other -> captures.get(other).size() > 0)
                .map(this::dosName).collect(Collectors.joining(", "));
        String hint = dosName(current) + " has no output. "
                + (others.isEmpty() ? "Try DIR >" + dosName(current) + " in DOS." : "There is output on " + others + ".");
        if (current != shownPort || !hint.equals(shownHint)) {
            preview.style(Style.MUTED).text(hint);
            shownPort = current;
            shownHint = hint;
            shownStart = 0;
            shownEnd = 0;
        }
    }

    private void showOutput(DeviceImpl.Port current, PrinterCapture capture, int size) {
        boolean appending = current == shownPort && shownHint == null && size >= shownEnd
                && size - shownStart <= 2 * PREVIEW_BYTES;
        int start = appending ? shownEnd : Math.max(0, size - PREVIEW_BYTES);
        byte[] bytes = capture.snapshotFrom(start);
        String text = PrinterOutput.screenText(bytes, appending && shownReturn);
        if (appending) {
            if (!text.isEmpty()) {
                preview.append(text);
            }
        } else {
            preview.style(Style.MONOSPACE).text(text);
            shownPort = current;
            shownHint = null;
            shownStart = start;
        }
        shownEnd = start + bytes.length;
        if (bytes.length > 0) {
            shownReturn = bytes[bytes.length - 1] == '\r';
        }
    }

    private void showProblem(PrinterCapture capture) {
        List<String> problems = new ArrayList<>();
        IOException failure = capture.failure();
        if (failure != null) {
            problems.add("Cannot write the output file: " + reason(failure)
                    + ". New output is kept only here; save it before you close emuStudio.");
        }
        if (!capture.hasRoom()) {
            problems.add("The buffer is full, so the printer is busy. Save the output, then clear it.");
        }
        problem.text(String.join("\n", problems)).style(failure == null ? Style.WARNING : Style.ERROR);
        problem.visible(!problems.isEmpty());
    }

    private void save() {
        DeviceImpl.Port source = selected;
        applicationApi.getDialogs().saveFile(TITLE_SAVE, null, FILE_TYPES).ifPresent(path -> {
            byte[] bytes = captures.get(source).snapshot();
            String name = dosName(source);
            runInBackground(TITLE_SAVE, "Saving " + name + "...", name + " saved to " + path,
                    "Cannot save " + name + " to " + path, () -> {
                checkNotCaptured(path);
                Files.write(path, bytes);
            });
        });
    }

    private void checkNotCaptured(Path path) throws IOException {
        for (PrinterCapture capture : captures.values()) {
            if (capture.usesPath(path)) {
                throw new IOException("it is the output file of a printer port");
            }
        }
    }

    private void printText() {
        DeviceImpl.Port source = selected;
        PrinterJob job = PrinterJob.getPrinterJob();
        if (job.getPrintService() == null) {
            applicationApi.getDialogs().showError("This computer has no printer.", TITLE_PRINT);
            return;
        }
        job.setPrintable(PrinterOutput.text(captures.get(source).snapshot()));
        if (job.printDialog()) {
            print(source, job.getPrintService().getName(), job::print);
        }
    }

    private void sendRaw() {
        DeviceImpl.Port source = selected;
        List<PrintService> queues = List.of(PrinterOutput.rawQueues());
        Dialogs dialogs = applicationApi.getDialogs();
        if (queues.isEmpty()) {
            dialogs.showError("This computer has no printer which accepts the original bytes.", TITLE_PRINT);
            return;
        }
        Optional<PrintService> queue =
                dialogs.choose("Printer", TITLE_PRINT, queues, queues.get(0), PrintService::getName);
        queue.ifPresent(service -> {
            byte[] bytes = captures.get(source).snapshot();
            print(source, service.getName(), () -> PrinterOutput.sendRaw(service, bytes));
        });
    }

    private void print(DeviceImpl.Port source, String printer, Action action) {
        String name = dosName(source);
        runInBackground(TITLE_PRINT, "Sending " + name + " to " + printer + "...", name + " sent to " + printer,
                "Cannot print " + name + " on " + printer, action);
    }

    private void clear() {
        Dialogs dialogs = applicationApi.getDialogs();
        PrinterCapture capture = captures.get(selected);
        String consequence = capture.path() != null && capture.failure() == null
                ? "The output file stays as it is."
                : bytesCount(capture.size()) + " will be lost.";
        String question = "Clear the output of " + describe(selected) + "? " + consequence;
        if (dialogs.ask(question, "Clear") != Dialogs.Answer.YES) {
            return;
        }
        if (capture.clear()) {
            result.text("");
            synchronized (this) {
                shownPort = null;
            }
        } else {
            dialogs.showInfo("The output file is still being written. Try it again later.", "Clear");
        }
        refresh();
    }

    // The user can select another port meanwhile, so the messages must name the port
    private void runInBackground(String title, String progress, String success, String error, Action action) {
        running = true;
        result.text(progress);
        refresh();
        Thread thread = new Thread(() -> {
            String outcome = "";
            try {
                action.run();
                outcome = success;
            } catch (IOException | PrinterException | PrintException | RuntimeException e) {
                result.text("");
                applicationApi.getDialogs().showError(error + ": " + reason(e), title);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                running = false;
                result.text(outcome);
                refresh();
            }
        }, "pc-parallel-output");
        thread.setDaemon(true);
        thread.start();
    }

    private static String bytesCount(int size) {
        return size == 1 ? "1 byte" : String.format(Locale.ROOT, "%,d bytes", size);
    }

    // The message of these exceptions is only the path
    private static String reason(Exception e) {
        if (e instanceof AccessDeniedException) {
            return "access denied";
        }
        if (e instanceof NoSuchFileException) {
            return "the directory does not exist";
        }
        return Objects.requireNonNullElse(e.getMessage(), e.toString());
    }

    @FunctionalInterface
    private interface Action {
        void run() throws IOException, PrinterException, PrintException, InterruptedException;
    }
}
