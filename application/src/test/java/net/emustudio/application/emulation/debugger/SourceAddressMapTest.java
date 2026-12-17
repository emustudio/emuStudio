/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.stubbing.Answer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static net.emustudio.application.TestCpu.context;
import static net.emustudio.application.TestCpu.mockCpu;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

public class SourceAddressMapTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final MemoryAnnotations annotations = new MemoryAnnotations();
    private final List<DebuggerSession> sessions = new ArrayList<>();

    @After
    public void closeSessions() {
        sessions.forEach(DebuggerSession::close);
    }

    @Test
    public void lookupsReuseTheProjectionUntilCompilerAnnotationsChange() throws Exception {
        Path source = source("program.asm", "NOP\nHALT\n");
        compiled(annotations, Map.of(1, Set.of(position(source, 1, 0)), 6, Set.of(position(source, 2, 0))));
        MemoryAnnotations engine = spy(annotations);
        SourceAddressMap map = capture(null, session(8, engine), source);
        clearInvocations(engine);

        for (int i = 0; i < 3; i++) {
            assertEquals(1, map.sourceAt(1).orElseThrow().position.line);
            assertEquals(2, map.sourceAt(6).orElseThrow().position.line);
            assertTrue(map.sourceAt(2).isEmpty());
            assertEquals(1, map.addressOf(position(source, 1, 0)).orElseThrow().address);
            map.foldBoundaries();
        }
        verify(engine, never()).all();

        compiled(engine, Map.of(2, Set.of(position(source, 2, 0))));

        assertTrue(map.sourceAt(1).isEmpty());
        assertTrue(map.addressOf(position(source, 1, 0)).isEmpty());
        assertEquals(2, map.addressOf(position(source, 2, 0)).orElseThrow().address);
        assertEquals(2, map.sourceAt(2).orElseThrow().position.line);
        verify(engine, times(1)).all();
    }

    @Test
    public void pointCompilerMetadataDoesNotInventInstructionCoverage() throws Exception {
        String text = "LD A,1\nDB 2\n";
        Path source = source("program.asm", text);
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0)), 2, Set.of(position(source, 2, 0))));

        SourceAddressMap map = capture(compiler(text, new Token(Token.RESERVED, 0, "LD")), source);

        assertTrue(map.sourceAt(0).orElseThrow().instruction);
        assertTrue(map.sourceAt(1).isEmpty());
        assertEquals(2, map.sourceAt(2).orElseThrow().position.line);
        assertFalse(map.sourceAt(2).orElseThrow().instruction);
        assertTrue(map.sourceAt(3).isEmpty());
    }

    @Test
    public void sourceRangesCoverEachByteAndNavigateBackToTheStatementStart() throws Exception {
        Path source = source("ranges.asm", "DB 1,2\nDB 3,4\n");
        SourceCodePosition first = position(source, 1, 0);
        SourceCodePosition second = position(source, 2, 0);
        annotations.replaceOwner(1, List.of(
                new MemoryAnnotations.Entry(1, 0, 1, 3, "source", "", first),
                new MemoryAnnotations.Entry(1, 1, 3, 5, "source", "", second)));

        SourceAddressMap map = capture(null, source);

        assertEquals(Optional.of(first), map.sourceAt(2).map(location -> location.position));
        assertEquals(Optional.of(second), map.sourceAt(3).map(location -> location.position));
        assertEquals(Optional.of(second), map.sourceAt(4).map(location -> location.position));
        assertTrue(map.sourceAt(5).isEmpty());
        assertEquals(Optional.of(1), map.addressOf(first).map(location -> location.address));
        assertEquals(Optional.of(3), map.addressOf(second).map(location -> location.address));
    }

    @Test
    public void replacingAnnotationsDuringCachedLookupDoesNotReturnTheOldBinding() throws Exception {
        Path source = source("cached-race.asm", "NOP\nHALT\n");
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        MemoryAnnotations engine = spy(annotations);
        SourceAddressMap map = capture(null, session(8, engine), source);
        doAnswer(afterFirstCall(() -> compiled(engine, Map.of(2, Set.of(position(source, 2, 0))))))
                .when(engine).get(anyLong(), anyLong());

        assertTrue(map.sourceAt(0).isEmpty());
        assertEquals(2, map.sourceAt(2).orElseThrow().position.line);
        assertEquals(2, map.addressOf(position(source, 2, 0)).orElseThrow().address);
    }

    @Test
    public void mappingAddedDuringLookupCannotAppearUniquelyMapped() throws Exception {
        Path source = source("concurrent.asm", "NOP\nHALT\n");
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        MemoryAnnotations engine = spy(annotations);
        SourceAddressMap map = capture(null, session(8, engine), source);
        // An unrelated label invalidates the cached projection, so the lookup projects again.
        engine.put(new MemoryAnnotations.Entry(3, 0, 3, 4, "label", "refresh", null));
        doAnswer(afterFirstCall(() -> engine.put(
                new MemoryAnnotations.Entry(2, 1, 0, 1, "source", "", position(source, 2, 0)))))
                .when(engine).all();

        assertTrue(map.sourceAt(0).isEmpty());
    }

    @Test
    public void memoryChangeDuringCaptureRejectsPublication() throws Exception {
        Path source = source("race.asm", "NOP\n");
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        MemoryAnnotations engine = spy(annotations);
        DebuggerSession session = session(8, engine);
        doAnswer(afterFirstCall(() -> session.editMachine(() -> null))).when(engine).all();

        IOException failure = assertThrows(IOException.class, () -> capture(null, session, source));

        assertTrue(failure.getMessage().contains("changed during capture"));
        assertEquals(1, engine.all().size());
    }

    @Test
    public void steppingKeepsCompiledSourceNavigation() throws Exception {
        String text = "NOP\nNOP\nHALT\n";
        Path source = source("stepping.asm", text);
        DebuggerTestMachine machine = new DebuggerTestMachine(new byte[][] {new byte[8]}, 8);
        try (DebuggerSession session = machine.session(null); EmulationController execution = machine.execution) {
            compiled(session.annotationEngine, Map.of(0, Set.of(position(source, 1, 0)),
                    1, Set.of(position(source, 2, 0)), 2, Set.of(position(source, 3, 0))));
            CompiledProgram<byte[]> program = new CompiledProgram<>(new byte[0], OptionalInt.empty(),
                    List.of(), Map.of(source, text), List.of());
            session.installCompiledProgram(mock(Compiler.class), program);
            SourceAddressMap map = session.sourceMappings().orElseThrow();

            for (int address = 1; address <= 2; address++) {
                if (address == 2) when(machine.cpu.step()).thenAnswer(call -> {
                    machine.memoryChanged(7);
                    return CPU.RunState.STATE_STOPPED_BREAK;
                });
                when(context(machine.cpu).getInstructionLocation()).thenReturn(address);
                execution.step().join();

                assertEquals(position(source, address + 1, 0), session.sourceAt(address).orElseThrow());
                assertEquals(address, map.addressOf(position(source, address + 1, 0)).orElseThrow().address);
            }

            // Memory writes by the running program keep the loaded program's bindings.
            machine.state(CPU.RunState.STATE_RUNNING);
            machine.memoryChanged(7);
            machine.state(CPU.RunState.STATE_STOPPED_BREAK);

            assertEquals(position(source, 3, 0), session.sourceAt(2).orElseThrow());
            assertEquals(2, map.addressOf(position(source, 3, 0)).orElseThrow().address);

            session.editMachine(() -> null);

            assertTrue(session.sourceAt(2).isEmpty());

            session.editMachine(() -> {
                session.installCompiledProgram(mock(Compiler.class), program);
                return null;
            });

            assertEquals(position(source, 3, 0), session.sourceAt(2).orElseThrow());
        }
    }

    @Test
    public void memoryEditMakesBindingsHistoricalWithoutErasingProvenance() throws Exception {
        Path source = source("history.asm", "NOP\n");
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        DebuggerSession session = session(8, annotations);
        SourceAddressMap map = capture(null, session, source);

        session.editMachine(() -> null);

        assertTrue(map.sourceAt(0).isEmpty());
        assertTrue(map.addressOf(position(source, 1, 0)).isEmpty());
        assertEquals(1, annotations.at(0).size());
    }

    @Test
    public void sparseSourceCaptureUsesAddressCapacityInsteadOfLoadedOccupancy() throws Exception {
        Path source = source("sparse.asm", "HALT\n");
        int address = Integer.MAX_VALUE - 1;
        compiled(annotations, Map.of(address, Set.of(position(source, 1, 0))));
        MemoryContext<Byte> memory = byteMemory();
        when(memory.getSize()).thenReturn(0);

        SourceAddressMap map = capture(null, session(Integer.MAX_VALUE, memory, annotations), source);

        assertEquals(address, map.sourceAt(address).orElseThrow().address);
        when(memory.getSize()).thenReturn(1);
        assertEquals(address, map.sourceAt(address).orElseThrow().address);
        verify(memory, never()).read(anyInt());
    }

    @Test
    public void ambiguousSourceLineOrAddressHasNoUniqueNavigation() throws Exception {
        Path source = source("program.asm", "DB 1,2\nNOP\nHALT\n");
        compiled(annotations, Map.of(
                0, Set.of(position(source, 1, 3)),
                1, Set.of(position(source, 1, 5)),
                2, Set.of(position(source, 2, 0), position(source, 3, 0))));

        SourceAddressMap map = capture(null, source);

        assertTrue(map.addressOf(position(source, 1, 0)).isEmpty());
        assertEquals(3, map.sourceAt(0).orElseThrow().position.column);
        assertEquals(5, map.sourceAt(1).orElseThrow().position.column);
        assertTrue(map.sourceAt(2).isEmpty());
        assertEquals(2, map.addressOf(position(source, 2, 0)).orElseThrow().address);
        assertEquals(2, map.addressOf(position(source, 3, 0)).orElseThrow().address);
    }

    @Test
    public void sourceMappingsUseCodePointColumnsAcrossCrLfAndTabs() throws Exception {
        String text = ";😀\r\n\t\"😀\" NOP\r\n";
        Path source = source("unicode.asm", text);
        // ANTLR compiler columns count code points; the supplementary character occupies one column.
        compiled(annotations, Map.of(0, Set.of(position(source, 2, 5))));

        SourceAddressMap map = capture(compiler(text, new Token(Token.RESERVED, text.indexOf("NOP"), "NOP")), source);

        assertEquals(5, map.sourceAt(0).orElseThrow().position.column);
        assertTrue(map.sourceAt(0).orElseThrow().instruction);
    }

    @Test
    public void labelsFoldAtTheirTargetPastCommentsButConstantsDoNot() throws Exception {
        String text = "value EQU 1\n😀entry: ; start\nNOP\nexit:\nNOP\n";
        Path source = source("labels.asm", text);
        Compiler compiler = compiler(text,
                new Token(Token.LABEL, 0, "value"),
                new Token(Token.LABEL, 14, "entry:"),
                new Token(Token.COMMENT, 21, "; start"),
                new Token(Token.LABEL, 33, "exit:"));
        compiled(annotations, Map.of(
                1, Set.of(position(source, 3, 0)),
                2, Set.of(position(source, 1, 0)),
                3, Set.of(position(source, 5, 0))));

        SourceAddressMap map = capture(compiler, source);

        assertEquals(1, map.addressOf(position(source, 2, 1)).orElseThrow().address);
        assertEquals(3, map.addressOf(position(source, 4, 0)).orElseThrow().address);
        assertEquals(Set.of(1, 3), map.foldBoundaries());
        assertTrue(annotations.all().stream().noneMatch(annotation -> annotation.kind.equals("label")));
    }

    @Test
    public void unsupportedCoordinatesAndEofAreNotClampedToBindings() throws Exception {
        Path source = source("invalid.asm", "NOP\r\n");
        compiled(annotations, Map.of(
                0, Set.of(position(source, 1, 0)),
                1, Set.of(position(source, 1, 3)),
                2, Set.of(position(source, 2, 0)),
                3, Set.of(position(source, 0, 0)),
                4, Set.of(position(source, 1, Integer.MAX_VALUE))));

        SourceAddressMap map = capture(null, source);

        assertTrue(map.sourceAt(0).isPresent());
        for (int address = 1; address < 5; address++) assertTrue(map.sourceAt(address).isEmpty());
    }

    @Test
    public void recompilingKeepsEarlierMapsAndAnnotationsOfOtherOwners() throws Exception {
        Path source = source("recompile.asm", "NOP\n");
        annotations.put(new MemoryAnnotations.Entry(99, 1, 2, 3, "label", "user", null));
        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        DebuggerSession session = session(8, annotations);
        SourceAddressMap first = capture(null, session, source);

        compiled(annotations, Map.of(0, Set.of(position(source, 1, 0))));
        SourceAddressMap second = capture(null, session, source);

        assertTrue(first.sourceAt(0).isPresent());
        assertTrue(second.sourceAt(0).isPresent());
        assertEquals("user", annotations.get(99, 1).text);
    }

    @Test
    public void forwardMappingUsesTheFullExtentOfAMultilineToken() throws Exception {
        String text = "/* first\nsecond */\nNOP\n";
        Path source = source("multiline.asm", text);
        compiled(annotations, Map.of(1, Set.of(position(source, 1, 0))));

        SourceAddressMap map = capture(compiler(text, new Token(Token.COMMENT, 0, "/* first\nsecond */")), source);

        assertEquals(1, map.addressOf(position(source, 2, 0)).orElseThrow().address);
        assertTrue(map.addressOf(position(source, 3, 0)).isEmpty());
    }

    @Test
    public void sameBasenameInDifferentDirectoriesAndRepeatedSourceSpanStayDistinct() throws Exception {
        Path left = Files.writeString(temporary.newFolder("left").toPath().resolve("same.asm"), "NOP\n");
        Path right = Files.writeString(temporary.newFolder("right").toPath().resolve("same.asm"), "NOP\n");
        compiled(annotations, Map.of(
                0, Set.of(position(left, 1, 0)), 1, Set.of(position(left, 1, 0)), 2, Set.of(position(right, 1, 0))));

        SourceAddressMap map = capture(null, left, right);

        assertTrue(map.addressOf(position(left, 1, 0)).isEmpty());
        assertEquals(2, map.addressOf(position(right, 1, 0)).orElseThrow().address);
        assertEquals(1, map.sourceAt(0).orElseThrow().position.line);
        assertEquals(1, map.sourceAt(1).orElseThrow().position.line);
    }

    @Test
    public void sourceMappingsDoNotRequireByteCells() throws Exception {
        Path source = source("words.asm", "LOAD 1\n");
        compiled(annotations, Map.of(1, Set.of(position(source, 1, 0))));
        @SuppressWarnings("unchecked") MemoryContext<Integer> memory = mock(MemoryContext.class);
        when(memory.getCellTypeClass()).thenReturn(Integer.class);

        SourceAddressMap map = capture(null, session(8, memory, annotations), source);

        assertEquals(1, map.sourceAt(1).orElseThrow().address);
        verify(memory, never()).read(anyInt());
    }

    @Test
    public void staleCompilerInputIsRejectedDuringCapture() throws Exception {
        Path source = source("program.asm", "HALT\n");

        IOException failure = assertThrows(IOException.class,
                () -> SourceAddressMap.capture(null, Map.of(source, "NOP\n"), session(8, annotations)));

        assertTrue(failure.getMessage().contains("Source changed since compilation"));
    }

    @Test
    public void annotationFromUncapturedInputIsRejected() throws Exception {
        Path source = source("program.asm", "NOP\n");
        Path included = source("include.asm", "HALT\n");
        compiled(annotations, Map.of(0, Set.of(position(included, 1, 0))));

        IOException failure = assertThrows(IOException.class, () -> capture(null, source));

        assertTrue(failure.getMessage().contains("Source was not captured during compilation"));
    }

    @Test
    public void inputsChangeOnlyWhenTheirContentOnDiskDiffers() throws Exception {
        Path source = source("program.asm", "NOP\r\nHALT\r\n");
        SourceAddressMap map = capture(null, source);

        Files.setLastModifiedTime(source, FileTime.fromMillis(Files.getLastModifiedTime(source).toMillis() + 10_000));

        assertTrue(map.inputsUnchanged());
        assertTrue(map.matches(source, "NOP\nHALT\n"));

        Files.writeString(source, "HALT\r\n");

        assertFalse(map.inputsUnchanged());
        assertFalse(map.matches(source, "HALT\n"));
        assertTrue(map.matches(source, "NOP\nHALT\n"));
    }

    @Test
    public void compilerInputsWithoutMemoryRetainReportedTextAndAnalyzeEachPathOnce() throws Exception {
        Path root = source("root.asm", "include child.asm\n");
        Path child = source("child.asm", "include root.asm\n");
        LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
        Compiler compiler = mock(Compiler.class);
        when(compiler.createLexer()).thenReturn(lexer);
        Map<Path, String> texts = new LinkedHashMap<>();
        texts.put(root, "include child.asm\n");
        texts.put(child, "include root.asm\n");
        texts.put(child.getParent().resolve(".").resolve(child.getFileName()), "include root.asm\n");

        SourceAddressMap map = SourceAddressMap.capture(compiler, texts, session(0, null, annotations));

        assertEquals(Set.of(root, child), map.sourceFiles());
        assertTrue(map.matches(root, "include child.asm\n"));
        assertTrue(map.matches(child, "include root.asm\n"));
        verify(lexer, times(1)).analyze("include child.asm\n");
        verify(lexer, times(1)).analyze("include root.asm\n");
    }

    private SourceAddressMap capture(Compiler compiler, Path... sources) throws IOException {
        return capture(compiler, session(8, annotations), sources);
    }

    /** Captures the sources with their current text on disk. */
    private static SourceAddressMap capture(Compiler compiler, DebuggerSession session, Path... sources)
            throws IOException {
        Map<Path, String> texts = new LinkedHashMap<>();
        for (Path source : sources) texts.put(source, Files.readString(source));
        return SourceAddressMap.capture(compiler, texts, session);
    }

    private DebuggerSession session(int size, MemoryAnnotations engine) {
        return session(size, byteMemory(), engine);
    }

    private DebuggerSession session(int size, MemoryContext<?> memory, MemoryAnnotations engine) {
        CPU cpu = mockCpu();
        when(cpu.getAddressSpaceSize()).thenReturn(size);
        DebuggerSession session = new DebuggerSession(cpu, "Test CPU", context(cpu), memory, null, engine);
        sessions.add(session);
        return session;
    }

    @SuppressWarnings("unchecked")
    private static MemoryContext<Byte> byteMemory() {
        return mock(MemoryContext.class);
    }

    private Path source(String name, String text) throws IOException {
        return Files.writeString(temporary.newFile(name).toPath().toAbsolutePath().normalize(), text);
    }

    private static SourceCodePosition position(Path file, int line, int column) {
        return SourceCodePosition.of(line, column, file.toString());
    }

    private static Compiler compiler(String text, Token... tokens) {
        LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
        when(lexer.analyze(text)).thenReturn(List.of(tokens));
        Compiler compiler = mock(Compiler.class);
        when(compiler.createLexer()).thenReturn(lexer);
        return compiler;
    }

    /** Replaces the compiler-owned source annotations; each position annotates one cell. */
    private static void compiled(MemoryAnnotations engine, Map<Integer, Set<SourceCodePosition>> positions) {
        List<MemoryAnnotations.Entry> entries = new ArrayList<>();
        positions.forEach((address, atAddress) -> atAddress.forEach(position -> entries.add(
                new MemoryAnnotations.Entry(1, entries.size(), address, address + 1, "source", "", position))));
        engine.replaceOwner(1, entries);
    }

    private static Answer<Object> afterFirstCall(ThrowingRunnable change) {
        AtomicBoolean first = new AtomicBoolean(true);
        return call -> {
            Object result = call.callRealMethod();
            if (first.getAndSet(false)) change.run();
            return result;
        };
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
