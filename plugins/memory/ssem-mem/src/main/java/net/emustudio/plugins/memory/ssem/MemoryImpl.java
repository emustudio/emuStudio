/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.memory.ssem.gui.MemoryWindow;

import java.io.IOException;

/**
 * Memory of the SSEM (Williams–Kilburn tube): 32 lines of 32 bits.
 */
public class MemoryImpl extends AbstractPlugin implements Memory {
    private final MemoryContextImpl context = new MemoryContextImpl();
    private final MemoryImage image = new MemoryImage(context);
    private MemoryWindow window; // UI thread only

    public MemoryImpl(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(MemoryContext.class, context);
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
            window = new MemoryWindow(getDescriptor().getTitle(), applicationApi, context, image);
        }
        window.show();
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
