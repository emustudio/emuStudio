/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram;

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
import net.emustudio.plugins.memory.ram.api.RamMemoryContext;
import net.emustudio.plugins.memory.ram.gui.MemoryGui;
import net.emustudio.programs.RamProgram;

import javax.swing.*;
import java.io.IOException;

@SuppressWarnings("unused")
public class MemoryImpl extends AbstractPlugin implements Memory, CompilerContext.CompiledProgramListener<RamProgram> {
    private final MemoryContextImpl context;
    private final boolean guiNotSupported;
    private CompilerContext<RamProgram> compiler;
    private MemoryGui gui;

    public MemoryImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        ContextPool contextPool = applicationApi.getContextPool();

        this.guiNotSupported = settings.getBoolean(PluginSettings.EMUSTUDIO_NO_GUI).orElse(false);
        context = new MemoryContextImpl();
        contextPool.register(pluginID, context, RamMemoryContext.class);
        contextPool.register(pluginID, context, MemoryContext.class);
    }

    @Override
    public boolean preparesExecution() {
        return true;
    }

    @Override
    public boolean canLoadProgram(CompiledProgram<RamProgram> program) {
        return true;
    }

    @Override
    public void loadProgram(CompiledProgram<RamProgram> program) {
        context.replaceProgram(program.getPayload());
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var image = settings.getString("imageName0");
        if (image.isPresent()) {
            try {
                context.deserialize(image.get());
            } catch (IOException | ClassNotFoundException | RuntimeException e) {
                throw new PluginInitializationException("Cannot load RAM image " + image.get(), e);
            }
        }
        try {
            compiler = applicationApi.getContextPool().getCompiler(pluginID, RamProgram.class);
        } catch (ContextNotFoundException absent) {
            return;
        }
        compiler.addCompiledProgramListener("memory", this);
    }

    @Override
    public void showSettings(JFrame parent) {
        if (!guiNotSupported) {
            if (gui == null) {
                gui = new MemoryGui(parent, context, applicationApi.getDialogs(), applicationApi.getGUI());
            }
            gui.setVisible(true);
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
    public boolean isShowSettingsSupported() {
        return true;
    }
}
