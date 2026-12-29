/* SPDX-FileCopyrightText: 2016-2017 Michal Šipoš
   SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.api.RaspProgram;
import net.emustudio.plugins.memory.rasp.gui.MemoryWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;

/**
 * Memory of the RASP machine. It holds the program and the registers in cells of integers.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryImpl.class);
    static final String SETTING_IMAGE = "image";
    static final String SETTING_INPUT_FILE = "input_file";
    static final String SETTING_INPUT_ADDRESS = "input_address";

    private final MemoryContextImpl context = new MemoryContextImpl();
    private final Path inputFile; // null if it is not set
    private final int inputAddress;
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.inputFile = settings.getPath(SETTING_INPUT_FILE).orElse(null);
        this.inputAddress = settings.getInt(SETTING_INPUT_ADDRESS).orElse(0);
        applicationApi.getContextPool().register(RaspMemoryContext.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        applicationApi.getContextPool().get(CompilerContext.class)
                .ifPresent(compiler -> compiler.addProgramLoader("memory", new Loader()));
        loadImage();
        if (applicationApi.getRunMode().isAutomation()) { // otherwise the first reset reports a wrong file
            try {
                loadInput();
            } catch (IOException e) {
                throw new PluginInitializationException(cannotLoad(inputFile, e), e);
            }
        }
    }

    @Override
    public void reset() {
        // The memory keeps its content, except the input data
        try {
            loadInput();
        } catch (IOException e) {
            showError(cannotLoad(inputFile, e), e);
        }
    }

    @Override
    public void destroy() {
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
            window = new MemoryWindow(getDescriptor().getTitle(), applicationApi, context);
        }
        window.show();
    }

    MemoryContextImpl getContext() {
        return context;
    }

    private void loadImage() throws PluginInitializationException {
        Path path = settings.getPath(SETTING_IMAGE).orElse(null);
        if (path == null) {
            return;
        }
        Path file = inMedia(path);
        try {
            RaspProgram program = RaspProgram.load(file);
            context.load(program);
            applicationApi.getMachineControl().setProgramStart(program.getEntryPoint());
        } catch (IOException e) {
            fileFailed(cannotLoad(file, e), e);
        }
    }

    /**
     * Writes the data of the input file over the program.
     */
    private void loadInput() throws IOException {
        if (inputFile == null) {
            return;
        }
        // Any byte is a character in this charset, so a file which is not a text has a wrong number
        List<String> lines = Files.readAllLines(inputFile, StandardCharsets.ISO_8859_1);
        if (inputAddress < 0 || inputAddress > RaspMemoryContext.SIZE - lines.size()) {
            throw new IOException(lines.size() + " numbers from address " + inputAddress + " do not fit in the memory");
        }
        Integer[] numbers = new Integer[lines.size()];
        for (int i = 0; i < numbers.length; i++) {
            try {
                numbers[i] = Integer.decode(lines.get(i).strip());
            } catch (NumberFormatException e) {
                throw new IOException("line " + (i + 1) + " is not a 32-bit number", e);
            }
        }
        context.write(inputAddress, numbers);
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(String message, IOException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw new PluginInitializationException(message, e);
        }
        showError(message, e);
    }

    private void showError(String message, IOException e) {
        LOGGER.warn(message, e);
        applicationApi.getDialogs().showError(message, getDescriptor().getTitle());
    }

    private static String cannotLoad(Path file, IOException e) {
        return "Cannot load " + file + ": "
                + (e instanceof NoSuchFileException ? "the file does not exist" : e.getMessage());
    }

    // A relative path starts in directory "media" of the emuStudio installation
    private static Path inMedia(Path path) {
        return Path.of(System.getProperty("emustudio.home", ""), "media").resolve(path);
    }

    private final class Loader implements ProgramLoader<RaspProgram> {

        @Override
        public boolean canLoad(CompiledProgram<RaspProgram> program) {
            Object payload = program.getPayload();
            return payload instanceof RaspProgram;
        }

        @Override
        public void load(CompiledProgram<RaspProgram> program) throws IOException {
            context.load(program.getPayload());
        }
    }
}
