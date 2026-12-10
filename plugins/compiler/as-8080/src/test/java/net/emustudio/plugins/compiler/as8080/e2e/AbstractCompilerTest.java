/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.e2e;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.annotations.MemoryAnnotations.Entry;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.payload.ByteBlock;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.plugins.compiler.as8080.Assembler8080;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected Assembler8080 compiler;
    protected CompilerContext<ByteCode> compilerContext;
    protected Optional<CompiledProgram<ByteCode>> publishedProgram = Optional.empty();

    @Before
    public void setUp() {
        Capture<CompilerContext<ByteCode>> registered = newCapture();
        ContextPool contextPool = createMock(ContextPool.class);
        contextPool.register(eq(0L), capture(registered), eq(CompilerContext.class));
        replay(contextPool);

        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(contextPool).anyTimes();
        replay(applicationApi);

        compiler = new Assembler8080(0L, applicationApi, PluginSettings.UNAVAILABLE);
        compilerContext = registered.getValue();
        compilerContext.addPublicationListener((program, loadable) -> publishedProgram = Optional.of(program));
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onStart() {
                publishedProgram = Optional.empty();
            }

            @Override
            public void onMessage(CompilerMessage message) {
            }
        });
    }

    protected Path compile(String content) {
        try {
            Path sourceFile = Files.writeString(folder.newFile().toPath(), content);
            Path outputFile = folder.newFile().toPath();

            compiler.compile(sourceFile, Optional.of(outputFile));
            return outputFile;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    protected CompiledProgram<ByteCode> compiledProgram() {
        return publishedProgram.orElseThrow();
    }

    protected List<Entry> mappings() {
        return publishedProgram.map(CompiledProgram::getSourceMappings).orElseGet(List::of);
    }

    protected List<Entry> mappingsAt(int address) {
        return mappings().stream().filter(entry -> entry.start <= address && address < entry.end)
                .collect(Collectors.toList());
    }

    protected Integer programLocation() {
        return publishedProgram.filter(program -> program.getEntryPoint().isPresent())
                .map(program -> program.getEntryPoint().getAsInt()).orElse(null);
    }

    protected Map<Integer, Byte> compiledBytes() {
        ByteCode byteCode = compiledProgram().getPayload();
        Map<Integer, Byte> bytes = new TreeMap<>();
        for (ByteBlock block : byteCode.getBlocks()) {
            byte[] data = block.getData();
            for (int offset = 0; offset < data.length; offset++) {
                bytes.put(block.getAddress() + offset, data[offset]);
            }
        }
        return bytes;
    }

    protected void assertProgram(int... bytes) {
        assertProgramWithStart(0, bytes);
    }

    protected void assertProgramWithStart(int startAddress, int... bytes) {
        Map<Integer, Byte> program = compiledBytes();
        for (int offset = 0; offset < bytes.length; offset++) {
            int address = startAddress + offset;
            assertEquals(Integer.toHexString(address), bytes[offset] & 0xFF,
                    program.getOrDefault(address, (byte) 0) & 0xFF);
        }
        assertTrue(program.keySet().stream().noneMatch(address -> address >= startAddress + bytes.length));
    }
}
