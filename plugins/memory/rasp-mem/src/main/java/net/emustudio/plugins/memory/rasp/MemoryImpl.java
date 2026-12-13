/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.rasp;

import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.memory.rasp.api.RaspMemoryContext;
import net.emustudio.plugins.memory.rasp.gui.MemoryGui;
import net.emustudio.programs.RaspProgram;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

@SuppressWarnings("unused")
public class MemoryImpl extends AbstractPlugin implements Memory, CompilerContext.CompiledProgramListener<RaspProgram> {
    private final MemoryContextImpl context;
    private final boolean guiNotSupported;
    private CompilerContext<RaspProgram> compiler;
    private MemoryGui gui;

    public MemoryImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        this.context = new MemoryContextImpl();

        this.guiNotSupported = settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        Optional.ofNullable(applicationApi.getContextPool()).ifPresent(pool -> {
            pool.register(pluginID, context, RaspMemoryContext.class);
            pool.register(pluginID, context, MemoryContext.class);
        });
    }

    @Override
    public boolean preparesExecution() {
        return true;
    }

    @Override
    public boolean canLoadProgram(CompiledProgram<RaspProgram> program) {
        return true;
    }

    @Override
    public void loadProgram(CompiledProgram<RaspProgram> program) {
        context.replaceProgram(program.getPayload());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var image = settings.getString("imageName0");
        if (image.isPresent()) {
            try {
                context.deserialize(image.get(), applicationApi::setProgramLocation);
            } catch (IOException | ClassNotFoundException | RuntimeException e) {
                throw new PluginInitializationException("Cannot load RASP image " + image.get(), e);
            }
        }
        ContextPool pool = applicationApi.getContextPool();
        if (pool == null) return;
        try {
            compiler = pool.getCompiler(pluginID, RaspProgram.class);
        } catch (ContextNotFoundException absent) {
            return;
        }
        compiler.addCompiledProgramListener("memory", this);
    }

    @Override
    public CompletableFuture<Void> startAutomation() {
        try {
            var dataFile = settings.getString("dataFileName").map(Path::of);
            if (dataFile.isPresent()) {
                int address = settings.getInt("dataAddress").orElse(0);
                var lines = Files.readAllLines(dataFile.get());
                if (address < 0 || lines.size() > Integer.MAX_VALUE - address) {
                    throw new IOException("Invalid RASP dataAddress " + address);
                }
                for (String line : lines) context.write(address++, Integer.decode(line.strip()));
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
        context.destroy();
        if (gui != null) {
            gui.dispose();
            gui = null;
        }
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiNotSupported) {
            if (gui == null) {
                gui = new MemoryGui(parent, context, applicationApi, applicationApi.getGUI());
            }
            gui.setVisible(true);
        }
    }

    @Override
    public boolean isShowSettingsSupported() {
        return true;
    }
}
