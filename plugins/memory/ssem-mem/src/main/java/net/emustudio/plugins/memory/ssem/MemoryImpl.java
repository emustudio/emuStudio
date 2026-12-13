/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.memory.ssem.gui.MemoryGui;

import javax.swing.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("unused")
public class MemoryImpl extends AbstractPlugin implements Memory, CompilerContext.CompiledProgramListener<ByteCode> {
    private final MemoryContextImpl context;
    private final boolean guiNotSupported;
    private CompilerContext<ByteCode> compiler;
    private MemoryGui memoryGUI;

    public MemoryImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        this.context = new MemoryContextImpl();
        this.guiNotSupported = settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        applicationApi.getContextPool().register(pluginID, context, MemoryContext.class);
    }

    @Override
    public boolean preparesExecution() {
        return true;
    }

    @Override
    public boolean canLoadProgram(CompiledProgram<ByteCode> program) {
        return true;
    }

    @Override
    public void loadProgram(CompiledProgram<ByteCode> program) {
        context.replaceProgram(program.getPayload());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var image = settings.getString("imageName0").map(Path::of);
        if (image.isPresent()) {
            try {
                applicationApi.setProgramLocation(loadImage(image.get(), context));
            } catch (IOException e) {
                throw new PluginInitializationException("Cannot load SSEM image " + image.get(), e);
            }
        }
        try {
            compiler = applicationApi.getContextPool().getCompiler(pluginID, ByteCode.class);
        } catch (ContextNotFoundException absent) {
            return;
        }
        compiler.addCompiledProgramListener("memory", this);
    }

    public static int loadImage(Path path, MemoryContext<Byte> memory) throws IOException {
        byte[] image = Files.readAllBytes(path);
        if (image.length < 8 || image.length % 4 != 0 || image.length - 4 > MemoryContextImpl.NUMBER_OF_CELLS) {
            throw new IOException("Invalid .bssem length for " + path);
        }
        ByteBuffer buffer = ByteBuffer.wrap(image);
        int startLine = buffer.getInt();
        if (startLine < 0 || startLine >= MemoryContextImpl.NUMBER_OF_CELLS / 4) {
            throw new IOException("Invalid .bssem start line in " + path);
        }
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        memory.write(0, Numbers.nativeBytesToBytes(data));
        return startLine * 4;
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var path = settings.getString("dataFileName").map(Path::of);
            if (path.isPresent()) {
                int address = settings.getInt("dataAddress").orElse(0);
                byte[] data = Files.readAllBytes(path.get());
                if (address < 0 || address % 4 != 0 || data.length == 0 || data.length % 4 != 0
                        || data.length > context.getSize() - address) {
                    throw new IOException("SSEM data file " + path.get() + " must contain whole words within memory");
                }
                context.write(address, Numbers.nativeBytesToBytes(data));
            }
            return CompletableFuture.completedFuture(null);
        } catch (IOException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    @Override
    public void destroy() {
        if (compiler != null) {
            compiler.removeCompiledProgramListener(this);
            compiler = null;
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiNotSupported) {
            if (memoryGUI == null) {
                memoryGUI = new MemoryGui(parent, context, applicationApi, applicationApi.getGUI());
            }
            memoryGUI.setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return true;
    }
}
