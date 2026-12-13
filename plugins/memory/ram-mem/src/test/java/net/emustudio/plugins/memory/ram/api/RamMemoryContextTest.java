/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ram.api;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextPool;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.AbstractCompiler;
import net.emustudio.emulib.plugin.compiler.AbstractCompilerContext;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.CompilerContext;
import net.emustudio.plugins.compiler.ram.ast.Instruction;
import net.emustudio.plugins.compiler.ram.ast.Value;
import net.emustudio.plugins.memory.ram.MemoryContextImpl;
import net.emustudio.plugins.memory.ram.MemoryImpl;
import net.emustudio.plugins.memory.ram.TestRamMemoryContextFactory;
import net.emustudio.programs.RamProgram;
import org.easymock.Capture;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InvalidClassException;
import java.io.ObjectOutputStream;
import java.nio.file.Path;
import java.util.*;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class RamMemoryContextTest {

    @Rule
    public TemporaryFolder tmpFolder = new TemporaryFolder();

    @Test
    public void testGetCellTypeClass() {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        assertEquals(RamInstruction.class, context.getCellTypeClass());
    }

    @Test
    public void configuredInputsAreIsolatedAndReturnedAsAnImmutableList() {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        RamValue value = createValue(42, "42");
        List<RamValue> configured = new ArrayList<>(List.of(value));
        context.setInputs(configured);
        configured.clear();
        List<RamValue> inputs = context.getInputs();
        assertEquals(List.of(value), inputs);
        assertThrows(UnsupportedOperationException.class, () -> inputs.add(value));
        context.setInputs(List.of());
        assertTrue(context.getInputs().isEmpty());
        assertEquals(List.of(value), inputs);
    }

    @Test
    public void deserializesLabelWithItsOriginalCase() throws Exception {
        File file = tmpFolder.newFile("test.bram");
        new RamProgram(Map.of(), Map.of(0, "start"), List.of()).write(file.toPath());
        MemoryContextImpl context = TestRamMemoryContextFactory.create();

        context.deserialize(file.getAbsolutePath());

        assertEquals(0, context.getSize());
        assertEquals("start", context.getLabel(0).orElseThrow().getLabel());
        assertTrue(context.getInputs().isEmpty());
    }

    @Test
    public void loadsTypedCellsLabelsAndInputsOnlyOnRequest() throws Exception {
        var previous = new Instruction(RamInstruction.Opcode.HALT, RamInstruction.Direction.DIRECT, 3, null, null);
        Capture<RamMemoryContext> registeredMemory = newCapture();
        CompilerBuilds compiler = new CompilerBuilds();
        ContextPool pool = createNiceMock(ContextPool.class);
        expect(pool.getCompiler(0L, RamProgram.class)).andReturn(compiler.output);
        pool.register(eq(0L), capture(registeredMemory), same(RamMemoryContext.class));
        replay(pool);
        ApplicationApi application = createNiceMock(ApplicationApi.class);
        expect(application.getContextPool()).andReturn(pool).anyTimes();
        replay(application);
        MemoryImpl memory = new MemoryImpl(0L, application, PluginSettings.UNAVAILABLE);
        RamMemoryContext context = registeredMemory.getValue();
        context.write(3, previous);
        context.setLabels(List.of(createLabel(3, "OLD")));
        context.setInputs(List.of(new Value(7)));
        var instruction = new Instruction(RamInstruction.Opcode.WRITE, RamInstruction.Direction.CONSTANT, 0,
                new Value("hello", false), null);
        var payload = new RamProgram(Map.of(0, instruction), Map.of(0, "START"),
                List.of(new Value(42), new Value("data", false)));
        var program = new CompiledProgram<>(payload, OptionalInt.empty(), List.of(), Map.of(),
                List.of());

        try {
            memory.initialize();
            compiler.publish(program);

            assertSame(program, compiler.output.getCompiledProgram().orElseThrow());
            var target = compiler.output.getCompiledProgramListeners().keySet().iterator().next();
            assertTrue(target.canLoadProgram(program));
            assertEquals(previous, context.read(3));
            assertEquals("OLD", context.getLabel(3).orElseThrow().getLabel());

            target.loadProgram(program);

            assertNull(context.read(3));
            assertTrue(context.getLabel(3).isEmpty());
            assertEquals(instruction, context.read(0));
            assertEquals("START", context.getLabel(0).orElseThrow().getLabel());
            assertEquals(42, context.getInputs().get(0).getNumberValue());
            assertEquals("data", context.getInputs().get(1).getStringValue());
        } finally {
            memory.destroy();
        }
    }

    @Test
    public void rejectsUnexpectedImageClassWithoutChangingMemory() throws Exception {
        MemoryContextImpl context = TestRamMemoryContextFactory.create();
        RamInstruction instruction = createNiceMock(RamInstruction.class);
        replay(instruction);
        context.write(7, instruction);
        context.setLabels(List.of(createLabel(7, "existing")));
        RamValue input = createValue(42, "42");
        context.setInputs(List.of(input));

        File file = tmpFolder.newFile("invalid.bram");
        try (ObjectOutputStream output = new ObjectOutputStream(new FileOutputStream(file))) {
            output.writeObject(Map.of(0, "incoming"));
            output.writeObject(List.of());
            output.writeObject(Map.of(0, new Date(0)));
        }

        assertThrows(InvalidClassException.class, () -> context.deserialize(file.getAbsolutePath()));
        assertSame(instruction, context.read(7));
        assertEquals("existing", context.getLabel(7).get().getLabel());
        assertEquals(List.of(input), context.getInputs());
    }

    @Test(expected = IOException.class)
    public void testSerializeToInvalidPathThrows() throws IOException {
        new RamProgram(Map.of(), Map.of(), List.of()).write(java.nio.file.Path.of("/nonexistent/dir/file.bram"));
    }

    private RamLabel createLabel(int address, String name) {
        RamLabel label = createNiceMock(RamLabel.class);
        expect(label.getAddress()).andReturn(address).anyTimes();
        expect(label.getLabel()).andReturn(name).anyTimes();
        replay(label);
        return label;
    }

    private RamValue createValue(int number, String repr) {
        RamValue value = createNiceMock(RamValue.class);
        expect(value.getNumberValue()).andReturn(number).anyTimes();
        expect(value.getStringRepresentation()).andReturn(repr).anyTimes();
        expect(value.getType()).andReturn(RamValue.Type.NUMBER).anyTimes();
        replay(value);
        return value;
    }

    private static final class CompilerBuilds extends AbstractCompiler {
        private final AbstractCompilerContext<RamProgram> output = new AbstractCompilerContext<>() {
            @Override
            public Class<RamProgram> getPayloadClass() {
                return RamProgram.class;
            }

            @Override
            public String getName() {
                return "Test compiler";
            }
        };

        private CompilerBuilds() {
            super(1L, ApplicationApi.UNAVAILABLE, PluginSettings.UNAVAILABLE);
        }

        void publish(CompiledProgram<RamProgram> program) {
            publishProgram(output, program);
        }

        @Override protected void compile(Path inputPath, Path outputPath) {}
        @Override public LexicalAnalyzer createLexer() { return null; }
        @Override public List<FileType> getSourceFileTypes() { return List.of(); }
        @Override public List<FileType> getOutputFileTypes() { return List.of(); }
    }

}
