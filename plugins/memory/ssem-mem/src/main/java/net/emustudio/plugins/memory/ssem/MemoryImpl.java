/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.ssem.gui.MemoryWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Memory of the SSEM (Williams–Kilburn tube): 32 lines of 32 bits.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryImpl.class);
    static final String SETTING_IMAGE = "image";
    static final String SETTING_INPUT_FILE = "input_file";
    static final String SETTING_INPUT_ADDRESS = "input_address";

    private final MemoryContextImpl context = new MemoryContextImpl();
    private final MemoryImage image = new MemoryImage(context);
    private final Path inputFile; // null if it is not set
    private final int inputAddress;
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        this.inputFile = settings.getPath(SETTING_INPUT_FILE).orElse(null);
        this.inputAddress = settings.getInt(SETTING_INPUT_ADDRESS).orElse(0);
        applicationApi.getContextPool().register(MemoryContext.class, context);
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
            window = new MemoryWindow(getDescriptor().getTitle(), applicationApi, context, image);
        }
        window.show();
    }

    private void loadImage() throws PluginInitializationException {
        Path path = settings.getPath(SETTING_IMAGE).orElse(null);
        if (path == null) {
            return;
        }
        Path file = inMedia(path);
        try {
            image.load(file);
            applicationApi.getMachineControl().setProgramStart(image.getEntryPoint());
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
        byte[] words = Files.readAllBytes(inputFile);
        if (words.length == 0 || words.length % 4 != 0) {
            throw new IOException("it must have 32-bit words, but it has " + words.length + " bytes");
        }
        if (inputAddress % 4 != 0) {
            throw new IOException("address " + inputAddress + " is not the first byte of a line");
        }
        if (inputAddress < 0 || inputAddress > MemoryContextImpl.NUMBER_OF_CELLS - words.length) {
            throw new IOException(words.length + " bytes from address " + inputAddress + " do not fit in the memory");
        }
        context.write(inputAddress, Numbers.nativeBytesToBytes(words));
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

    private final class Loader implements ProgramLoader<ByteCode> {

        @Override
        public boolean canLoad(CompiledProgram<ByteCode> program) {
            Object payload = program.getPayload();
            return (payload instanceof ByteCode) && MemoryImage.fits((ByteCode) payload);
        }

        @Override
        public void load(CompiledProgram<ByteCode> program) throws IOException {
            image.load(program.getPayload(), program.getEntryPoint());
        }
    }
}
