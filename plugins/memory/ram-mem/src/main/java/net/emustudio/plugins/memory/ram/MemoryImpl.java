/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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

import java.io.IOException;

/**
 * Program memory of the RAM machine. Its cells hold instructions, not bytes.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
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
