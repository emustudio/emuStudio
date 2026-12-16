/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.GUI;
import net.emustudio.emulib.ui.components.DialogBase;

import javax.print.PrintException;
import javax.print.PrintService;
import javax.swing.*;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

final class PrinterDialog extends DialogBase {
    private final GUI gui;
    private final Dialogs dialogs;
    private final Map<DeviceImpl.Port, PrinterCapture> captures;
    private final Timer refresh = new Timer(250, event -> updateStatus());
    private JComboBox<DeviceImpl.Port> ports;
    private JButton save;
    private JButton clear;
    private JButton printText;
    private JButton printRaw;
    private JLabel status;
    private boolean running;

    PrinterDialog(JFrame parent, GUI gui, Dialogs dialogs, Map<DeviceImpl.Port, PrinterCapture> captures) {
        super(parent, "PC Parallel Printer", false);
        this.gui = gui;
        this.dialogs = dialogs;
        this.captures = new java.util.EnumMap<>(captures);
        buildContent();
        refresh.start();
    }

    @Override
    protected JComponent initializeComponents() {
        ports = new JComboBox<>(captures.keySet().toArray(new DeviceImpl.Port[0]));
        ports.addActionListener(event -> updateStatus());
        save = gui.button("Save capture…");
        save.addActionListener(event -> saveCapture());
        clear = gui.button("Clear capture…");
        clear.addActionListener(event -> clearCapture());
        printText = gui.button("Print DOS text…");
        printText.addActionListener(event -> printText());
        printRaw = gui.button("Send raw bytes…");
        printRaw.addActionListener(event -> printRaw());
        status = gui.label("");

        JPanel panel = gui.panel("insets dialog, wrap 4", "[][][][]", "");
        panel.add(gui.label("I/O port"));
        panel.add(ports, "span 3, growx");
        panel.add(status, "span, wrap");
        panel.add(save);
        panel.add(printText);
        panel.add(printRaw);
        panel.add(clear);
        updateStatus();
        return panel;
    }

    private PrinterCapture selected() {
        return captures.get(ports.getSelectedItem());
    }

    private void updateStatus() {
        PrinterCapture capture = selected();
        int bytes = capture.size();
        var error = capture.failure();
        String message = bytes + " bytes captured";
        if (!capture.hasRoom()) message += " · Buffer full";
        if (error != null) message += " · Capture file error: " + error.getMessage();
        status.setText(message);
        boolean available = bytes > 0 && !running;
        save.setEnabled(available);
        clear.setEnabled(available);
        printText.setEnabled(available);
        printRaw.setEnabled(available);
    }

    private void saveCapture() {
        dialogs.chooseFile("Save captured printer bytes", "Save", null, false, List.of()).ifPresent(path -> {
            try {
                checkSavePath(path);
            } catch (IOException error) {
                dialogs.showError(error.getMessage(), getTitle());
                return;
            }
            if (Files.exists(path) && dialogs.ask("Replace " + path + "?", getTitle()) != Dialogs.Answer.YES) return;
            byte[] data = selected().snapshot();
            run(() -> {
                checkSavePath(path);
                Files.write(path, data);
            }, null);
        });
    }

    private void checkSavePath(Path path) throws IOException {
        if (Files.exists(path) && !Files.isRegularFile(path)) {
            throw new IOException("Choose a regular file.");
        }
        for (PrinterCapture capture : captures.values()) {
            if (capture.usesPath(path)) throw new IOException("Choose a file that is not receiving printer output.");
        }
    }

    private void clearCapture() {
        PrinterCapture capture = selected();
        if (dialogs.ask("Clear buffered bytes for port " + ports.getSelectedItem() + "?", getTitle())
                != Dialogs.Answer.YES) return;
        if (!capture.clear())
            dialogs.showInfo("The capture file is still being written. Try again shortly.", getTitle());
        updateStatus();
    }

    private void printText() {
        try {
            PrinterJob job = PrinterJob.getPrinterJob();
            if (job.getPrintService() == null) {
                dialogs.showError("No system printer is available.", getTitle());
                return;
            }
            job.setPrintable(PrinterOutput.text(selected().snapshot()));
            if (job.printDialog()) {
                run(job::print, null);
            }
        } catch (RuntimeException error) {
            dialogs.showError(error.getMessage(), getTitle());
        }
    }

    private void printRaw() {
        PrintService[] queues = PrinterOutput.rawQueues();
        if (queues.length == 0) {
            dialogs.showError("No system print queue accepts raw bytes.", getTitle());
            return;
        }
        String[] names = Arrays.stream(queues).map(PrintService::getName).toArray(String[]::new);
        Object name = JOptionPane.showInputDialog(this, "Select a compatible queue for the original bytes.",
                "Send raw printer bytes", JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
        if (name == null) return;
        PrintService queue = Arrays.stream(queues).filter(service -> service.getName().equals(name)).findFirst().orElseThrow();
        byte[] data = selected().snapshot();
        run(() -> PrinterOutput.sendRaw(queue, data), "Bytes submitted to " + queue.getName() + ".");
    }

    private void run(PrinterAction operation, String successMessage) {
        running = true;
        updateStatus();
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException, PrinterException, PrintException, InterruptedException {
                operation.run();
                return null;
            }

            @Override
            protected void done() {
                running = false;
                updateStatus();
                try {
                    get();
                    if (isDisplayable() && successMessage != null) dialogs.showInfo(successMessage, getTitle());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException error) {
                    if (isDisplayable()) dialogs.showError(error.getCause().getMessage(), getTitle());
                }
            }
        }.execute();
    }

    @Override
    public void dispose() {
        refresh.stop();
        super.dispose();
    }

    @FunctionalInterface
    private interface PrinterAction {
        void run() throws IOException, PrinterException, PrintException, InterruptedException;
    }
}
