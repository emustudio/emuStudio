/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.InstructionRecording;
import net.emustudio.application.gui.LogCapture;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.debugger.NavLink;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.debugger.ViewRow;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.StyleConstants;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.activeRecording;
import static net.emustudio.application.emulation.debugger.DebuggerTestMachine.recordedEvents;
import static net.emustudio.application.gui.debugger.DebuggerWorkspace.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class RecordingPanelTest {
    private static final String DEFAULT_START_TOOLTIP = "Start recording (last 1000 instructions)";

    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void recordingTabToolbarStartsRecentHistoryAndEscapeCancelsNewRecording() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                JTabbedPane tabs = component(workspace.panel, JTabbedPane.class, "debuggerViews");
                assertEquals(2, tabs.getTabCount());
                assertEquals("Debugger", tabs.getTitleAt(0));
                assertEquals("Recording", tabs.getTitleAt(1));
                Container recording = workspace.tab("Recording");
                assertTrue(SwingUtilities.isDescendingFrom(recordingControl(workspace), recording));
                assertTrue(SwingUtilities.isDescendingFrom(timeline(workspace), recording));
                assertEquals(0, timeline(workspace).getRowCount());
                assertFalse(button(recording, "Pause recording").isEnabled());
                assertFalse(button(recording, "Stop recording").isEnabled());
                Icon recordIcon = recordingControl(workspace).getIcon();

                recordingControl(workspace).doClick(0);
                flushUiEvents();

                assertTrue(workspace.session.recording.isRecording());
                assertEquals(InstructionRecording.Mode.LAST, activeRecording(workspace.session).options().mode);
                assertEquals(1_000, activeRecording(workspace.session).options().limit);
                assertTrue(recordingControl(workspace).isEnabled());
                assertEquals(recordIcon, recordingControl(workspace).getIcon());
                assertTrue(button(workspace.panel, "Stop recording").isEnabled());

                capture(workspace.session, traceEvent(1, "NOP", "00", true));
                button(workspace.panel, "Stop recording").doClick(0);
                flushUiEvents();
                withDialog("New recording", () -> button(workspace.panel, "New recording").doClick(0),
                        dialog -> pressEscape(dialog.getRootPane()));
                flushUiEvents();

                assertFalse(workspace.session.recording.isRecording());
                assertTrue(recordingControl(workspace).isEnabled());
                assertEquals(1, recordedEvents(workspace.session).size());
            });
        }
    }

    @Test
    public void recordingsHaveStableNumbersAndDefaultNamesAcrossCaptureModes() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                button(recordingPanel(workspace), "Fold identical repeats").doClick(0);
                for (InstructionRecording.Mode mode : InstructionRecording.Mode.values()) {
                    workspace.session.startRecording(new InstructionRecording.Options(mode, 2, null));
                    for (int at = 0; at < 4; at++) capture(workspace.session, event(at + 1, at, "NOP", "00", List.of(), true));
                    recordingPanel(workspace).refresh();
                    button(workspace.panel, "Stop recording").doClick(0);
                    flushUiEvents();
                    workspace.tab("Recording");

                    assertEquals((mode.ordinal() + 1) + " | Unnamed", recordings(workspace).getSelectedItem().toString());
                    assertEquals(2, timeline(workspace).getRowCount());
                }
                assertEquals(DEFAULT_START_TOOLTIP, recordingControl(workspace).getToolTipText());
                assertTrue(recordingControl(workspace).isEnabled());
            });
        }
    }

    @Test
    public void startRecordingTooltipFollowsPreparedRecordingSelection() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(256)) {
            onEdt(() -> {
                JButton start = recordingControl(workspace);
                assertEquals(DEFAULT_START_TOOLTIP, start.getToolTipText());
                InstructionRecording recording = workspace.session.recording;
                InstructionRecording.AddressRange addresses = new InstructionRecording.AddressRange(0x0A, 0xFF);
                recording.prepare(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 1000, null));
                recording.prepare(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 250, addresses));
                recording.prepare(temporary.getRoot().toPath().resolve("filtered.emutrace"), addresses);
                recording.prepare(temporary.getRoot().toPath().resolve("continuous.emutrace"), null);

                recordingPanel(workspace).refresh();

                JComboBox<?> recordings = recordings(workspace);
                assertEquals("Start recording (until stopped)", start.getToolTipText());
                recordings.setSelectedIndex(2);
                assertEquals("Start recording (between 0x000A and 0x00FF)", start.getToolTipText());
                recordings.setSelectedIndex(1);
                assertEquals("Start recording (last 250 instructions between 0x000A and 0x00FF)", start.getToolTipText());
                recordings.setSelectedIndex(0);
                assertEquals("Start recording (keep first 1000 instructions)", start.getToolTipText());

                start.doClick(0);

                assertEquals(DEFAULT_START_TOOLTIP, start.getToolTipText());
            });
        }
    }

    @Test
    public void creatingARecordingKeepsTheOldCaptureUntilStart() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4, recordingFirst(10))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            onEdt(() -> {
                capture(workspace.session, traceEvent(1, "OLD", "00", true));
                JComboBox<?> recordings = recordings(workspace);

                withDialog("New recording", () -> button(workspace.panel, "New recording").doClick(0), dialog -> {
                    capture(workspace.session, traceEvent(2, "LAST OLD", "01", true));
                    component(dialog, JTextField.class, "Instructions").setText("5");
                    button(dialog, "Create recording").doClick(0);
                });

                assertEquals(2, recordings.getItemCount());
                assertEquals("2 | Unnamed", recordings.getSelectedItem().toString());
                assertEquals(10, activeRecording(workspace.session).options().limit);
                assertTrue(((InstructionRecording.Recording) recordings.getSelectedItem()).isPending());
                assertFalse(button(workspace.panel, "Save recording").isEnabled());

                recordingControl(workspace).doClick(0);

                assertEquals(5, activeRecording(workspace.session).options().limit);
                assertSame(recordings.getSelectedItem(), activeRecording(workspace.session));
                assertTrue(recordedEvents(workspace.session).isEmpty());
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());

                recordings.setSelectedIndex(0);

                assertEquals(2, timeline(workspace).getRowCount());
                assertEquals("LAST OLD", timeline(workspace).getValueAt(1, 1));
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void pauseAndContinueKeepOneRecordingAndStopDisablesBothControls() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4, session -> session.startRecording(
                new InstructionRecording.Options(InstructionRecording.Mode.LAST, 10, null)))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);
            onEdt(() -> {
                capture(workspace.session, traceEvent(1, "FIRST", "00", true));
                AbstractButton pause = button(workspace.panel, "Pause recording");
                Icon pauseIcon = pause.getIcon();

                pause.doClick(0);

                assertTrue(workspace.session.recording.isPaused());
                assertEquals("Continue recording", pause.getToolTipText());
                assertNotEquals(pauseIcon, pause.getIcon());

                capture(workspace.session, traceEvent(2, "SKIP", "01", true));
                pause.doClick(0);
                capture(workspace.session, traceEvent(3, "SECOND", "02", true));
                button(workspace.panel, "Stop recording").doClick(0);

                assertFalse(workspace.session.recording.isRecording());
                assertFalse(pause.isEnabled());
                assertFalse(button(workspace.panel, "Stop recording").isEnabled());
                assertEquals(1, recordings(workspace).getItemCount());
                assertEquals(2, timeline(workspace).getRowCount());
                assertEquals("SECOND", timeline(workspace).getValueAt(1, 1));
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
            });
            workspace.machine.state(CPU.RunState.STATE_STOPPED_BREAK);
        }
    }

    @Test
    public void recordingRenameAndDeletePreserveOtherCapturesAndNeverReuseNumbers() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, List.of(traceEvent(1, "FIRST", "00", true)));
                showRecording(workspace, List.of(traceEvent(2, "SECOND", "01", true)));
                JComboBox<?> recordings = recordings(workspace);

                withDialog("Edit recording", () -> button(workspace.panel, "Edit recording").doClick(0), dialog -> {
                    JOptionPane input = component(dialog, JOptionPane.class, null);
                    input.setInputValue("Loop <A&B>");
                    input.setValue(JOptionPane.OK_OPTION);
                });

                assertEquals("2 | Loop <A&B>", recordings.getSelectedItem().toString());

                button(workspace.panel, "Delete recording").doClick(0);

                assertEquals(1, recordings.getItemCount());
                assertEquals("1 | Unnamed", recordings.getSelectedItem().toString());
                assertEquals("FIRST", timeline(workspace).getValueAt(0, 1));

                button(workspace.panel, "Delete recording").doClick(0);

                assertEquals(0, timeline(workspace).getRowCount());
                assertFalse(button(workspace.panel, "Edit recording").isEnabled());
                assertFalse(button(workspace.panel, "Delete recording").isEnabled());

                showRecording(workspace, List.of(traceEvent(3, "THIRD", "02", true)));

                assertEquals("3 | Unnamed", recordings.getSelectedItem().toString());
            });
        }
    }

    @Test
    public void recordedStateUsesBoldMonospacedSectionsAndMemoryNavigationFindsTheEarlierWriter() throws Exception {
        ViewRow write = new ViewRow("Memory", "Write @0010", "", "1", true, List.of("memory/write/16"), List.of());
        ViewRow read = new ViewRow("Memory", "Read @0010", "", "1", false, List.of(),
                List.of(new NavLink("Find earlier write", "memory/write/16")));
        ViewRow unchanged = new ViewRow("State", "A", "0", "0", false, List.of(), List.of());
        ViewRow pc = new ViewRow("State", "PC", "1135", "1137", true, List.of(), List.of());
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, List.of(
                        event(1, 0, "WRITE", "01", List.of(write), true),
                        event(2, 1, "READ", "02", List.of(pc, unchanged, read), true)));
                JTable timeline = timeline(workspace);
                JTextPane detail = component(workspace.panel, JTextPane.class, "Recorded instruction state");
                JComboBox<?> memory = component(workspace.panel, JComboBox.class, "Memory navigation");

                timeline.setRowSelectionInterval(1, 1);

                assertEquals("Read 0x0010", memory.getSelectedItem().toString());
                assertEquals(EmuStudioGui.FONT_MONOSPACED.getFamily(), detail.getFont().getFamily());
                assertEquals(13, timeline.getFont().getSize());
                assertFalse(detail.getText().contains("A\t0"));

                button(workspace.panel, "Show unchanged values").doClick(0);
                detail.setSize(600, 400);

                String text = detail.getText();
                double valueX = textX(detail, text.indexOf("1135"));
                assertEquals(valueX, textX(detail, text.indexOf("A\t0") + 2), 0.01);
                assertEquals(valueX, textX(detail, text.indexOf("Read @0010\t") + "Read @0010\t".length()), 0.01);
                for (String section : List.of("State", "Memory")) {
                    int offset = text.indexOf("\n" + section + "\n") + 1;
                    assertTrue(offset > 0);
                    assertTrue(StyleConstants.isBold(detail.getStyledDocument().getCharacterElement(offset).getAttributes()));
                }

                button(workspace.panel, "Find previous write").doClick(0);

                assertEquals(0, timeline.getSelectedRow());
                assertEquals(0, memory.getItemCount());
                assertFalse(button(workspace.panel, "Find previous write").isEnabled());
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void dialogEnablesOnlyRelevantFieldsAndRejectsInvalidInput() throws Exception {
        try (LogCapture logs = new LogCapture(RecordingDialog.class);
             DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                RecordingDialog dialog = new RecordingDialog(null, new EmuStudioGui(), workspace.session, () -> {});
                try {
                    JCheckBox range = component(dialog, JCheckBox.class, "Specific address range");
                    JComboBox<?> order = component(dialog, JComboBox.class, "Instruction order");
                    JTextField count = component(dialog, JTextField.class, "Instructions");
                    JTextField from = component(dialog, JTextField.class, "From");
                    JTextField to = component(dialog, JTextField.class, "To");
                    AbstractButton create = button(dialog, "Create recording");
                    assertEquals("New recording", dialog.getTitle());
                    assertFalse(range.isSelected());
                    assertEquals("1000", count.getText());
                    assertEquals("Last", order.getSelectedItem());
                    assertEquals("0x0000", from.getText());
                    assertFalse(from.isEnabled());
                    assertFalse(to.isEnabled());

                    order.setSelectedIndex(2);
                    assertFalse(count.isEnabled());
                    order.setSelectedIndex(0);
                    assertTrue(count.isEnabled());

                    count.setText("0");
                    create.doClick(0);
                    flushUiEvents();

                    assertFalse(workspace.session.recording.isRecording());
                    assertTrue(create.isEnabled());
                    assertTrue(logs.contains("Recording limit must be 1..1000000"));

                    range.doClick(0);

                    assertTrue(from.isEnabled());
                    assertTrue(to.isEnabled());
                    assertTrue(count.isEnabled());

                    count.setText("2");
                    from.setText("3");
                    to.setText("1");
                    create.doClick(0);
                    flushUiEvents();

                    assertFalse(workspace.session.recording.isRecording());

                    from.setText("1h");
                    to.setText("10b");
                    create.doClick(0);
                    flushUiEvents();

                    assertFalse(workspace.session.recording.isRecording());
                    InstructionRecording.Recording pending = workspace.session.recording.recordings().get(0);
                    assertTrue(pending.isPending());
                    assertEquals(InstructionRecording.Mode.LAST, pending.options().mode);
                    assertEquals(1, pending.options().range.from);
                    assertEquals(2, pending.options().range.through);
                } finally {
                    dialog.dispose();
                }
            });
        }
    }

    @Test
    public void recordingFoldsNopsAcrossChangingAddressesAndRegistersAndUnfoldsEveryEvent() throws Exception {
        List<InstructionRecording.Event> events = new ArrayList<>();
        for (int i = 0; i < 3; i++) events.add(event(3617234 + i, 0x2FBA + i, "nop", "00", List.of(
                changed("PC", 0x2FBA + i, 0x2FBB + i), changed("R", 0x5A + i, 0x5B + i)), true));
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, events);
                JTable timeline = timeline(workspace);

                assertEquals(1, timeline.getRowCount());
                assertEquals(3, timeline.getColumnCount());
                assertEquals("Address", timeline.getColumnName(0));
                assertEquals("2FBA → 2FBC", timeline.getValueAt(0, 0));
                assertEquals("nop × 3", timeline.getValueAt(0, 1));
                assertEquals("PC=2FBA→2FBD R=5A→5D", timeline.getValueAt(0, 2));

                AbstractButton previous = button(workspace.panel, "Previous recording page");
                JLabel range = pageRange(previous);
                Container paging = previous.getParent();
                assertEquals("Page 1 · 2FBA – 2FBC", range.getText());
                paging.setSize(300, paging.getPreferredSize().height);
                paging.doLayout();
                int previousX = previous.getX();
                int rangeX = range.getX();
                paging.setSize(420, paging.getHeight());
                paging.doLayout();
                assertEquals(previousX, previous.getX());
                assertEquals(rangeX + 120, range.getX());

                timeline.setRowSelectionInterval(0, 0);

                assertTrue(recordedState(workspace).contains("PC\t2FBA → 2FBD"));
                assertTrue(recordedState(workspace).contains("R\t5A → 5D"));

                button(recordingPanel(workspace), "Fold identical repeats").doClick(0);
                timeline.setRowSelectionInterval(1, 1);

                assertEquals(3, timeline.getRowCount());
                assertEquals("2FBB", timeline.getValueAt(1, 0));
                assertTrue(recordedState(workspace).startsWith("2FBB · nop\n"));
                assertEquals(3, recordedEvents(workspace.session).size());
            });
        }
    }

    @Test
    public void recordingFoldingKeepsEncodingChangesSequenceGapsAndFailuresSeparate() throws Exception {
        List<InstructionRecording.Event> events = List.of(
                traceEvent(1, "NOP", "00", true), traceEvent(2, "NOP", "00", true),
                traceEvent(3, "NOP", "DD00", true), traceEvent(4, "INC A", "DD00", true),
                traceEvent(6, "INC A", "DD00", true), traceEvent(7, "INC A", "DD00", false),
                traceEvent(8, "INC A", "DD00", false), traceEvent(9, "INC A", "DD00", true));
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, events);

                JTable timeline = timeline(workspace);
                assertEquals(7, timeline.getRowCount());
                assertEquals("NOP × 2", timeline.getValueAt(0, 1));
                assertEquals("NOP", timeline.getValueAt(1, 1));
                assertEquals("INC A", timeline.getValueAt(3, 1));
                assertEquals("INC A (failed)", timeline.getValueAt(4, 1));
                assertEquals("INC A (failed)", timeline.getValueAt(5, 1));
            });
        }
    }

    @Test
    public void singletonRecordingPreservesReadAndWriteRowsAtTheSameAddress() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, List.of(event(1, 0, "INC (HL)", "34",
                        List.of(access(false, "03", "03"), access(true, "03", "04")), true)));

                timeline(workspace).setRowSelectionInterval(0, 0);

                assertTrue(recordedState(workspace).contains("READ 0003\t03"));
                assertTrue(recordedState(workspace).contains("WRITE 0003\t03 → 04"));
                assertEquals(2, component(workspace.panel, JComboBox.class, "Memory navigation").getItemCount());
            });
        }
    }

    @Test
    public void foldedRecordingPreservesAllMemoryAccessesAndEarlierWriteSearchWithinRun() throws Exception {
        List<InstructionRecording.Event> events = List.of(
                event(1, 0, "INC (HL)", "34", List.of(changed("A", 0, 1), access(false, "00", "00"), access(true, "00", "01")), true),
                event(2, 1, "INC (HL)", "34", List.of(changed("A", 1, 0), access(false, "01", "01"), access(true, "01", "02")), true));
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, events);
                JTable timeline = timeline(workspace);
                JComboBox<?> access = component(workspace.panel, JComboBox.class, "Memory navigation");

                timeline.setRowSelectionInterval(0, 0);

                String detail = recordedState(workspace);
                assertEquals("A=0→0 WRITE 0003=00→01 WRITE 0003=01→02", timeline.getValueAt(0, 2));
                assertTrue(detail.contains("0 → 0 (changed within run)"));
                assertTrue(detail.contains("#1 · WRITE 0003\t= 00 → 01"));
                assertTrue(detail.contains("#2 · WRITE 0003\t= 01 → 02"));
                assertTrue(detail.contains("#1 · READ 0003\t= 00"));
                assertTrue(detail.contains("#2 · READ 0003\t= 01"));
                assertEquals(4, access.getItemCount());

                access.setSelectedIndex(2);
                button(workspace.panel, "Find previous write").doClick(0);

                assertEquals(2, timeline.getRowCount());
                assertEquals(0, timeline.getSelectedRow());
                assertTrue(recordedState(workspace).startsWith("0000 · INC (HL)\n"));
            });
            verify(workspace.session.cpu, never()).setInstructionLocation(anyInt());
        }
    }

    @Test
    public void findingNoPreviousWriteShowsATooltip() throws Exception {
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, List.of(event(1, 0, "READ", "02", List.of(access(false, "01", "01")), true)));
                timeline(workspace).setRowSelectionInterval(0, 0);
                inFrame(workspace.panel, 900, 600, frame -> {
                    button(workspace.panel, "Find previous write").doClick(0);

                    JToolTip tooltip = component(frame, JToolTip.class, null);
                    assertTrue(tooltip.isShowing());
                    assertEquals("No previous write found in this recording", tooltip.getTipText());
                });
            });
        }
    }

    @Test
    public void findEarlierWriteLoadsItsPage() throws Exception {
        List<InstructionRecording.Event> events = new ArrayList<>();
        events.add(event(1, 0x042D, "WRITE", "01", List.of(access(true, "00", "01")), true));
        for (int i = 2; i <= InstructionRecording.PAGE_SIZE; i++) events.add(traceEvent(i, "NOP", "00", true));
        events.add(event(InstructionRecording.PAGE_SIZE + 1, 3, "READ", "02", List.of(access(false, "01", "01")), true));
        CountDownLatch found = new CountDownLatch(1);
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(4)) {
            onEdt(() -> {
                showRecording(workspace, events);
                JTable timeline = timeline(workspace);
                assertEquals(1, timeline.getRowCount());
                assertEquals("READ", timeline.getValueAt(0, 1));
                timeline.getModel().addTableModelListener(event -> {
                    if (timeline.getRowCount() > 0 && "WRITE".equals(timeline.getValueAt(0, 1))) found.countDown();
                });

                timeline.setRowSelectionInterval(0, 0);
                button(workspace.panel, "Find previous write").doClick(0);
            });

            assertTrue(found.await(5, TimeUnit.SECONDS));
            onEdt(() -> {
                AbstractButton next = button(workspace.panel, "Next recording page");
                assertEquals(0, timeline(workspace).getSelectedRow());
                assertEquals("Page 1 · 042D – 0000", pageRange(next).getText());

                next.doClick(0);

                assertEquals("READ", timeline(workspace).getValueAt(0, 1));
                assertEquals("Page 2 · 0003 – 0003", pageRange(next).getText());
            });
        }
    }

    @Test
    public void continuousRecordingBrowsesWholePagesFromFirstToLatest() throws Exception {
        int limit = InstructionRecording.DEFAULT_LIMIT;
        int pageSize = InstructionRecording.PAGE_SIZE;
        int tailSize = pageSize / 2;
        Path path = temporary.getRoot().toPath().resolve("continuous-pages.emutrace");
        try (DebuggerWorkspace workspace = DebuggerWorkspace.open(limit + pageSize)) {
            JFrame frame = new JFrame();
            try {
                awaitRecordingPage(workspace, limit, tailSize, () -> {
                    frame.setAutoRequestFocus(false);
                    frame.setContentPane(workspace.panel);
                    frame.setSize(560, 420);
                    workspace.tab("Recording");
                    frame.setVisible(true);
                    workspace.session.recording.prepare(path, null);
                    recordingPanel(workspace).refresh();
                    recordingControl(workspace).doClick(0);
                    for (int i = 0; i < limit + tailSize; i++)
                        capture(workspace.session, event(i + 1, i, i % 2 == 0 ? "NOP" : "INC A", "", List.of(), true));
                });
                awaitRecordingPage(workspace, limit - pageSize, pageSize,
                        () -> button(workspace.panel, "Previous recording page").doClick(0));
                awaitRecordingPage(workspace, limit, tailSize, () -> {
                    JScrollPane scroll = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, timeline(workspace));
                    scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
                    assertTrue(timeline(workspace).getVisibleRect().y > 0);
                    button(workspace.panel, "Next recording page").doClick(0);
                });
                onEdt(() -> assertEquals(0, timeline(workspace).getVisibleRect().y));

                awaitRecordingPage(workspace, 0, pageSize,
                        () -> button(workspace.panel, "First recording page").doClick(0));

                onEdt(() -> {
                    AbstractButton first = button(workspace.panel, "First recording page");
                    assertFalse(first.isEnabled());
                    assertTrue(workspace.session.recording.isRecording());
                    assertEquals("Page 1 · 0000 – 00F9", pageRange(first).getText());
                });
                awaitRecordingPage(workspace, limit, tailSize,
                        () -> button(workspace.panel, "Latest recording page").doClick(0));
            } finally {
                onEdt(frame::dispose);
            }
        }
    }

    @Test
    public void recordingFailureIsLoggedWhileRunningAndFreshCaptureCanStart() throws Exception {
        try (LogCapture logs = new LogCapture(InstructionRecording.class);
             DebuggerWorkspace workspace = DebuggerWorkspace.open(4, session -> session.startRecording(
                     new InstructionRecording.Options(InstructionRecording.Mode.LAST, 10, null)))) {
            workspace.machine.state(CPU.RunState.STATE_RUNNING);

            workspace.session.failed("Instruction recording failed: disk full");

            assertTrue(logs.contains("Instruction recording failed: disk full"));
            assertFalse(workspace.session.recording.isRecording());
            onEdt(() -> {
                button(workspace.panel.watchesPanel(), "Refresh").doClick(0);
                flushUiEvents();
                assertNull(findComponent(workspace.panel, JLabel.class, "Debugger diagnostic"));
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());

                recordingControl(workspace).doClick(0);
                flushUiEvents();

                assertTrue(workspace.session.recording.isRecording());
                assertEquals(CPU.RunState.STATE_RUNNING, workspace.machine.execution.getRunState());
            });
        }
    }

    private static DebuggerWorkspace.Setup recordingFirst(int limit) {
        return session -> session.startRecording(
                new InstructionRecording.Options(InstructionRecording.Mode.FIRST, limit, null));
    }

    private static JTable timeline(DebuggerWorkspace workspace) {
        return component(workspace.panel, JTable.class, "Recorded instructions");
    }

    private static String recordedState(DebuggerWorkspace workspace) {
        return component(workspace.panel, JTextPane.class, "Recorded instruction state").getText();
    }

    private static JComboBox<?> recordings(DebuggerWorkspace workspace) {
        return component(workspace.panel, JComboBox.class, "Recording");
    }

    private static JButton recordingControl(DebuggerWorkspace workspace) {
        return component(workspace.panel, JButton.class, "recordInstructions");
    }

    private static RecordingPanel recordingPanel(DebuggerWorkspace workspace) {
        return component(workspace.panel, RecordingPanel.class, null);
    }

    private static JLabel pageRange(AbstractButton pagingButton) {
        return component(pagingButton.getParent(), JLabel.class, null);
    }

    private static double textX(JTextPane pane, int offset) throws BadLocationException {
        return pane.modelToView2D(offset).getX();
    }

    private static void awaitRecordingPage(DebuggerWorkspace workspace, int address, int rows, Runnable action)
            throws Exception {
        CountDownLatch displayed = new CountDownLatch(1);
        String firstAddress = String.format("%04X", address);
        onEdt(() -> {
            JTable timeline = timeline(workspace);
            timeline.getModel().addTableModelListener(new TableModelListener() {
                @Override
                public void tableChanged(TableModelEvent event) {
                    if (timeline.getRowCount() == rows && firstAddress.equals(timeline.getValueAt(0, 0))) {
                        timeline.getModel().removeTableModelListener(this);
                        displayed.countDown();
                    }
                }
            });
            action.run();
        });
        assertTrue("Recording page beginning at " + firstAddress, displayed.await(5, TimeUnit.SECONDS));
    }

    private static InstructionRecording.Event traceEvent(long sequence, String mnemonic, String opcode, boolean completed) {
        return event(sequence, 0, mnemonic, opcode, List.of(), completed);
    }

    private static InstructionRecording.Event event(long sequence, int address, String summary, String foldKey,
                                                    List<ViewRow> rows, boolean completed) {
        return new InstructionRecording.Event(sequence, completed,
                new StepView(summary, summary + "/" + foldKey, OptionalInt.of(address), rows));
    }

    private static ViewRow changed(String name, int before, int after) {
        return new ViewRow("Machine state", name, Integer.toHexString(before).toUpperCase(),
                Integer.toHexString(after).toUpperCase(), before != after, List.of(), List.of());
    }

    private static ViewRow access(boolean write, String before, String after) {
        return new ViewRow("Memory accesses", (write ? "WRITE" : "READ") + " 0003", before, after, write,
                write ? List.of("test/write/3") : List.of(),
                List.of(new NavLink("Find earlier write", "test/write/3")));
    }

    private static void capture(DebuggerSession session, InstructionRecording.Event event) {
        session.afterStep(event.completed, Optional.empty(), OptionalInt.empty(), Optional.of(event.view));
    }

    private static void showRecording(DebuggerWorkspace workspace, List<InstructionRecording.Event> events) {
        workspace.session.startRecording(new InstructionRecording.Options(
                InstructionRecording.Mode.LAST, InstructionRecording.DEFAULT_LIMIT, null));
        long previous = events.get(0).sequence - 1;
        for (InstructionRecording.Event event : events) {
            // Steps without a view still consume sequence numbers, which keeps the given gaps.
            for (long gap = previous + 1; gap < event.sequence; gap++)
                workspace.session.afterStep(true, Optional.empty(), OptionalInt.empty(), Optional.empty());
            capture(workspace.session, event);
            previous = event.sequence;
        }
        workspace.session.stopRecording();
        workspace.tab("Recording");
        recordingPanel(workspace).refresh();
    }
}
