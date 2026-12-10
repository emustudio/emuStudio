/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.brainduck;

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
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected CompilerBrainduck compiler;
    protected CompilerContext<ByteCode> compilerContext;
    protected Optional<CompiledProgram<ByteCode>> publishedProgram = Optional.empty();

    @Before
    public void setUp() {
        Capture<CompilerContext<ByteCode>> registered = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(0L), capture(registered), eq(CompilerContext.class));
        replay(pool);
        ApplicationApi applicationApi = createMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        replay(applicationApi);

        compiler = new CompilerBrainduck(0L, applicationApi, PluginSettings.UNAVAILABLE);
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

    protected Path compile(String content) throws Exception {
        Path sourceFile = Files.writeString(folder.newFile().toPath(), content);
        Path outputFile = folder.newFile().toPath();

        compiler.compile(sourceFile, Optional.of(outputFile));
        return sourceFile;
    }

    protected CompiledProgram<ByteCode> compiledProgram() {
        return publishedProgram.orElseThrow();
    }

    protected List<Entry> mappingsAt(int address) {
        return compiledProgram().getSourceMappings().stream()
                .filter(entry -> entry.start <= address && address < entry.end)
                .collect(Collectors.toList());
    }

    void assertProgram(int... bytes) {
        ByteCode byteCode = compiledProgram().getPayload();
        List<ByteBlock> blocks = byteCode.getBlocks();
        byte[] expected = new byte[bytes.length];
        for (int offset = 0; offset < bytes.length; offset++) {
            expected[offset] = (byte) bytes[offset];
        }
        assertEquals(1, blocks.size());
        assertEquals(0, blocks.get(0).getAddress());
        assertArrayEquals(expected, blocks.get(0).getData());
    }
}
