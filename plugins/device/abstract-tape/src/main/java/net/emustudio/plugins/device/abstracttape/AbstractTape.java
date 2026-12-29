/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.plugins.device.abstracttape.api.AbstractTapeContext;
import net.emustudio.plugins.device.abstracttape.gui.TapeWindow;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tape of abstract machines.
 * <p>
 * At each reset, the tape reads its symbols from the input file, if it is set. Each time the emulation stops after
 * running, the tape saves its symbols to the output file, if it is set. In automation without a graphical interface,
 * it also writes its symbols to the standard output. Automation does not start if one of the files cannot be used.
 */
@ThreadSafe
public class AbstractTape extends AbstractPlugin implements Device {
    public static final String SETTING_INPUT_FILE = "input_file";
    public static final String SETTING_OUTPUT_FILE = "output_file";

    private static final Logger LOGGER = LoggerFactory.getLogger(AbstractTape.class);

    private final AbstractTapeContextImpl context;
    private final Path inputFile;
    private volatile Path outputFile;
    private final ExecutorService saver = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "abstract-tape-saver");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean running = new AtomicBoolean();
    private TapeWindow window; // UI thread only

    public AbstractTape(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.context = new AbstractTapeContextImpl(getDescriptor().getTitle());
        this.inputFile = settings.getPath(SETTING_INPUT_FILE).orElse(null);
        this.outputFile = settings.getPath(SETTING_OUTPUT_FILE).orElse(null);
        applicationApi.getContextPool().register(AbstractTapeContext.class, context);
    }

    @Override
    public void initialize() throws PluginInitializationException {
        checkFiles();
        if (outputFile != null || applicationApi.getRunMode() == RunMode.CLI_AUTO) {
            applicationApi.getMachineControl().addRunStateListener(this::runStateChanged);
        }
    }

    private void checkFiles() throws PluginInitializationException {
        if (inputFile != null && applicationApi.getRunMode().isAutomation()) { // otherwise the first reset reports it
            try {
                context.load(inputFile);
            } catch (IOException e) {
                throw new PluginInitializationException(cannotLoad(e), e);
            }
        }
        if (outputFile == null) {
            return;
        }
        if (isInputFile(outputFile)) {
            fileFailed("Tape '" + context.getTitle() + "' cannot have the same input and output file " + outputFile);
            outputFile = null; // keeps the input
        } else if (!canWrite(outputFile)) {
            fileFailed("Cannot save tape '" + context.getTitle() + "' to " + outputFile + ": the file cannot be written");
        }
    }

    // Without a file the tape still works, but nobody would see the message in automation
    private void fileFailed(String message) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw new PluginInitializationException(message);
        }
        LOGGER.error(message);
        applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
    }

    private String cannotLoad(IOException e) {
        String reason = e.getMessage();
        if (e instanceof NoSuchFileException) {
            reason = "the file does not exist";
        } else if (e instanceof CharacterCodingException) {
            reason = "the file is not a text in UTF-8";
        }
        return "Cannot load tape '" + context.getTitle() + "' from " + inputFile + ": " + reason;
    }

    private boolean isInputFile(Path file) {
        if (inputFile == null) {
            return false;
        }
        try {
            return Files.isSameFile(inputFile, file);
        } catch (IOException e) { // a file does not exist
            return inputFile.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize());
        }
    }

    private static boolean canWrite(Path file) {
        return Files.exists(file)
                ? Files.isWritable(file) && !Files.isDirectory(file)
                : Files.isWritable(file.toAbsolutePath().getParent());
    }

    private void runStateChanged(CPU.RunState state) {
        if (state == CPU.RunState.STATE_RUNNING) {
            running.set(true);
        } else if (running.getAndSet(false)) {
            List<String> lines = context.toLines();
            if (outputFile != null) {
                saver.execute(() -> save(lines));
            }
            if (applicationApi.getRunMode() == RunMode.CLI_AUTO) {
                print(lines);
            }
        }
    }

    private void save(List<String> lines) {
        try {
            Files.write(outputFile, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("Cannot save tape '{}' to {}", context.getTitle(), outputFile, e);
        }
    }

    private void print(List<String> lines) {
        StringBuilder text = new StringBuilder(context.getTitle()).append(":");
        for (String line : lines) {
            text.append(' ').append(line.isEmpty() ? "_" : line);
        }
        text.append(System.lineSeparator());
        try {
            applicationApi.getConsole().out().write(text.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOGGER.error("Cannot write tape '{}'", context.getTitle(), e);
        }
    }

    @Override
    public void reset() {
        if (inputFile == null) {
            context.reset();
            return;
        }
        try {
            context.load(inputFile);
        } catch (IOException e) {
            String message = cannotLoad(e);
            LOGGER.error(message, e);
            context.reset();
            applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
        }
    }

    @Override
    public void destroy() {
        if (outputFile != null && running.get()) {
            List<String> lines = context.toLines();
            saver.execute(() -> save(lines));
        }
        saver.shutdown();
        try {
            if (!saver.awaitTermination(10, TimeUnit.SECONDS)) {
                LOGGER.error("Tape '{}' was not saved in time", context.getTitle());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    @Override
    public boolean isGuiSupported() {
        return true;
    }

    @Override
    public void showGUI() {
        if (window == null) {
            window = new TapeWindow(applicationApi, context);
        }
        window.show();
    }

    AbstractTapeContextImpl getContext() {
        return context;
    }
}
