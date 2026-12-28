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

import java.io.IOException;

/**
 * Memory of the RASP machine. It holds the program and the registers in cells of integers.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private final MemoryContextImpl context = new MemoryContextImpl();
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(RaspMemoryContext.class, context);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        applicationApi.getContextPool().get(CompilerContext.class)
                .ifPresent(compiler -> compiler.addProgramLoader("memory", new Loader()));
    }

    @Override
    public void reset() {
        // The memory keeps its content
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
