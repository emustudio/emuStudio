/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.api.RamProgram;
import net.emustudio.plugins.memory.ram.gui.MemoryWindow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Program memory of the RAM machine. Its cells hold instructions, not bytes.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryImpl.class);
    static final String SETTING_IMAGE = "image";

    private final MemoryContextImpl context = new MemoryContextImpl();
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(RamMemoryContext.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        applicationApi.getContextPool().get(CompilerContext.class)
                .ifPresent(compiler -> compiler.addProgramLoader("memory", new Loader()));
        loadImage();
    }

    @Override
    public void reset() {
        // The memory keeps the program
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
            context.load(RamProgram.load(file));
            applicationApi.getMachineControl().setProgramStart(0);
        } catch (IOException e) {
            fileFailed(cannotLoad(file, e), e);
        }
    }

    // Without a file the plugin still works, but nobody would see the message in automation
    private void fileFailed(String message, IOException e) throws PluginInitializationException {
        if (applicationApi.getRunMode().isAutomation()) {
            throw new PluginInitializationException(message, e);
        }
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

    private final class Loader implements ProgramLoader<RamProgram> {

        @Override
        public boolean canLoad(CompiledProgram<RamProgram> program) {
            Object payload = program.getPayload();
            return payload instanceof RamProgram;
        }

        @Override
        public void load(CompiledProgram<RamProgram> program) throws IOException {
            context.load(program.getPayload());
        }
    }
}
