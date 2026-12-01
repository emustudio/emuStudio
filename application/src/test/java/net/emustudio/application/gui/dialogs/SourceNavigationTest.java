/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import static net.emustudio.application.TestCpu.mockCpu;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.SourceAddressMap;
import net.emustudio.application.gui.actions.CompileAction;
import net.emustudio.application.gui.debugger.DebuggerPanel;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.debugger.DebugTableImpl;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.editor.CompilerOutputPanel;
import net.emustudio.application.gui.editor.TabbedEditor;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.*;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import java.awt.BorderLayout;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class SourceNavigationTest extends AbstractSwingTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    @Test(timeout = 10000)
    public void clearingSessionMappingsAlsoClearsNavigationAndCompiledLabels() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            assertTrue(f.session.sourceMappings().isPresent());
            assertEquals("first", onEdt(() -> f.table.getValueAt(0, 0)));

            runOnEdt(() -> {
                f.session.clearSourceMappings();
                f.table.clearSelection();
            });
            f.sourceLine(2);

            assertTrue(f.session.sourceMappings().isEmpty());
            assertTrue(f.session.sourceAt(2).isEmpty());
            assertEquals(-1, onEdt(f.table::getSelectedRow).intValue());
            assertEquals("", onEdt(() -> f.table.getValueAt(0, 0)));
        }
    }

    @Test(timeout = 10000)
    public void compilerLabelsAppearInFirstColumnAndDisappearWhenSourceChanges() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            JTabbedPane tabs = findComponent(f.debugger, JTabbedPane.class, pane -> true);
            assertEquals(-1, onEdt(() -> tabs.indexOfTab("Symbols")).intValue());
            assertEquals("label", onEdt(() -> f.table.getColumnName(0)));
            assertEquals("first", onEdt(() -> f.table.getValueAt(0, 0)));
            assertEquals("second", onEdt(() -> f.table.getValueAt(1, 0)));
            assertEquals("third", onEdt(() -> f.table.getValueAt(2, 0)));
            assertEquals("", onEdt(() -> f.table.getValueAt(3, 0)));
            assertFalse(onEdt(() -> f.table.isCellEditable(1, 0)));
            assertEquals(onEdt(f.table::getBackground), onEdt(() ->
                    f.table.prepareRenderer(f.table.getCellRenderer(1, 0), 1, 0).getBackground()));
            runOnEdt(() -> f.table.setRowSelectionInterval(1, 1));
            assertEquals(onEdt(f.table::getSelectionBackground), onEdt(() ->
                    f.table.prepareRenderer(f.table.getCellRenderer(1, 0), 1, 0).getBackground()));
            assertEquals(onEdt(f.table::getBackground), onEdt(() ->
                    f.table.prepareRenderer(f.table.getCellRenderer(3, 0), 3, 0).getBackground()));
            runOnEdt(() -> { f.pane.insert("; edited\n", 0); f.table.clearSelection(); });
            assertEquals("", onEdt(() -> f.table.getValueAt(1, 0)));
            assertEquals(onEdt(f.table::getBackground), onEdt(() ->
                    f.table.prepareRenderer(f.table.getCellRenderer(1, 0), 1, 0).getBackground()));
        }
    }

    @Test(timeout = 10000)
    public void replacingMemoryLayoutRejectsOldSourceNavigationInBothDirections() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            long previous = f.session.memoryRevision();
            when(f.cpu.getAddressSpaceSize()).thenReturn(64);
            assertEquals(64, f.session.addressSpaceSize());
            assertTrue(f.session.memoryRevision() > previous);

            f.sourceLine(3);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            runOnEdt(() -> f.table.setRowSelectionInterval(0, 0));
            assertEquals(3, f.line());
            verify(f.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test(timeout = 10000)
    public void sourceNavigationRejectsCapturedMappingAfterMemoryMutation() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            assertTrue(f.session.sourceAt(2).isPresent());

            f.session.runMutation(() -> {});

            assertTrue(f.annotations.at(2).stream().anyMatch(entry -> entry.source != null));
            assertTrue(f.session.sourceAt(2).isEmpty());
        }
    }

    @Test(timeout = 10000)
    public void failedCompilationPreservesCapturedSourceMapping() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            assertTrue(f.session.sourceAt(2).isPresent());

            var previous = f.session.sourceMappings().orElseThrow();
            f.compile(true);

            assertSame(previous, f.session.sourceMappings().orElseThrow());
            assertTrue(f.session.sourceAt(2).isPresent());
        }
    }

    @Test(timeout = 10000)
    public void cpuResetFailureDoesNotPublishCompilerAnnotations() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            IllegalStateException failure = new IllegalStateException("CPU reset failed");
            doThrow(failure).when(f.cpu).reset();

            CompletionException result = assertThrows(CompletionException.class,
                    () -> f.execution.compileSource(f::publishCompilation).join());

            assertSame(failure, result.getCause());
            assertTrue(f.session.sourceMappings().isEmpty());
            assertTrue(f.session.sourceAt(2).isEmpty());
        }
    }

    @Test(timeout = 10000)
    public void stepBeforeQueuedSwingUpdatesKeepsCompiledSourceMappings() throws Exception {
        try (Fixture f = new Fixture()) {
            onEdt(() -> {
                when(f.cpu.step()).thenReturn(CPU.RunState.STATE_STOPPED_BREAK);
                f.execution.compileSource(f::publishCompilation).join();
                f.execution.step().join();

                assertTrue("Compilation must publish mappings before a later step can overtake them",
                        f.session.sourceAt(2).isPresent());
                return null;
            });
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
        }
    }

    @Test(timeout = 10000)
    public void runBeforeQueuedSwingUpdatesKeepsCompiledSourceMappings() throws Exception {
        try (Fixture f = new Fixture()) {
            runOnEdt(() -> {
                f.execution.compileSource(f::publishCompilation).join();
                f.execution.start().join();

                assertTrue("Compilation must publish mappings before Run can overtake them",
                        f.session.sourceAt(2).isPresent());
            });
            f.execution.pause().join();
        }
    }

    @Test(timeout = 10000)
    public void memoryMutationBeforeMappingCaptureRejectsStaleCompilation() throws Exception {
        try (Fixture f = new Fixture()) {
            when(f.memory.areMemoryNotificationsEnabled()).thenReturn(false);
            doAnswer(call -> {
                f.session.runMutation(() -> {});
                return null;
            }).when(f.memory).setMemoryNotificationsEnabled(false);

            f.compile(false);

            assertTrue(f.session.sourceMappings().isEmpty());
            runOnEdt(() -> { f.debugger.showInstructions(); f.table.setRowSelectionInterval(0, 0); });
            f.sourceLine(2);
            assertEquals(0, onEdt(f.table::getSelectedRow).intValue());
        }
    }

    @Test(timeout = 10000)
    public void editsWhileRunningStillExposeStaleSourcesWithoutMovingInspection() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            f.running(true);
            runOnEdt(() -> f.pane.insert("; edited while running\n", 0));
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            f.running(false);
            f.sourceLine(3);
            assertEquals(0, onEdt(() -> f.original.getLocationAt(f.table.getSelectedRow())).intValue());
            verify(f.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test(timeout = 10000)
    public void staleSourcesStopAutomaticFollowing() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            runOnEdt(() -> f.pane.insert("; edited\n", 0));
            f.sourceLine(3);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            runOnEdt(() -> { f.pane.setText(f.text); assertTrue(f.editor.saveFile()); });
            f.compile(false);
            f.sourceLine(2);
            verify(f.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test(timeout = 10000)
    public void sourceAndInstructionListingStaySynchronized() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            f.sourceLine(3);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());

            runOnEdt(() -> f.table.setRowSelectionInterval(0, 0));
            assertEquals(1, f.line());
            runOnEdt(() -> f.table.setRowSelectionInterval(2, 2));
            assertEquals(3, f.line());
            verify(f.cpu, never()).setInstructionLocation(anyInt());
            assertEquals(0, f.bank.get());
        }
    }

    @Test(timeout = 10000)
    public void sourceLinesFollowAddresses() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(3);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());

            f.sourceLine(1);
            assertEquals(0, onEdt(f.table::getSelectedRow).intValue());
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
        }
    }

    @Test(timeout = 10000)
    public void instructionSelectionSurvivesViewSwitchAndRowCountRefresh() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(3);
            runOnEdt(f.debugger::showInstructions);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());
            ArgumentCaptor<javax.swing.event.TableModelListener> listener = ArgumentCaptor.forClass(javax.swing.event.TableModelListener.class);
            verify(f.original, atLeastOnce()).addTableModelListener(listener.capture());
            runOnEdt(() -> listener.getValue().tableChanged(new javax.swing.event.TableModelEvent(f.original)));
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());
            assertEquals(3, f.line());
        }
    }

    @Test(timeout = 10000)
    public void genericInstructionsFollowPcDuringStepping() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(3);
            clearInvocations(f.original);
            when(net.emustudio.application.TestCpu.context(f.cpu).getInstructionLocation()).thenReturn(2);
            f.running(true);
            f.running(false);
            verify(f.original).currentPage();
            assertEquals(2, onEdt(() -> f.original.getLocationAt(f.table.getSelectedRow())).intValue());
        }
    }

    @Test(timeout = 10000)
    public void workerCompilationMapsTheFileSelectedWhenCompileWasPressed() throws Exception {
        try (Fixture f = new Fixture()) {
            f.session.clearSourceMappings();
            Path otherSource = files.newFile("other.asm").toPath();
            Files.writeString(otherSource, f.text);
            VirtualComputer computer = mock(VirtualComputer.class);
            when(computer.getCompiler()).thenReturn(Optional.of(f.compiler));
            when(computer.getExecution()).thenReturn(Optional.of(f.execution));
            doAnswer(call -> {
                runOnEdt(() -> assertTrue(f.editor.openFile(otherSource)));
                f.publishCompilation();
                return null;
            }).when(f.compiler).compile(eq(f.path), eq(Optional.empty()));

            CountDownLatch compiled = new CountDownLatch(1);
            runOnEdt(() -> {
                f.compileAction = new CompileAction(computer, mock(Dialogs.class), f.editor,
                        () -> CPU.RunState.STATE_STOPPED_BREAK,
                        new CompilerOutputPanel(new EmuStudioGui(), f.editor::setPosition), () -> {});
                f.compileAction.setCompilationFinished(f.navigation::compilationFinished);
                f.compileAction.addPropertyChangeListener(event -> {
                    if ("enabled".equals(event.getPropertyName()) && f.compileAction.isEnabled()) compiled.countDown();
                });
                f.compileAction.actionPerformed(null);
            });

            assertTrue(compiled.await(2, TimeUnit.SECONDS));
            runOnEdt(() -> {
                f.debugger.showInstructions();
                JPopupMenu popup = f.table.getComponentPopupMenu();
                JMenuItem goToSource = findComponent(popup, JMenuItem.class, item -> "Go to source".equals(item.getText()));
                f.table.setRowSelectionInterval(1, 1);
                for (var listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
                assertTrue(goToSource.isEnabled());
                goToSource.doClick(0);
                assertEquals(SourceCodePosition.of(2, 8, f.path.toString()), f.shownSource.get());

                f.table.setRowSelectionInterval(3, 3);
                for (var listener : popup.getPopupMenuListeners())
                    listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
                assertFalse(goToSource.isEnabled());
            });
        }
    }

    @Test(timeout = 10000)
    public void explicitSourceJumpsRejectUnsavedEditorChanges() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            VirtualComputer computer = mock(VirtualComputer.class);
            when(computer.getDebugger()).thenReturn(Optional.of(f.session));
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
            try {
                runOnEdt(() -> {
                    JPopupMenu popup = listing.getComponentPopupMenu();
                    JMenuItem goToSource = findComponent(popup, JMenuItem.class, item -> "Go to source".equals(item.getText()));
                    DebugTableModel model = (DebugTableModel) listing.getModel();
                    int row = java.util.stream.IntStream.range(0, model.getRowCount())
                            .filter(index -> model.getLocationAt(index) == 0).findFirst().orElseThrow();
                    listing.setRowSelectionInterval(row, row);
                    for (var listener : popup.getPopupMenuListeners())
                        listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
                    assertTrue(goToSource.isEnabled());
                    goToSource.doClick(0);
                    assertEquals(SourceCodePosition.of(1, 7, f.path.toString()), f.shownSource.getAndSet(null));

                    f.pane.insert("; edited\n", 0);
                    goToSource.doClick(0);
                    Rectangle cell = listing.getCellRect(row, 0, true);
                    MouseEvent doubleClick = new MouseEvent(listing, MouseEvent.MOUSE_CLICKED, 1, 0,
                            cell.x + 1, cell.y + 1, 2, false, MouseEvent.BUTTON1);
                    listing.dispatchEvent(doubleClick);
                    assertNull(f.shownSource.get());
                    for (var listener : popup.getPopupMenuListeners())
                        listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
                    assertFalse(goToSource.isEnabled());

                    f.pane.setText(f.text);
                    listing.dispatchEvent(doubleClick);
                    assertEquals(SourceCodePosition.of(1, 7, f.path.toString()), f.shownSource.get());
                });
            } finally {
                runOnEdt(() -> { navigation.close(); emulator.close(); });
            }
        }
    }

    @Test(timeout = 10000)
    public void workerCompilationPublishesSourcesAfterCpuResetAndBeforeCommandCompletion() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            CountDownLatch resetting = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            doAnswer(call -> {
                resetting.countDown();
                assertTrue(release.await(2, TimeUnit.SECONDS));
                return null;
            }).when(f.cpu).reset();
            CompletableFuture<CPU.RunState> compilation = f.execution.compileSource(f::publishCompilation);
            try {
                assertTrue(resetting.await(2, TimeUnit.SECONDS));
                assertTrue(f.session.sourceMappings().isEmpty());
                assertTrue(f.session.sourceAt(2).isEmpty());
                assertFalse(compilation.isDone());
            } finally { release.countDown(); }

            assertEquals(CPU.RunState.STATE_STOPPED_BREAK, compilation.get(2, TimeUnit.SECONDS));
            assertTrue(f.session.sourceAt(2).isPresent());
            runOnEdt(f.navigation::compilationFinished);
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            assertEquals("second", onEdt(() -> f.table.getValueAt(1, 0)));
        }
    }

    @Test(timeout = 10000)
    public void failedCompilationPreservesMappingsWhileDirtyEditsAndRunningCpuBlockNavigation() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            runOnEdt(() -> f.pane.insert("; edited\n", 0));
            f.sourceLine(4);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            runOnEdt(() -> assertTrue(f.editor.saveFile()));
            f.sourceLine(2);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            runOnEdt(() -> f.pane.setText(f.text));
            runOnEdt(() -> assertTrue(f.editor.saveFile()));
            f.sourceLine(2);
            f.compile(true);
            f.sourceLine(3);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());
            f.compile(false);
            f.sourceLine(2);
            f.running(true);
            f.sourceLine(3);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            f.running(false);
        }
    }

    @Test(timeout = 10000)
    public void savedExternalEditsCannotHideBehindAnUnchangedOpenBuffer() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            Files.writeString(f.path, "; externally saved\n" + f.text);
            f.sourceLine(3);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
            assertEquals(f.text, onEdt(f.pane::getText));
        }
    }

    @Test(timeout = 10000)
    public void nestedCompilerInputsNavigateAndRejectDiskOrBufferEdits() throws Exception {
        try (Fixture f = new Fixture("first: nop\nsecond: nop\nthird: nop\ninclude 'one.inc'\n")) {
            Path include = f.path.resolveSibling("one.inc");
            Path nested = Files.createDirectory(f.path.resolveSibling("sub")).resolve("two.inc");
            String includeText = "include 'sub/two.inc'\r\n";
            String nestedText = "nop\n";
            Files.writeString(include, includeText);
            Files.writeString(nested, nestedText);
            f.execution.compileSource(() -> {
                f.sourceRead(f.path, f.text);
                f.sourceRead(include, includeText);
                f.sourceRead(nested, nestedText);
                f.annotations.replaceOwner(7, List.of(
                        new MemoryAnnotations.Entry(7, 0, 0, 1, "source", "",
                                SourceCodePosition.of(1, 7, f.path.toString())),
                        new MemoryAnnotations.Entry(7, 1, 2, 3, "source", "",
                                SourceCodePosition.of(1, 0, nested.toString()))));
            }).join();
            runOnEdt(f.navigation::compilationFinished);
            SourceAddressMap snapshot = f.session.sourceMappings().orElseThrow();
            assertEquals(Set.of(f.path, include, nested), snapshot.sourceFiles());
            assertTrue(snapshot.inputsUnchanged());

            runOnEdt(() -> {
                f.debugger.showInstructions();
                f.table.setRowSelectionInterval(1, 1);
            });
            assertEquals(nested.toString(), onEdt(() -> f.editor.currentSourcePosition().orElseThrow().fileName));

            TextEditorPane includedPane = findComponent((java.awt.Container) f.editor.getView(),
                    TextEditorPane.class, pane -> nestedText.equals(pane.getText()));
            runOnEdt(() -> {
                includedPane.insert("; unsaved edit\n", 0);
                f.table.setRowSelectionInterval(0, 0);
            });
            assertTrue(snapshot.inputsUnchanged());
            assertEquals(nested.toString(), onEdt(() -> f.editor.currentSourcePosition().orElseThrow().fileName));

            runOnEdt(() -> {
                includedPane.setText(nestedText);
                f.table.setRowSelectionInterval(1, 1);
                f.table.setRowSelectionInterval(0, 0);
            });
            assertEquals(f.path.toString(), onEdt(() -> f.editor.currentSourcePosition().orElseThrow().fileName));

            Files.writeString(nested, "hlt\n");
            runOnEdt(() -> f.table.setRowSelectionInterval(1, 1));
            assertFalse(snapshot.inputsUnchanged());
            assertEquals(f.path.toString(), onEdt(() -> f.editor.currentSourcePosition().orElseThrow().fileName));
        }
    }

    @Test(timeout = 10000)
    public void conflictingCompilerReadsInvalidatePreviousMappings() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            assertTrue(f.session.sourceAt(2).isPresent());

            f.execution.compileSource(() -> {
                f.sourceRead(f.path, f.text);
                f.sourceRead(f.path, "; changed between reads\n" + f.text);
            }).join();

            assertTrue(f.compilerListeners.isEmpty());
            assertTrue(f.session.sourceMappings().isEmpty());
            assertTrue(f.session.sourceAt(2).isEmpty());
        }
    }

    @Test(timeout = 10000)
    public void changesDuringCompilationNeverBindNewSourceToOldAddresses() throws Exception {
        try (Fixture f = new Fixture()) {
            f.compile(false);
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(2);
            String changed = "third: nop\nfirst: nop\nsecond: nop\n";
            f.compile(false, () -> {
                try {
                    Files.writeString(f.path, changed);
                } catch (java.io.IOException failure) {
                    throw new java.io.UncheckedIOException(failure);
                }
                runOnEdt(() -> f.pane.setText(changed));
            });
            assertTrue(f.session.sourceAt(2).isEmpty());
            f.sourceLine(3);
            assertEquals(1, onEdt(f.table::getSelectedRow).intValue());
        }
    }

    @Test(timeout = 10000)
    public void closingSourceNavigationDetachesSelectionListener() throws Exception {
        try (Fixture f = new Fixture()) {
            f.bank.set(1);
            f.compile(false); // Fixture resets selected CPU bank before queued UI work.
            runOnEdt(f.debugger::showInstructions);
            f.sourceLine(3);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());
            assertEquals(0, f.bank.get());
            runOnEdt(f.navigation::close);
            f.sourceLine(2);
            assertEquals(2, onEdt(f.table::getSelectedRow).intValue());
        }
    }

    private final class Fixture implements AutoCloseable {
        final String text;
        final Path path;
        final CPU cpu = mockCpu();
        final Compiler compiler = mock(Compiler.class);
        final List<CompilerListener> compilerListeners = new ArrayList<>();
        final MemoryContext<Byte> memory;
        final MemoryAnnotations annotations = new MemoryAnnotations();
        final AtomicInteger bank = new AtomicInteger();
        final DebuggerSession session;
        final EmulationController execution;
        final TabbedEditor editor;
        final DebuggerPanel debugger;
        final JTable table;
        final TextEditorPane pane;
        final SourceNavigation navigation;
        final DebugTableModel original;
        final AtomicReference<SourceCodePosition> shownSource = new AtomicReference<>();
        CompileAction compileAction;

        Fixture() throws Exception { this("first: nop\nsecond: nop\nthird: nop\n"); }
        @SuppressWarnings({"unchecked", "rawtypes"})
        Fixture(String program) throws Exception {
            text = program;
            path = files.newFile("program.asm").toPath();
            Files.writeString(path, text);
            memory = mock(MemoryContext.class);
            when(memory.getSize()).thenReturn(32);
            when(memory.getCellTypeClass()).thenReturn(Byte.class);
            when(memory.read(anyInt())).thenReturn((byte) 0);
            when(cpu.getAddressSpaceSize()).thenReturn(32);
            when(cpu.getTitle()).thenReturn("Source navigation CPU");
            when(cpu.execute()).thenAnswer(call -> {
                try { new java.util.concurrent.CountDownLatch(1).await(); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                return CPU.RunState.STATE_RUNNING;
            });
            Decoder decoder = mock(Decoder.class);
            when(decoder.decode(anyInt())).thenAnswer(c -> {
                int address = c.getArgument(0);
                return DecodedInstruction.of(address, 2, "nop", "00");
            });
            when(cpu.getDecoder()).thenReturn(decoder);
            LexicalAnalyzer lexer = mock(LexicalAnalyzer.class);
            when(compiler.getSourcePositionColumnUnit()).thenReturn(SourceCodePosition.ColumnUnit.CODE_POINT);
            when(compiler.createLexer()).thenReturn(lexer);
            doAnswer(call -> {
                compilerListeners.add(call.getArgument(0));
                return null;
            }).when(compiler).addCompilerListener(any());
            doAnswer(call -> {
                compilerListeners.remove(call.getArgument(0));
                return null;
            }).when(compiler).removeCompilerListener(any());
            java.util.List<Token> tokens = new java.util.ArrayList<>();
            for (String name : List.of("first:", "second:", "third:")) {
                int start = text.indexOf(name), end = text.indexOf('\n', start);
                tokens.add(definition(name, start));
                int opcode = text.indexOf("nop", start);
                if (opcode >= 0 && opcode < end) tokens.add(new SourceToken(Token.RESERVED, opcode, "nop"));
            }
            when(lexer.analyze(anyString())).thenReturn(tokens);
            session = new DebuggerSession(cpu, net.emustudio.application.TestCpu.context(cpu), memory, null, annotations);
            execution = new EmulationController(cpu, session.cpuContext, null, List.of(), compiler);
            execution.attachDebugger(session);
            editor = onEdt(() -> new TabbedEditor(mock(Dialogs.class), compiler));
            assertTrue(onEdt(() -> editor.openFile(path)));
            pane = findComponent((java.awt.Container) editor.getView(), TextEditorPane.class, p -> true);
            original = onEdt(() -> {
                DebugTableModel model = mock(DebugTableModel.class, withSettings()
                        .spiedInstance(new DebugTableModel()).defaultAnswer(call -> {
                            if (call.getMethod().getName().equals("rowForAddress")) {
                                int address = call.getArgument(0);
                                return address >= 0 && address < 8 && address % 2 == 0 ? address / 2 : -1;
                            }
                            return call.callRealMethod();
                        }));
                model.setCPU(cpu, net.emustudio.application.TestCpu.context(cpu));
                doReturn(4).when(model).getRowCount();
                doAnswer(c -> (Integer) c.getArgument(0) * 2).when(model).getLocationAt(anyInt());
                return model;
            });
            debugger = onEdt(() -> {
                EmuStudioGui gui = new EmuStudioGui();
                DebugTableImpl listing = new DebugTableImpl(original);
                JScrollPane scroll = gui.scrollPane(listing);
                JPanel instructions = new JPanel(new BorderLayout());
                instructions.add(scroll);
                return new DebuggerPanel(session, execution, listing, instructions, shownSource::set, () -> {}, gui);
            });
            table = findComponent(debugger, JTable.class, t -> true);
            runOnEdt(() -> table.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting() && debugger.isInstructionView() && table.getSelectedRow() >= 0)
                    debugger.followAddress(original.getLocationAt(table.convertRowIndexToModel(table.getSelectedRow())));
            }));
            navigation = onEdt(() -> new SourceNavigation(session, editor, debugger));
            showInFrame(debugger);
        }

        void compile(boolean fail) {
            compile(fail, () -> {});
        }

        void compile(boolean fail, Runnable afterCompilation) {
            Runnable compilation = () -> {
                if (fail) throw new IllegalStateException("bad source");
                publishCompilation();
                afterCompilation.run();
            };
            if (fail) {
                assertThrows(CompletionException.class, () -> execution.compileSource(compilation).join());
            } else {
                execution.compileSource(compilation).join();
            }
            assertTrue(compilerListeners.isEmpty());
            runOnEdt(navigation::compilationFinished);
        }

        void publishCompilation() {
            sourceRead(path, text);
            java.util.List<MemoryAnnotations.Entry> mappings = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) mappings.add(new MemoryAnnotations.Entry(7, i, i * 2, i * 2 + 1,
                    "source", "", SourceCodePosition.of(i + 1,
                    text.lines().toArray(String[]::new)[i].indexOf(' ') + 1, path.toString())));
            for (int i = 0; i < 3; i++) mappings.add(new MemoryAnnotations.Entry(7, i + 3,
                    i * 2, i * 2 + 1, "label", List.of("first", "second", "third").get(i), null));
            annotations.replaceOwner(7, mappings);
            bank.set(0);
        }

        void sourceRead(Path source, String content) {
            compilerListeners.forEach(listener -> listener.onSourceRead(source, content));
        }

        void sourceLine(int line) {
            runOnEdt(() -> editor.setPosition(SourceCodePosition.of(line, 0, path.toString())));
        }

        int line() { return onEdt(() -> editor.currentSourcePosition().orElseThrow().line); }

        void running(boolean value) {
            if (value) execution.start().join();
            else execution.pause().join();
            net.emustudio.application.TestCpu.publish(cpu, value ? CPU.RunState.STATE_RUNNING : CPU.RunState.STATE_STOPPED_BREAK);
            runOnEdt(() -> {});
        }

        @Override public void close() {
            runOnEdt(() -> { navigation.close(); debugger.close(); });
            execution.close();
            session.close();
        }

        private Token definition(String value, int offset) {
            return new SourceToken(Token.SYMBOL_DEFINITION, offset, value,
                    value.substring(0, value.length() - 1), null);
        }
    }
}
