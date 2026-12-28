/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asZ80.e2e;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.plugins.compiler.asZ80.AssemblerZ80;
import org.easymock.Capture;
import org.junit.Before;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected final List<CompilerMessage> messages = new ArrayList<>();
    protected AssemblerZ80 compiler;
    protected CompilerContext<ByteCode> context;
    protected Annotations annotations;
    protected Path source;
    protected Path output;

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() throws Exception {
        Capture<CompilerContext<ByteCode>> capturedContext = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(CompilerContext.class), capture(capturedContext));
        expectLastCall().once();
        replay(pool);

        annotations = createNiceMock(Annotations.class);
        replay(annotations);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andAnswer(() -> annotations).anyTimes();
        replay(applicationApi);

        compiler = new AssemblerZ80(0L, applicationApi, createNiceMock(PluginSettings.class));
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                messages.add(message);
                if (message.getType() != CompilerMessage.Type.INFO) {
                    System.out.println(message);
                }
            }
        });
        compiler.initialize();
        verify(pool);
        context = capturedContext.getValue();

        source = folder.getRoot().toPath().resolve("program.asm");
        output = folder.getRoot().toPath().resolve("program.hex");
    }

    protected void compile(String content) {
        try {
            Files.writeString(source, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (!compiler.compile(source, output)) {
            throw new RuntimeException("Compilation failed");
        }
    }

    protected CompilerMessage firstError() {
        return messages.stream()
                .filter(message -> message.getType() == CompilerMessage.Type.ERROR)
                .findFirst()
                .orElseThrow();
    }

    protected byte[] memory() {
        byte[] memory = new byte[0x10000];
        ByteCode byteCode = context.getCompiledProgram().orElseThrow().getPayload();
        for (ByteCode.Block block : byteCode.getBlocks()) {
            System.arraycopy(block.getData(), 0, memory, block.getAddress(), block.getData().length);
        }
        return memory;
    }

    protected boolean isInProgram(int address) {
        ByteCode byteCode = context.getCompiledProgram().orElseThrow().getPayload();
        for (ByteCode.Block block : byteCode.getBlocks()) {
            if (address >= block.getAddress() && address < block.getAddress() + block.getData().length) {
                return true;
            }
        }
        return false;
    }

    protected void assertProgram(int... bytes) {
        byte[] memory = memory();
        for (int i = 0; i < bytes.length; i++) {
            assertEquals(
                    String.format("[addr=%x] expected=%x, but was=%x", i, bytes[i], memory[i]),
                    (byte) bytes[i], memory[i]
            );
        }
        for (int i = bytes.length; i < memory.length; i++) {
            assertEquals(String.format("[addr=%x] expected=%x, but was=%x", i, 0, memory[i]), 0, memory[i]);
        }
        assertTrue(Files.exists(output));
    }
}
