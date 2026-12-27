/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.memory;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.AbstractPlugin;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public class TestMemory extends AbstractPlugin implements Memory {
    private final MemoryCells cells = new MemoryCells();

    public TestMemory(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(MemoryContext.class, cells);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        CompilerContext<ByteCode> compiler = applicationApi.getContextPool().get(CompilerContext.class).orElse(null);
        if (compiler != null) {
            compiler.addProgramLoader("memory", new Loader());
        }
        applicationApi.getDebugging().register(Symbol.function(
                "mem", "Byte at an address", ValueType.number(8), List.of(ValueType.number(16)),
                arguments -> cells.peek((int) arguments.number(0))));

        Optional<Path> image = settings.getPath("image");
        if (image.isPresent()) {
            try {
                cells.write(0, Numbers.nativeBytesToBytes(Files.readAllBytes(image.get())));
            } catch (IOException | IndexOutOfBoundsException e) {
                throw new PluginInitializationException("Cannot load " + image.get(), e);
            }
        }
    }

    @Override
    public void reset() {
        // RAM keeps its content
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
        return false;
    }

    @Override
    public void showGUI() {
        throw new UnsupportedOperationException();
    }

    private final class Loader implements ProgramLoader<ByteCode> {
        @Override
        public boolean canLoad(CompiledProgram<ByteCode> program) {
            return true;
        }

        @Override
        public void load(CompiledProgram<ByteCode> program) throws IOException {
            for (ByteCode.Block block : program.getPayload().getBlocks()) {
                try {
                    cells.write(block.getAddress(), Numbers.nativeBytesToBytes(block.getData()));
                } catch (IndexOutOfBoundsException e) {
                    throw new IOException("The program does not fit in the memory", e);
                }
            }
        }
    }
}
