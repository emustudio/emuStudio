/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui;

import net.emustudio.application.TestCompilation;
import net.emustudio.application.TestCpu;
import net.emustudio.application.compilation.CompilerSession;
import net.emustudio.application.compilation.ProgramLoadTarget;
import net.emustudio.application.compilation.PublishedProgram;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.SourceAddressMap;
import net.emustudio.application.gui.debugger.DebugTableImpl;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.debugger.DebuggerPanel;
import net.emustudio.application.gui.debugger.EmulatorPanel;
import net.emustudio.application.gui.editor.CompileAction;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.*;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerContext.CompiledProgramListener;
import net.emustudio.emulib.plugin.compiler.payload.Artifact;
import net.emustudio.emulib.plugin.compiler.payload.ByteCode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.rules.Timeout;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static net.emustudio.application.TestCpu.mockCpu;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class SourceNavigationTest extends AbstractSwingTest {
    private static final String PROGRAM = "first: nop\nsecond: nop\nthird: nop\n";

    @Rule public TemporaryFolder files = new TemporaryFolder();
    @Rule public Timeout timeout = Timeout.seconds(10);
    private Fixture fixture;

    @After
    public void closeFixture() {
        if (fixture != null) fixture.close();
    }

    @Test
    public void loadedBuildLabelsTheListingWithoutTintingRowsUntilTheSourceChanges() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        Color plain = onEdt(f.table::getBackground);

        assertEquals("label", onEdt(() -> f.table.getColumnName(0)));
        assertEquals(List.of("first", "second", "third", ""), f.labels());
        assertFalse(onEdt(() -> f.table.isCellEditable(1, 0)));
        assertEquals(List.of(plain, plain), List.of(f.labelBackground(1), f.labelBackground(3)));

        runOnEdt(() -> f.table.setRowSelectionInterval(1, 1));

        assertEquals(onEdt(f.table::getSelectionBackground), f.labelBackground(1));

        f.edit("; edited\n");

        assertEquals(List.of("", "", "", ""), f.labels());
    }

    @Test
    public void programWithoutSourcesClearsNavigationAndLabels() throws Exception {
        Fixture f = fixture();
        f.loadBuild();

        runOnEdt(() -> {
            f.session.installCompiledProgram(f.compiler, f.build(Map.of(), List.of()));
            f.table.clearSelection();
        });
        f.sourceLine(2);

        assertTrue(f.session.sourceMappings().isEmpty());
        assertTrue(f.session.sourceAt(2).isEmpty());
        assertEquals(-1, f.selectedRow());
        assertEquals(List.of("", "", "", ""), f.labels());
    }

    @Test
    public void sourceLinesAndListingRowsFollowEachOtherWithoutMovingThePc() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();

        List<Integer> rowsForLines3To1To2 = List.of(f.rowFor(3), f.rowFor(1), f.rowFor(2));
        List<Integer> linesForRows0And2 = List.of(f.lineFor(0), f.lineFor(2));

        assertEquals(List.of(2, 0, 1), rowsForLines3To1To2);
        assertEquals(List.of(1, 3), linesForRows0And2);
        verify(f.cpu, never()).setInstructionLocation(anyInt());
    }

    @Test
    public void staleSourcesStopFollowingUntilTheBuiltTextIsBackOnDisk() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(2);

        f.edit("; edited\n");
        int rowWhileDirty = f.rowFor(3);
        f.save();
        int rowAfterSavingTheEdit = f.rowFor(3);
        runOnEdt(() -> f.pane.setText(PROGRAM));
        f.save();
        int rowAfterRestoringTheBuiltText = f.rowFor(3);
        f.sourceLine(2);
        Files.writeString(f.path, "; externally saved\n" + PROGRAM);
        int rowAfterAnExternalEdit = f.rowFor(3);

        assertEquals(1, rowWhileDirty);
        assertEquals(1, rowAfterSavingTheEdit);
        assertEquals(2, rowAfterRestoringTheBuiltText);
        assertEquals(1, rowAfterAnExternalEdit);
        assertEquals(PROGRAM, onEdt(f.pane::getText));
        verify(f.cpu, never()).setInstructionLocation(anyInt());
    }

    @Test
    public void runningCpuBlocksSourceFollowingAndPausingReturnsToThePc() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(2);

        f.running(true);
        int rowWhileRunning = f.rowFor(3);
        f.edit("; edited while running\n");
        f.running(false);
        f.sourceLine(3);

        assertEquals(1, rowWhileRunning);
        assertEquals(0, f.selectedAddress());
        verify(f.cpu, never()).setInstructionLocation(anyInt());
    }

    @Test
    public void resizedAddressSpaceRejectsOldMappingsInBothDirections() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(2);
        long revision = f.session.memoryRevision();

        when(f.cpu.getAddressSpaceSize()).thenReturn(64);
        int observedSize = f.session.addressSpaceSize();
        int rowForLine3 = f.rowFor(3);
        int lineForRow0 = f.lineFor(0);

        assertEquals(64, observedSize);
        assertTrue(f.session.memoryRevision() > revision);
        assertEquals(1, rowForLine3);
        assertEquals(3, lineForRow0);
        verify(f.cpu, never()).setInstructionLocation(anyInt());
    }

    @Test
    public void machineEditRejectsTheCapturedMappingButKeepsAnnotations() throws Exception {
        Fixture f = fixture();
        f.loadBuild();

        f.session.editMachine(() -> null);

        assertTrue(f.annotations.at(2).stream().anyMatch(entry -> entry.source != null));
        assertTrue(f.session.sourceAt(2).isEmpty());
    }

    @Test
    public void failedBuildWithdrawsTheLoadActionAndKeepsTheLoadedSourceMapping() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        SourceAddressMap loadedSources = f.session.sourceMappings().orElseThrow();
        f.publishWhenCompiled(f.build());
        f.compileInEditor();
        JButton previousLoadButton = onEdt(f::loadButton);

        f.failBuildInEditor();

        assertNull(onEdt(previousLoadButton::getParent));
        assertSame(loadedSources, f.session.sourceMappings().orElseThrow());
        assertTrue(f.session.sourceAt(2).isPresent());
    }

    @Test
    public void cpuResetFailureDoesNotPublishCompilerAnnotations() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        MemoryAnnotations.Entry loadedAnnotation = f.annotations.get(7, 1);
        IllegalStateException failure = new IllegalStateException("CPU reset failed");
        doThrow(failure).when(f.cpu).reset(0);

        CompletionException result = assertThrows(CompletionException.class, () -> f.load(f.build()).join());

        assertSame(failure, result.getCause());
        assertSame(loadedAnnotation, f.annotations.get(7, 1));
        assertTrue(f.session.sourceAt(2).isEmpty());
    }

    @Test
    public void stepAndRunBeforeQueuedSwingUpdatesKeepLoadedSourceMappings() throws Exception {
        Fixture f = fixture();
        CompiledProgram<?> program = f.build();
        when(f.cpu.step()).thenReturn(CPU.RunState.STATE_STOPPED_BREAK);

        List<Boolean> mappedAfterStepAndRun = onEdt(() -> {
            f.load(program).join();
            f.execution.step().join();
            boolean mappedAfterStep = f.session.sourceAt(2).isPresent();
            f.execution.start().join();
            return List.of(mappedAfterStep, f.session.sourceAt(2).isPresent());
        });
        f.running(false);
        int row = f.rowFor(2);

        assertEquals(List.of(true, true), mappedAfterStepAndRun);
        assertEquals(1, row);
    }

    @Test
    public void loadFromCompilerOutputUsesTheOfferedBuildWithoutItsFile() throws Exception {
        Fixture f = fixture();
        CompiledProgram<?> program = f.build();
        Path artifact = program.getArtifacts().get(0).getPath();
        Files.writeString(artifact, "original artifact");
        f.publishWhenCompiled(program);
        f.running(true);

        f.compileInEditor();

        assertTrue(onEdt(() -> f.loadButton().isEnabled()));
        assertNull(f.loadedBuild.get());
        verify(f.cpu, never()).reset(anyInt());
        assertTrue(f.session.sourceMappings().isEmpty());

        Files.delete(artifact);
        f.loadFromCompilerOutput();

        assertSame(program, f.loadedBuild.get());
        assertTrue(f.session.sourceAt(2).isPresent());
    }

    @Test
    public void instructionSelectionSurvivesViewSwitchAndRowCountRefresh() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(3);

        f.showInstructions();
        int rowAfterViewSwitch = f.selectedRow();
        runOnEdt(f.model::fireTableDataChanged);

        assertEquals(2, rowAfterViewSwitch);
        assertEquals(2, f.selectedRow());
        assertEquals(3, f.line());
    }

    @Test
    public void listingFollowsThePcWhenSteppingStops() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(3);
        when(TestCpu.context(f.cpu).getInstructionLocation()).thenReturn(2);

        f.running(true);
        f.running(false);

        assertEquals(2, f.selectedAddress());
    }

    @Test
    public void loadingMapsTheSourceSelectedWhenCompileWasPressed() throws Exception {
        Fixture f = fixture();
        Path otherSource = files.newFile("other.asm").toPath();
        Files.writeString(otherSource, PROGRAM);
        CompiledProgram<?> buildFromFirstEditor = f.build();
        doAnswer(call -> {
            runOnEdt(() -> assertTrue(f.editor.openFile(otherSource)));
            f.publishedBuild.set(buildFromFirstEditor);
            return null;
        }).when(f.compiler).compile(eq(f.path), eq(Optional.empty()));

        f.compileInEditor();
        f.loadFromCompilerOutput();
        f.showInstructions();
        JMenuItem goToSource = goToSourceItem(f.table);

        assertTrue(onEdt(() -> goToSourceEnabledAt(f.table, 1)));
        triggerButton(goToSource);
        assertEquals(SourceCodePosition.of(2, 8, f.path.toString()), f.shownSource.get());
        assertFalse(onEdt(() -> goToSourceEnabledAt(f.table, 3)));
    }

    @Test
    public void explicitSourceJumpsRejectUnsavedEditorChanges() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.getCPU()).thenReturn(Optional.of(f.cpu));
        EmulatorPanel emulator = onEdt(() -> {
            DebugTableModel model = new DebugTableModel();
            model.setCPU(f.cpu, f.session.cpuContext);
            return new EmulatorPanel(new JFrame(), computer, model,
                    mock(Dialogs.class), f.execution, f.memory, f.shownSource::set, new EmuStudioGui());
        });
        DebuggerPanel panel = emulator.getDebuggerPanel().orElseThrow();
        SourceNavigation navigation = onEdt(() -> new SourceNavigation(f.session, f.editor, panel));
        showInFrame(emulator);
        JTable listing = findComponent(panel, JTable.class, t -> true);
        JMenuItem goToSource = goToSourceItem(listing);
        int row = onEdt(() -> rowAt(listing, 0));
        SourceCodePosition firstLine = SourceCodePosition.of(1, 7, f.path.toString());
        try {
            assertTrue(onEdt(() -> goToSourceEnabledAt(listing, row)));
            triggerButton(goToSource);
            assertEquals(firstLine, f.shownSource.getAndSet(null));

            // Unsaved edits block both the menu item and the double-click shortcut.
            f.edit("; edited\n");
            triggerButton(goToSource);
            runOnEdt(() -> doubleClick(listing, row));
            assertNull(f.shownSource.get());
            assertFalse(onEdt(() -> goToSourceEnabledAt(listing, row)));

            runOnEdt(() -> f.pane.setText(PROGRAM));
            runOnEdt(() -> doubleClick(listing, row));
            assertEquals(firstLine, f.shownSource.get());
        } finally {
            runOnEdt(() -> {
                navigation.close();
                emulator.close();
            });
        }
    }

    @Test
    public void loadPublishesSourcesAfterCpuResetAndBeforeCommandCompletion() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        CountDownLatch resetting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> {
            resetting.countDown();
            assertTrue(release.await(2, TimeUnit.SECONDS));
            return null;
        }).when(f.cpu).reset(0);
        CompiledProgram<?> program = f.build();

        CompletableFuture<Void> loading = f.load(program);
        try {
            assertTrue(resetting.await(2, TimeUnit.SECONDS));
            assertTrue(f.session.sourceAt(2).isEmpty());
            assertFalse(loading.isDone());
        } finally {
            release.countDown();
        }
        loading.get(2, TimeUnit.SECONDS);
        runOnEdt(f.navigation::programLoaded);

        assertFalse(f.session.isSourceSteppingUnavailable());
        assertTrue(f.session.sourceAt(2).isPresent());
        assertEquals(1, f.rowFor(2));
        assertEquals("second", onEdt(() -> f.table.getValueAt(1, 0)));
    }

    @Test
    public void nestedCompilerInputsNavigateAndRejectDiskOrBufferEdits() throws Exception {
        Fixture f = fixture(PROGRAM + "include 'one.inc'\n");
        Path include = f.path.resolveSibling("one.inc");
        Path nested = Files.createDirectory(f.path.resolveSibling("sub")).resolve("two.inc");
        String includeText = "include 'sub/two.inc'\r\n";
        String nestedText = "nop\n";
        Files.writeString(include, includeText);
        Files.writeString(nested, nestedText);
        CompiledProgram<?> program = f.build(Map.of(f.path, f.text, include, includeText, nested, nestedText), List.of(
                new MemoryAnnotations.Entry(7, 0, 0, 1, "source", "",
                        SourceCodePosition.of(1, 7, f.path.toString())),
                new MemoryAnnotations.Entry(7, 1, 2, 3, "source", "",
                        SourceCodePosition.of(1, 0, nested.toString()))));
        f.load(program).join();
        runOnEdt(f.navigation::programLoaded);
        SourceAddressMap snapshot = f.session.sourceMappings().orElseThrow();

        assertEquals(Set.of(f.path, include, nested), snapshot.sourceFiles());
        assertTrue(snapshot.inputsUnchanged());

        f.showInstructions();
        f.selectRow(1);
        assertEquals(nested.toString(), f.currentFile());

        // An unsaved edit in the nested buffer blocks following back to the main file.
        TextEditorPane nestedPane = findComponent((Container) f.editor.getView(),
                TextEditorPane.class, pane -> nestedText.equals(pane.getText()));
        runOnEdt(() -> nestedPane.insert("; unsaved edit\n", 0));
        f.selectRow(0);
        assertTrue(snapshot.inputsUnchanged());
        assertEquals(nested.toString(), f.currentFile());

        runOnEdt(() -> nestedPane.setText(nestedText));
        f.selectRow(1);
        f.selectRow(0);
        assertEquals(f.path.toString(), f.currentFile());

        Files.writeString(nested, "hlt\n");
        f.selectRow(1);
        assertFalse(snapshot.inputsUnchanged());
        assertEquals(f.path.toString(), f.currentFile());
    }

    @Test
    public void editedIncludeDisablesSourceSteppingButStillLoadsTheProgram() throws Exception {
        Fixture f = fixture();
        Path include = Files.writeString(f.path.resolveSibling("body.inc"), "nop\n");
        CompiledProgram<?> program = f.build(Map.of(f.path, f.text, include, "nop\n"), List.of(
                new MemoryAnnotations.Entry(7, 0, 2, 3, "source", "",
                        SourceCodePosition.of(1, 0, include.toString()))));
        Files.writeString(include, "hlt\n");
        when(f.cpu.step()).thenReturn(CPU.RunState.STATE_STOPPED_BREAK);

        f.load(program).join();
        CPU.RunState step = f.execution.step().join();

        assertTrue(f.session.isSourceSteppingUnavailable());
        assertSame(program, f.loadedBuild.get());
        assertTrue(f.session.sourceMappings().isEmpty());
        assertTrue(f.session.sourceAt(2).isEmpty());
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, step);
    }

    @Test
    public void changesDuringCompilationNeverBindNewSourceToOldAddresses() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(2);
        String changed = "third: nop\nfirst: nop\nsecond: nop\n";
        doAnswer(call -> {
            CompiledProgram<?> previousSources = f.build();
            Files.writeString(f.path, changed);
            runOnEdt(() -> f.pane.setText(changed));
            f.publishedBuild.set(previousSources);
            return null;
        }).when(f.compiler).compile(eq(f.path), eq(Optional.empty()));

        f.compileInEditor();
        f.loadFromCompilerOutput();

        assertTrue(f.session.sourceAt(2).isEmpty());
        assertEquals(1, f.rowFor(3));
    }

    @Test
    public void closedSourceNavigationStopsFollowingSourceLines() throws Exception {
        Fixture f = fixture();
        f.loadBuild();
        f.showInstructions();
        f.sourceLine(3);

        runOnEdt(f.navigation::close);
        int row = f.rowFor(2);

        assertEquals(2, row);
    }

    private Fixture fixture() throws Exception {
        return fixture(PROGRAM);
    }

    private Fixture fixture(String program) throws Exception {
        fixture = new Fixture(program);
        return fixture;
    }

    private JMenuItem goToSourceItem(JTable listing) {
        return findComponent(listing.getComponentPopupMenu(), JMenuItem.class,
                item -> "Go to source".equals(item.getText()));
    }

    private boolean goToSourceEnabledAt(JTable listing, int row) {
        listing.setRowSelectionInterval(row, row);
        JPopupMenu popup = listing.getComponentPopupMenu();
        for (var listener : popup.getPopupMenuListeners()) {
            listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
        }
        return goToSourceItem(listing).isEnabled();
    }

    private static int rowAt(JTable listing, int address) {
        DebugTableModel model = (DebugTableModel) listing.getModel();
        return IntStream.range(0, model.getRowCount())
                .filter(row -> model.getLocationAt(row) == address).findFirst().orElseThrow();
    }

    private static void doubleClick(JTable listing, int row) {
        Rectangle cell = listing.getCellRect(row, 0, true);
        listing.dispatchEvent(new MouseEvent(listing, MouseEvent.MOUSE_CLICKED, 1, 0,
                cell.x + 1, cell.y + 1, 2, false, MouseEvent.BUTTON1));
    }

    /**
     * A paused debugger with a 2-byte "nop" decoder and a 4-row listing at addresses 0, 2, 4 and 6,
     * wired to an editor showing {@code program.asm}. {@link #build()} maps source lines 1-3 to
     * addresses 0, 2 and 4 and labels them first, second and third.
     */
    private final class Fixture implements AutoCloseable {
        final String text;
        final Path path;
        final CPU cpu = mockCpu();
        final Compiler compiler = mock(Compiler.class);
        final MemoryContext<Byte> memory;
        final MemoryAnnotations annotations = new MemoryAnnotations();
        final DebuggerSession session;
        final EmulationController execution;
        final TabbedEditor editor;
        final TextEditorPane pane;
        final DebugTableModel model;
        final DebuggerPanel debugger;
        final JTable table;
        final SourceNavigation navigation;
        final CompilerOutputPanel compilerOutput;
        final CompileAction compileAction;
        final AtomicReference<SourceCodePosition> shownSource = new AtomicReference<>();
        final AtomicReference<CompiledProgram<?>> loadedBuild = new AtomicReference<>();
        final AtomicReference<CompiledProgram<?>> publishedBuild = new AtomicReference<>();
        final AtomicReference<CountDownLatch> loadFinished = new AtomicReference<>();

        @SuppressWarnings("unchecked")
        Fixture(String program) throws Exception {
            text = program;
            path = files.newFile("program.asm").toPath();
            Files.writeString(path, text);
            memory = mock(MemoryContext.class);
            when(memory.getSize()).thenReturn(32);
            when(memory.getCellTypeClass()).thenReturn(Byte.class);
            when(memory.read(anyInt())).thenReturn((byte) 0);
            when(cpu.getAddressSpaceSize()).thenReturn(32);
            when(cpu.execute()).thenAnswer(call -> {
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                }
                return CPU.RunState.STATE_RUNNING;
            });
            Decoder decoder = mock(Decoder.class);
            when(decoder.decode(anyInt())).thenAnswer(call -> DecodedInstruction.of(call.getArgument(0), 2, "nop", "00"));
            when(cpu.getDecoder()).thenReturn(decoder);
            LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
            when(compiler.createLexer()).thenReturn(lexer);
            when(lexer.analyze(anyString())).thenReturn(labelTokens());

            session = new DebuggerSession(cpu, "Source navigation CPU", TestCpu.context(cpu), memory, null, annotations);
            execution = new EmulationController(cpu, session.cpuContext, null, List.of(), compiler);
            execution.attachDebugger(session);
            editor = onEdt(() -> new TabbedEditor(mock(Dialogs.class), compiler));
            assertTrue(onEdt(() -> editor.openFile(path)));
            pane = findComponent((Container) editor.getView(), TextEditorPane.class, p -> true);
            model = onEdt(this::fourRowListing);
            debugger = onEdt(() -> {
                EmuStudioGui gui = new EmuStudioGui();
                DebugTableImpl listing = new DebugTableImpl(model);
                JPanel instructions = new JPanel(new BorderLayout());
                instructions.add(gui.scrollPane(listing));
                return new DebuggerPanel(session, execution, listing, instructions, shownSource::set, () -> {}, gui);
            });
            table = findComponent(debugger, JTable.class, t -> true);
            runOnEdt(() -> table.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting() && debugger.isInstructionView() && table.getSelectedRow() >= 0)
                    debugger.followAddress(model.getLocationAt(table.convertRowIndexToModel(table.getSelectedRow())));
            }));
            navigation = onEdt(() -> new SourceNavigation(session, editor, debugger));
            showInFrame(debugger);

            CompilerSession compilation = TestCompilation.compilationWithCompiler(compiler);
            doAnswer(call -> TestCompilation.compile(call)
                    .thenApply(ignored -> Optional.ofNullable(publishedBuild.getAndSet(null)).map(this::publication)))
                    .when(compilation).compileAsync(any(), any(), any());
            compilerOutput = onEdt(() -> new CompilerOutputPanel(new EmuStudioGui(), editor::setPosition));
            compileAction = onEdt(() -> {
                CompileAction action = new CompileAction(compilation, execution, mock(Dialogs.class), editor, compilerOutput, () -> {});
                action.setProgramLoaded(() -> {
                    navigation.programLoaded();
                    loadFinished.getAndSet(null).countDown();
                });
                return action;
            });
        }

        private List<Token> labelTokens() {
            List<Token> tokens = new ArrayList<>();
            for (String name : List.of("first:", "second:", "third:")) {
                int start = text.indexOf(name);
                int end = text.indexOf('\n', start);
                tokens.add(new Token(Token.LABEL, start, name));
                int opcode = text.indexOf("nop", start);
                if (opcode >= 0 && opcode < end) tokens.add(new Token(Token.RESERVED, opcode, "nop"));
            }
            return tokens;
        }

        private DebugTableModel fourRowListing() {
            DebugTableModel listing = mock(DebugTableModel.class, withSettings()
                    .spiedInstance(new DebugTableModel()).defaultAnswer(call -> {
                        if (call.getMethod().getName().equals("rowForAddress")) {
                            int address = call.getArgument(0);
                            return address >= 0 && address < 8 && address % 2 == 0 ? address / 2 : -1;
                        }
                        return call.callRealMethod();
                    }));
            listing.setCPU(cpu, TestCpu.context(cpu));
            doReturn(4).when(listing).getRowCount();
            doAnswer(call -> (Integer) call.getArgument(0) * 2).when(listing).getLocationAt(anyInt());
            return listing;
        }

        void failBuildInEditor() throws InterruptedException {
            doThrow(new CompileException(SourceCodePosition.of(1, 0, path.toString()), "Build failed"))
                    .when(compiler).compile(eq(path), eq(Optional.empty()));
            compileInEditor();
        }

        void publishWhenCompiled(CompiledProgram<?> program) {
            doAnswer(call -> {
                publishedBuild.set(program);
                return null;
            }).when(compiler).compile(eq(path), eq(Optional.empty()));
        }

        void compileInEditor() throws InterruptedException {
            CountDownLatch compiled = new CountDownLatch(1);
            PropertyChangeListener notifyWhenCompiled = event -> {
                if ("enabled".equals(event.getPropertyName()) && compileAction.isEnabled()) compiled.countDown();
            };
            try {
                runOnEdt(() -> {
                    compileAction.addPropertyChangeListener(notifyWhenCompiled);
                    compileAction.actionPerformed(null);
                });
                assertTrue("Compile did not finish", compiled.await(2, TimeUnit.SECONDS));
            } finally {
                runOnEdt(() -> compileAction.removePropertyChangeListener(notifyWhenCompiled));
            }
        }

        void loadFromCompilerOutput() throws InterruptedException {
            CountDownLatch finished = new CountDownLatch(1);
            loadFinished.set(finished);
            runOnEdt(() -> loadButton().doClick(0));
            assertTrue("Load did not finish", finished.await(2, TimeUnit.SECONDS));
        }

        JButton loadButton() {
            return findComponent(compilerOutput, JButton.class, button -> "Load to memory".equals(button.getText()));
        }

        void loadBuild() {
            load(build()).join();
            runOnEdt(navigation::programLoaded);
        }

        CompletableFuture<Void> load(CompiledProgram<?> program) {
            return execution.loadProgram(program, () -> loadedBuild.set(program), null);
        }

        private <C> PublishedProgram publication(CompiledProgram<C> program) {
            var target = new ProgramLoadTarget<>("memory", program, new CompiledProgramListener<C>() {
                @Override public boolean canLoadProgram(CompiledProgram<C> build) { return true; }
                @Override public void loadProgram(CompiledProgram<C> build) { loadedBuild.set(build); }
            }, true);
            return new PublishedProgram(program, List.of(target));
        }

        CompiledProgram<?> build() {
            String[] lines = text.lines().toArray(String[]::new);
            List<MemoryAnnotations.Entry> mappings = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                mappings.add(new MemoryAnnotations.Entry(7, i, i * 2, i * 2 + 1, "source", "",
                        SourceCodePosition.of(i + 1, lines[i].indexOf(' ') + 1, path.toString())));
            }
            for (int i = 0; i < 3; i++) {
                mappings.add(new MemoryAnnotations.Entry(7, i + 3, i * 2, i * 2 + 1, "label",
                        List.of("first", "second", "third").get(i), null));
            }
            return build(Map.of(path, text), mappings);
        }

        CompiledProgram<?> build(Map<Path, String> sourceTexts, List<MemoryAnnotations.Entry> mappings) {
            return new CompiledProgram<>(new ByteCode(0, new byte[5]), OptionalInt.of(0), mappings, sourceTexts,
                    List.of(new Artifact(path.resolveSibling("program.hex"), new FileType("Intel HEX", "hex"))));
        }

        void showInstructions() {
            runOnEdt(debugger::showInstructions);
        }

        void edit(String prefix) {
            runOnEdt(() -> pane.insert(prefix, 0));
        }

        void save() {
            runOnEdt(() -> assertTrue(editor.saveFile()));
        }

        void sourceLine(int line) {
            runOnEdt(() -> editor.setPosition(SourceCodePosition.of(line, 0, path.toString())));
        }

        void selectRow(int row) {
            runOnEdt(() -> table.setRowSelectionInterval(row, row));
        }

        int rowFor(int line) {
            sourceLine(line);
            return selectedRow();
        }

        int lineFor(int row) {
            selectRow(row);
            return line();
        }

        int selectedRow() {
            return onEdt(table::getSelectedRow);
        }

        int selectedAddress() {
            return onEdt(() -> model.getLocationAt(table.getSelectedRow()));
        }

        int line() {
            return onEdt(() -> editor.currentSourcePosition().orElseThrow().line);
        }

        String currentFile() {
            return onEdt(() -> editor.currentSourcePosition().orElseThrow().fileName);
        }

        List<Object> labels() {
            return onEdt(() -> List.of(table.getValueAt(0, 0), table.getValueAt(1, 0),
                    table.getValueAt(2, 0), table.getValueAt(3, 0)));
        }

        Color labelBackground(int row) {
            return onEdt(() -> table.prepareRenderer(table.getCellRenderer(row, 0), row, 0).getBackground());
        }

        void running(boolean value) {
            if (value) execution.start().join();
            else execution.pause().join();
            TestCpu.publish(cpu, value ? CPU.RunState.STATE_RUNNING : CPU.RunState.STATE_STOPPED_BREAK);
            runOnEdt(() -> {});
        }

        @Override public void close() {
            runOnEdt(() -> {
                navigation.close();
                debugger.close();
            });
            execution.close();
            session.close();
        }
    }
}
