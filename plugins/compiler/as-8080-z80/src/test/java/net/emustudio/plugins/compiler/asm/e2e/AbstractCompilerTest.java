/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.e2e;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.plugins.compiler.asm.AssemblerCompiler;
import net.emustudio.plugins.compiler.asm.Dialect;
import net.emustudio.plugins.compiler.asm.Utils;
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
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public abstract class AbstractCompilerTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();
    protected final List<CompilerMessage> messages = new ArrayList<>();
    private final List<Annotation> added = new ArrayList<>();
    protected AssemblerCompiler compiler;
    protected CompilerContext<ByteCode> context;
    protected Path source;
    protected Path output;
    protected final Dialect dialect;

    protected AbstractCompilerTest(Dialect dialect) {
        this.dialect = dialect;
    }

    @SuppressWarnings("unchecked")
    @Before
    public void setUp() throws Exception {
        Capture<CompilerContext<ByteCode>> capturedContext = newCapture();
        ContextPool pool = createMock(ContextPool.class);
        pool.register(eq(CompilerContext.class), capture(capturedContext));
        expectLastCall().once();
        replay(pool);

        Annotations annotations = createNiceMock(Annotations.class);
        expect(annotations.add(anyInt(), anyInt(), anyObject(), anyString(), anyObject())).andAnswer(() -> {
            added.add(new Annotation(getCurrentArguments()));
            return null;
        }).anyTimes();
        replay(annotations);
        ApplicationApi applicationApi = createNiceMock(ApplicationApi.class);
        expect(applicationApi.getContextPool()).andReturn(pool).anyTimes();
        expect(applicationApi.getAnnotations()).andReturn(annotations).anyTimes();
        replay(applicationApi);

        PluginSettings settings = createMock(PluginSettings.class);
        expect(settings.getString(anyString())).andStubReturn(Optional.empty());
        expect(settings.getInt(anyString())).andStubReturn(Optional.empty());
        expect(settings.getBoolean(anyString())).andStubReturn(Optional.empty());
        replay(settings);

        compiler = Utils.createAssembler(dialect, applicationApi, settings);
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

    protected Path compile(String content) {
        try {
            Files.writeString(source, content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        compile(source, output);
        return output;
    }

    protected void compile(Path source) {
        compile(source, FileType.replaceExtension(source, compiler.getSourceFileTypes(), "hex"));
    }

    protected void compile(Path source, Path output) {
        added.clear();
        messages.clear();
        if (!compiler.compile(source, output)) {
            throw new RuntimeException("Compilation failed: " + firstError());
        }
    }

    protected List<Annotation> annotations() {
        return List.copyOf(added);
    }

    protected List<Annotation> annotations(Annotations.Kind kind) {
        return added.stream().filter(annotation -> annotation.kind == kind).collect(Collectors.toList());
    }

    protected List<Annotation> annotationsAt(int address) {
        return added.stream()
                .filter(annotation -> annotation.start <= address && address < annotation.end)
                .collect(Collectors.toList());
    }

    /**
     * Returns the position of the source line whose code is at the address.
     */
    protected SourceCodePosition sourceAt(int address) {
        return annotationsAt(address).stream()
                .filter(annotation -> annotation.kind == Annotations.Kind.SOURCE)
                .findFirst()
                .orElseThrow().source;
    }

    protected void onMessage(CompilerMessage.Type type, Consumer<CompilerMessage> listener) {
        compiler.addCompilerListener(new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                if (message.getType() == type) {
                    listener.accept(message);
                }
            }
        });
    }

    protected Integer programLocation() {
        return context.getCompiledProgram().filter(program -> program.getEntryPoint().isPresent())
                .map(program -> program.getEntryPoint().getAsInt()).orElse(null);
    }

    protected CompiledProgram<ByteCode> compiledProgram() {
        return context.getCompiledProgram().orElseThrow();
    }

    protected Map<Integer, Byte> compiledBytes() {
        Map<Integer, Byte> bytes = new TreeMap<>();
        for (ByteCode.Block block : compiledProgram().getPayload().getBlocks()) {
            byte[] data = block.getData();
            for (int offset = 0; offset < data.length; offset++) {
                bytes.put(block.getAddress() + offset, data[offset]);
            }
        }
        return bytes;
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

    protected static final class Annotation {
        public final int start;
        public final int end;
        public final Annotations.Kind kind;
        public final String text;
        public final SourceCodePosition source;

        private Annotation(Object[] arguments) {
            this.start = (Integer) arguments[0];
            this.end = (Integer) arguments[1];
            this.kind = (Annotations.Kind) arguments[2];
            this.text = (String) arguments[3];
            this.source = (SourceCodePosition) arguments[4];
        }

        @Override
        public String toString() {
            return kind + "[" + start + "," + end + ") '" + text + "' " + source;
        }
    }
}
