/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.TestCpu;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.debugger.UserAnnotations;
import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.application.ui.debugger.DebuggerColumn;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.ValueView;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Test;

import javax.swing.*;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static net.emustudio.application.TestCpu.mockCpu;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class EmulatorPanelTest extends AbstractSwingTest {
    private final Deque<Runnable> cleanup = new ArrayDeque<>();
    private final JFrame parent = showFrame(onEdt(JFrame::new));

    @After
    public void cleanUp() {
        while (!cleanup.isEmpty()) cleanup.pop().run();
    }

    @Test
    public void annotationSearchShowsTheMatchWithoutMovingThePcAndRefreshesUntilThePanelCloses() {
        CPU cpu = debuggingCpu();
        DebuggerSession session = session(cpu, null, new MemoryAnnotations());
        UserAnnotations annotations = session.annotations();
        annotations.add(new UserAnnotations.Entry(42, "buffer", "DATA"));
        EmulationController execution = execution(session);
        DebugTableModel model = debugTableModel();
        EmulatorPanel panel = show(computer(cpu), model, execution, null, position -> {});
        makeVisible(panel);
        JTextField search = findComponent(panel, JTextField.class,
                field -> "Search annotations".equals(field.getToolTipText()));
        int pc = execution.cpuContext().getInstructionLocation();

        runOnEdt(() -> {
            search.setText("buffer");
            search.postActionEvent();
        });
        boolean editEnabled = onEdt(findButtonByTooltip(panel, "Edit selected annotation")::isEnabled);
        annotations.entries().forEach(annotations::remove);
        annotations.add(new UserAnnotations.Entry(42, "updated", "DATA"));
        Object refreshed = onEdt(() -> {
            search.setText("");
            JList<?> results = findComponent(search.getComponentPopupMenu(), JList.class, list -> true);
            return ((MemoryAnnotations.Entry) results.getModel().getElementAt(0)).text;
        });
        runOnEdt(panel::close);

        verify(model).showAddress(42);
        assertEquals(pc, execution.cpuContext().getInstructionLocation());
        assertTrue(editEnabled);
        assertEquals("updated", refreshed);
        assertFalse(onEdt(search::isEnabled));
        assertNull(onEdt(search::getComponentPopupMenu));
    }

    @Test
    public void cpuWithoutDebuggingDisablesBreakpointsAndRecording() {
        CPU cpu = mockCpu();
        EmulatorPanel panel = show(computer(cpu), debugTableModel(), execution(session(cpu, null, new MemoryAnnotations())),
                null, position -> {});
        DebuggerPanel debugger = findComponent(panel, DebuggerPanel.class, component -> true);
        // A modal dialog would block the test, so fail fast if the capability guard is ever removed.
        when(cpu.getAddressSpaceSize()).thenThrow(new AssertionError("Unsupported dialog must not be constructed"));

        runOnEdt(() -> debugger.showBreakpointDialog(parent));

        assertFalse(onEdt(findButtonByTooltip(panel, "Set breakpoint...")::isEnabled));
        assertFalse(onEdt(recordingButton(panel)::isEnabled));
        assertFalse(debugger.isBreakpointDialogSupported());
    }

    @Test
    public void recordingTabStartsAndStopsRecordingAndGivesHistoryTheExtraHeight() {
        CPU cpu = debuggingCpu();
        DebuggerSession session = session(cpu, null, new MemoryAnnotations());
        EmulatorPanel panel = show(computer(cpu), debugTableModel(), execution(session), null, position -> {});
        JButton record = recordingButton(panel);
        JButton stop = findButtonByTooltip(panel, "Stop recording");
        JTabbedPane tabs = findComponent(panel, JTabbedPane.class, pane -> "debuggerViews".equals(pane.getName()));
        JPanel pagingRow = (JPanel) findButtonByTooltip(panel, "Previous recording page").getParent().getParent();
        JPanel history = (JPanel) pagingRow.getParent();
        JScrollPane historyScroll = findComponent(history, JScrollPane.class,
                scroll -> scroll.getViewport().getView() instanceof JTable);

        runOnEdt(() -> {
            tabs.setSelectedIndex(tabs.indexOfTab("Recording"));
            record.doClick(0);
        });
        session.update(() -> {});
        boolean recordingAfterStart = session.recording.isRecording();
        boolean stopEnabledWhileRecording = onEdt(stop::isEnabled);
        int heightBefore = onEdt(historyScroll::getHeight);
        runOnEdt(() -> {
            history.setSize(history.getWidth(), history.getHeight() + 250);
            history.doLayout();
        });
        triggerButton(stop);
        session.update(() -> {});

        assertTrue(recordingAfterStart);
        assertTrue(stopEnabledWhileRecording);
        assertFalse(onEdt(() -> SwingUtilities.isDescendingFrom(record, toolbarOf(panel, "Reset emulation"))));
        assertEquals(heightBefore + 250, (int) onEdt(historyScroll::getHeight));
        assertEquals((int) onEdt(() -> history.getHeight() - history.getInsets().bottom),
                (int) onEdt(() -> pagingRow.getY() + pagingRow.getHeight()));
        assertFalse(session.recording.isRecording());
        assertFalse(onEdt(stop::isEnabled));
        assertEquals("Start recording (last 1000 instructions)", onEdt(record::getToolTipText));
    }

    @Test
    public void selectingAnInstructionNeitherTogglesABreakpointNorOpensSourceWithoutMemory() {
        CPU cpu = debuggingCpu();
        DebuggerSession session = session(cpu, null, new MemoryAnnotations());
        DebugTableModel model = debugTableModel();
        when(model.getLocationAt(anyInt())).thenAnswer(call -> 2 + 2 * (Integer) call.getArgument(0));
        AtomicReference<SourceCodePosition> source = new AtomicReference<>();
        EmulatorPanel panel = show(computer(cpu), model, execution(session), null, source::set);
        JTable table = findComponent(panel, DebugTableImpl.class, t -> true);
        clearInvocations(model);

        runOnEdt(() -> {
            Rectangle cell = table.getCellRect(1, 0, true);
            int x = cell.x + cell.width / 2, y = cell.y + cell.height / 2;
            for (int id : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                table.dispatchEvent(new MouseEvent(table, id, 0, 0, x, y, 1, false, MouseEvent.BUTTON1));
            }
        });
        runOnEdt(() -> table.getActionMap().get("showSource").actionPerformed(new ActionEvent(table, 0, "")));
        runOnEdt(() -> {});

        assertTrue(session.config.getBreakpoints().isEmpty());
        verify(model).showAddress(4);
        assertNull(source.get());
    }

    @Test
    public void breakpointsStayAvailableWithoutABreakpointsOrWatchesTab() {
        CPU cpu = debuggingCpu();
        DebuggerSession session = session(cpu, null, new MemoryAnnotations());
        session.setBreakpoint(42, true);

        EmulatorPanel panel = show(computer(cpu), debugTableModel(), execution(session), null, position -> {});

        DebuggerPanel debugger = findComponent(panel, DebuggerPanel.class, component -> true);
        JTabbedPane tabs = findComponent(debugger, JTabbedPane.class, pane -> true);
        JSplitPane columns = findComponent(panel, JSplitPane.class, split -> "debuggerColumns".equals(split.getName()));
        assertTrue(onEdt(findButtonByTooltip(panel, "Set breakpoint...")::isEnabled));
        assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab("Breakpoints")));
        assertEquals(-1, (int) onEdt(() -> tabs.indexOfTab("Watches")));
        assertEquals("Debugger", onEdt(() -> tabs.getTitleAt(tabs.getSelectedIndex())));
        assertTrue(onEdt(() -> SwingUtilities.isDescendingFrom(debugger.watchesPanel(), columns.getRightComponent())));
        assertTrue(session.isBreakpointSet(42));
        assertFalse(onEdt(() -> Arrays.stream(Window.getWindows())
                .anyMatch(window -> window instanceof JDialog && window.isShowing())));
    }

    @Test
    public void deviceSelectionEnablesItsButtonsAndDoubleClickShowsTheDevice() throws Exception {
        Device keyboard = device("Keyboard", false);
        Device printer = device("Printer", true);
        VirtualComputer computer = computer(mockCpu(), keyboard, printer);
        when(computer.getPluginDescriptor(keyboard)).thenReturn(descriptor("Keyboard"));
        when(computer.getPluginDescriptor(printer)).thenReturn(descriptor("Printer"));
        when(computer.getMemory()).thenReturn(Optional.of(mock(Memory.class)));
        EmulatorPanel panel = show(computer, debugTableModel(), new ExecutionFixture().controller,
                mock(MemoryContext.class), position -> {});
        JList<?> devices = findComponent(panel, JList.class, list -> "devices".equals(list.getName()));
        JButton settings = findButton(panel, "Show settings...");
        JButton gui = findButton(panel, "Show device...");

        List<Boolean> nothingSelected = onEdt(() -> List.of(settings.isEnabled(), gui.isEnabled()));
        runOnEdt(() -> devices.setSelectedIndex(0));
        List<Boolean> keyboardSelected = onEdt(() -> List.of(settings.isEnabled(), gui.isEnabled()));
        runOnEdt(() -> devices.setSelectedIndex(1));
        List<Boolean> printerSelected = onEdt(() -> List.of(settings.isEnabled(), gui.isEnabled()));
        runOnEdt(() -> devices.dispatchEvent(new MouseEvent(devices, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 2, false)));

        assertEquals(List.of("Keyboard", "Printer"), onEdt(() -> List.of(
                devices.getModel().getElementAt(0), devices.getModel().getElementAt(1))));
        assertEquals(List.of(false, false), nothingSelected);
        assertEquals(List.of(false, true), keyboardSelected);
        assertEquals(List.of(true, true), printerSelected);
        verify(printer).showGUI(parent);
    }

    @Test
    public void slowStepKeepsTheListingWithItsBreakpointsAndRunControlsEnabledUntilItCompletes() throws Exception {
        CPU cpu = debuggingCpu();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(cpu.step()).thenAnswer(call -> {
            TestCpu.publish(cpu, CPU.RunState.STATE_RUNNING);
            entered.countDown();
            assertTrue("Step not released", release.await(5, TimeUnit.SECONDS));
            TestCpu.publish(cpu, CPU.RunState.STATE_STOPPED_BREAK);
            return CPU.RunState.STATE_STOPPED_BREAK;
        });
        DebuggerSession session = session(cpu, null, new MemoryAnnotations());
        session.setBreakpoint(0, true);
        EmulationController execution = execution(session);
        CountDownLatch completed = new CountDownLatch(1);
        execution.addExecutionListener(state -> {
            if (state == CPU.RunState.STATE_STOPPED_BREAK) completed.countDown();
        });
        EmulatorPanel panel = show(computer(cpu), debugTableModel(), execution, null, position -> {});
        cleanup.push(release::countDown);
        makeVisible(panel);
        JTable table = findComponent(panel, DebugTableImpl.class, component -> true);
        JButton step = findButtonByTooltip(panel, "Step forward");
        JButton run = findButtonByTooltip(panel, "Run emulation");
        AtomicInteger disabled = new AtomicInteger();
        runOnEdt(() -> {
            for (JComponent control : List.of(table, step, run)) {
                control.addPropertyChangeListener("enabled", event -> {
                    if (Boolean.FALSE.equals(event.getNewValue())) disabled.incrementAndGet();
                });
            }
        });

        triggerButton(step);
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        boolean steppingWhileBlocked = execution.isStepping();
        boolean listingShownWhileBlocked = onEdt(table::isShowing);
        boolean breakpointShownWhileBlocked = isBold(table, 0);
        release.countDown();
        assertTrue(completed.await(2, TimeUnit.SECONDS));
        runOnEdt(() -> {});

        assertTrue(steppingWhileBlocked);
        assertTrue(listingShownWhileBlocked);
        assertTrue(breakpointShownWhileBlocked);
        assertFalse(execution.isStepping());
        assertEquals(0, disabled.get());
        assertTrue(onEdt(table::isShowing));
    }

    @Test
    public void fastStepNeverHidesTheListingWhenTheQueuedRunningEventArrivesLate() throws Exception {
        CPU cpu = debuggingCpu();
        when(cpu.step()).thenAnswer(call -> {
            TestCpu.publish(cpu, CPU.RunState.STATE_RUNNING);
            TestCpu.publish(cpu, CPU.RunState.STATE_STOPPED_BREAK);
            return CPU.RunState.STATE_STOPPED_BREAK;
        });
        EmulationController execution = execution(session(cpu, null, new MemoryAnnotations()));
        EmulatorPanel panel = show(computer(cpu), debugTableModel(), execution, null, position -> {});
        makeVisible(panel);
        DebugTableImpl table = findComponent(panel, DebugTableImpl.class, component -> true);
        AtomicInteger hidden = new AtomicInteger();
        runOnEdt(() -> table.addComponentListener(new ComponentAdapter() {
            @Override public void componentHidden(ComponentEvent event) { hidden.incrementAndGet(); }
        }));

        // Completing the step on the EDT leaves the RUNNING notification queued behind it.
        boolean busyAfterStep = onEdt(() -> {
            execution.step().get(2, TimeUnit.SECONDS);
            return execution.isBusy();
        });
        runOnEdt(() -> {});

        assertFalse(busyAfterStep);
        assertEquals(0, hidden.get());
        assertTrue(onEdt(table::isShowing));
    }

    @Test
    public void runStateTogglesDebugControlsAndDetachesMemoryListenerWhileRunning() {
        MemoryContext<?> memory = mock(MemoryContext.class);
        ExecutionFixture execution = new ExecutionFixture();
        EmulatorPanel panel = show(computer(mockCpu()), debugTableModel(), execution.controller, memory, position -> {});
        List<JComponent> controls = List.of(findButtonByTooltip(panel, "Run emulation"),
                findButtonByTooltip(panel, "Pause emulation"), findButtonByTooltip(panel, "Step forward"),
                findComponent(panel, JTable.class, table -> true));

        List<Boolean> paused = enabled(controls);
        runOnEdt(() -> execution.publish(CPU.RunState.STATE_RUNNING));
        List<Boolean> running = enabled(controls);
        CPU.RunState stateWhileRunning = panel.getRunState();
        verify(memory, times(2)).removeMemoryListener(any());
        runOnEdt(() -> execution.publish(CPU.RunState.STATE_STOPPED_BREAK));

        assertEquals(List.of(true, false, true, true), paused);
        assertEquals(List.of(false, true, false, false), running);
        assertEquals(CPU.RunState.STATE_RUNNING, stateWhileRunning);
        assertEquals(paused, enabled(controls));
        assertEquals(CPU.RunState.STATE_STOPPED_BREAK, panel.getRunState());
        assertTrue(onEdt(controls.get(3)::isVisible));
        verify(memory, times(2)).addMemoryListener(any());
    }

    @Test
    public void breakpointRowsRenderBoldUnlessTheCpuRunsContinuouslyOrThePanelIsClosed() {
        DebuggerSession session = session(debuggingCpu(), null, new MemoryAnnotations());
        session.setBreakpoint(2, true);
        ExecutionFixture execution = new ExecutionFixture();
        when(execution.controller.getDebugger()).thenReturn(Optional.of(session));
        DebugTableModel model = debugTableModel();
        when(model.getLocationAt(anyInt())).thenAnswer(call -> 2 + 2 * (Integer) call.getArgument(0));
        EmulatorPanel panel = show(computer(session.cpu), model, execution.controller, null, position -> {});
        DebugTableImpl table = findComponent(panel, DebugTableImpl.class, t -> true);

        List<Boolean> paused = List.of(isBold(table, 0), isBold(table, 1));
        when(execution.controller.isStepping()).thenReturn(true);
        runOnEdt(() -> execution.publish(CPU.RunState.STATE_RUNNING));
        boolean boldWhileStepping = isBold(table, 0);
        when(execution.controller.isStepping()).thenReturn(false);
        runOnEdt(() -> execution.publish(CPU.RunState.STATE_RUNNING));
        boolean boldWhileRunning = isBold(table, 0);
        runOnEdt(() -> execution.publish(CPU.RunState.STATE_STOPPED_BREAK));
        boolean boldWhenStopped = isBold(table, 0);
        runOnEdt(panel::close);

        assertEquals(List.of(true, false), paused);
        assertTrue(boldWhileStepping);
        assertFalse(boldWhileRunning);
        assertTrue(boldWhenStopped);
        assertFalse(isBold(table, 0));
    }

    @Test
    public void doubleClickingAnAnnotatedInstructionNavigatesToItsSource() {
        MemoryContext<?> memory = mock(MemoryContext.class);
        when(memory.getSize()).thenReturn(256);
        SourceCodePosition position = SourceCodePosition.of(7, 3, "program.asm");
        MemoryAnnotations annotations = new MemoryAnnotations();
        annotations.put(new MemoryAnnotations.Entry(5, 1, 42, 43, "source", "", position));
        DebugTableModel model = debugTableModel();
        when(model.getLocationAt(0)).thenReturn(42);
        AtomicReference<SourceCodePosition> navigated = new AtomicReference<>();
        EmulatorPanel panel = show(computer(null), model, execution(session(mockCpu(), memory, annotations)),
                memory, navigated::set);
        JTable table = findComponent(panel, JTable.class, t -> true);

        runOnEdt(() -> table.dispatchEvent(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0,
                5, 5, 2, false, MouseEvent.BUTTON1)));

        assertEquals(position, navigated.get());
    }

    @Test
    public void cpuStatusFitsTheSidebarAndScrollsOnlyWhenItIsTooShort() {
        CPU cpu = mockCpu();
        JPanel status = onEdt(() -> {
            JPanel component = new JPanel();
            component.setMinimumSize(new Dimension(400, 200));
            component.setPreferredSize(new Dimension(640, 250));
            return component;
        });
        when(cpu.getStatusPanel()).thenReturn(status);
        EmulatorPanel panel = show(computer(cpu), debugTableModel(), new ExecutionFixture().controller, null, position -> {});
        JFrame frame = makeVisible(panel);
        JSplitPane columns = findComponent(panel, JSplitPane.class, split -> "debuggerColumns".equals(split.getName()));
        JSplitPane cpuWatches = findComponent(panel, JSplitPane.class, split -> "debuggerCpuWatches".equals(split.getName()));
        JScrollPane scroll = (JScrollPane) cpuWatches.getTopComponent();

        runOnEdt(() -> {
            frame.setSize(1100, 650);
            frame.validate();
            int narrowest = columns.getMaximumDividerLocation();
            columns.setDividerLocation(narrowest - 100);
            frame.validate();
            int widerStatusWidth = status.getWidth();
            columns.setDividerLocation(narrowest);
            frame.validate();

            assertTrue(status.getWidth() < widerStatusWidth);
            assertTrue(status.getWidth() >= status.getMinimumSize().width);
            assertEquals(scroll.getViewport().getWidth(), scroll.getViewport().getView().getWidth());
            assertFalse(scroll.getHorizontalScrollBar().isVisible());

            int shortCpuPane = cpuWatches.getMinimumDividerLocation();
            cpuWatches.setDividerLocation(shortCpuPane);
            frame.validate();
            int tallWatchesHeight = cpuWatches.getBottomComponent().getHeight();
            boolean scrollsWhenShort = scroll.getVerticalScrollBar().isVisible();
            cpuWatches.setDividerLocation(cpuWatches.getMaximumDividerLocation());
            frame.validate();
            boolean scrollsWhenTall = scroll.getVerticalScrollBar().isVisible();
            int shortWatchesHeight = cpuWatches.getBottomComponent().getHeight();
            cpuWatches.setDividerLocation(shortCpuPane);
            frame.validate();

            assertTrue(scrollsWhenShort);
            assertFalse(scrollsWhenTall);
            assertTrue(shortWatchesHeight < tallWatchesHeight);
            assertEquals(tallWatchesHeight, cpuWatches.getBottomComponent().getHeight());
        });
    }

    @Test
    public void resizingKeepsUserDividersAndClosingTwiceDetachesListenersOnce() {
        MemoryContext<?> memory = mock(MemoryContext.class);
        ExecutionFixture execution = new ExecutionFixture();
        EmulatorPanel panel = show(computer(mockCpu()), debugTableModel(), execution.controller, memory, position -> {});
        JFrame frame = makeVisible(panel);
        JSplitPane columns = findComponent(panel, JSplitPane.class, split -> "debuggerColumns".equals(split.getName()));
        JSplitPane sidebar = findComponent(panel, JSplitPane.class, split -> "debuggerSidebar".equals(split.getName()));
        JSplitPane cpuWatches = (JSplitPane) sidebar.getTopComponent();

        List<Integer> initialHeights = onEdt(() -> {
            panel.resizeComponents(frame.getHeight());
            frame.validate();
            return List.of(cpuWatches.getTopComponent().getHeight(), cpuWatches.getBottomComponent().getHeight(),
                    sidebar.getBottomComponent().getHeight());
        });
        runOnEdt(() -> {
            columns.setDividerLocation(240);
            cpuWatches.setDividerLocation(210);
            panel.resizeComponents(900);
        });
        runOnEdt(panel::close);
        runOnEdt(panel::close);

        assertEquals(initialHeights.get(1), initialHeights.get(2), 2.0);
        assertEquals(initialHeights.get(0), 2 * initialHeights.get(1), 4.0);
        assertEquals(240, (int) onEdt(columns::getDividerLocation));
        assertEquals(210, (int) onEdt(cpuWatches::getDividerLocation));
        verify(execution.context).removeCPUListener(execution.listener.get());
        // Registration first removes any stale listener, then close removes the live one.
        verify(memory, times(2)).removeMemoryListener(any());
    }

    private EmulatorPanel show(VirtualComputer computer, DebugTableModel model, EmulationController execution,
                               MemoryContext<?> memory, Consumer<SourceCodePosition> sourceNavigator) {
        EmulatorPanel panel = onEdt(() -> new EmulatorPanel(parent, computer, model, mock(Dialogs.class),
                execution, memory, sourceNavigator, new EmuStudioGui()));
        cleanup.push(() -> runOnEdt(panel::close));
        showInFrame(panel);
        return panel;
    }

    private JFrame makeVisible(EmulatorPanel panel) {
        return onEdt(() -> {
            JFrame frame = (JFrame) SwingUtilities.getWindowAncestor(panel);
            frame.setVisible(true);
            return frame;
        });
    }

    private DebuggerSession session(CPU cpu, MemoryContext<?> memory, MemoryAnnotations annotations) {
        when(cpu.getAddressSpaceSize()).thenReturn(256);
        DebuggerSession session = new DebuggerSession(cpu, "Test CPU", TestCpu.context(cpu), memory, null, annotations);
        cleanup.push(session::close);
        return session;
    }

    private EmulationController execution(DebuggerSession session) {
        EmulationController execution = TestCpu.execution(session);
        cleanup.push(execution::close);
        return execution;
    }

    private JButton recordingButton(EmulatorPanel panel) {
        return findComponent(panel, JButton.class, button -> "recordInstructions".equals(button.getName()));
    }

    private JToolBar toolbarOf(EmulatorPanel panel, String tooltip) {
        return (JToolBar) findButtonByTooltip(panel, tooltip).getParent();
    }

    private List<Boolean> enabled(List<JComponent> controls) {
        return onEdt(() -> List.of(controls.get(0).isEnabled(), controls.get(1).isEnabled(),
                controls.get(2).isEnabled(), controls.get(3).isEnabled()));
    }

    private boolean isBold(JTable table, int row) {
        return onEdt(() -> table.prepareRenderer(table.getCellRenderer(row, 0), row, 0).getFont().isBold());
    }

    private static VirtualComputer computer(CPU cpu, Device... devices) {
        VirtualComputer computer = mock(VirtualComputer.class);
        when(computer.getCPU()).thenReturn(Optional.ofNullable(cpu));
        when(computer.getMemory()).thenReturn(Optional.empty());
        when(computer.getDevices()).thenReturn(List.of(devices));
        return computer;
    }

    private static Device device(String title, boolean hasSettings) {
        Device device = mock(Device.class, title);
        when(device.isShowSettingsSupported()).thenReturn(hasSettings);
        return device;
    }

    private static Optional<PluginDescriptor> descriptor(String title) throws IOException {
        return Optional.of(PluginDescriptor.parse(new StringReader(
                "pluginClass = 'test.Device'\ntype = 'device'\ntitle = '" + title + "'")));
    }

    private static CPU debuggingCpu() {
        CPU cpu = mockCpu(withSettings().extraInterfaces(Debugging.class));
        Debugging debugging = (Debugging) cpu;
        when(debugging.observe(any(), any(Debugging.Capture.class))).thenReturn(() -> {});
        when(debugging.compile(anyString())).thenReturn(new Debugging.Expression() {
            @Override public boolean test() { return true; }
            @Override public ValueView display() { return new ValueView("ready", List.of(), false); }
        });
        return cpu;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static DebugTableModel debugTableModel() {
        DebugTableModel model = mock(DebugTableModel.class);
        DebuggerColumn<String> column = mock(DebuggerColumn.class);
        when(column.getClassType()).thenReturn(String.class);
        when(column.getDefaultWidth()).thenReturn(-1);
        when(model.getColumnCount()).thenReturn(1);
        when(model.getColumnName(0)).thenReturn("Address");
        when(model.getColumnClass(0)).thenReturn((Class) String.class);
        when(model.getRowCount()).thenReturn(4);
        when(model.getValueAt(anyInt(), eq(0))).thenReturn("00");
        when(model.getColumnAt(0)).thenReturn((DebuggerColumn) column);
        return model;
    }

    /** A mocked controller whose run state changes only when the test publishes one. */
    private static final class ExecutionFixture {
        final EmulationController controller = mock(EmulationController.class);
        final CPUContext context = mock(CPUContext.class);
        final AtomicReference<CPUContext.CPUListener> listener = new AtomicReference<>();
        private CPU.RunState state = CPU.RunState.STATE_STOPPED_BREAK;

        ExecutionFixture() {
            when(controller.getRunState()).thenAnswer(call -> state);
            when(controller.cpuContext()).thenReturn(context);
            doAnswer(call -> {
                listener.set(call.getArgument(0));
                return null;
            }).when(context).addCPUListener(any());
        }

        void publish(CPU.RunState runState) {
            state = runState;
            listener.get().runStateChanged(runState);
            listener.get().internalStateChanged();
        }
    }
}
