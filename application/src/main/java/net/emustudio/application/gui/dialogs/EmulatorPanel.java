/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.actions.emulator.*;
import net.emustudio.application.gui.debugger.DebugTableImpl;
import net.emustudio.application.gui.debugger.DebugTableModel;
import net.emustudio.application.gui.debugger.DebuggerPanel;
import net.emustudio.application.gui.debugger.PagesPanel;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class EmulatorPanel extends JPanel {
    private static final int SIDEBAR_SECONDARY_MIN_HEIGHT = 110;
    private static final int SIDEBAR_MIN_WIDTH = 280;

    private final EmuStudioGui gui;
    private final JPanel statusWindow;
    private final JToolBar toolDebug;
    private final PagesPanel panelPages;
    private final JScrollPane paneDebug;

    private final JList<String> lstDevices = new JList<>();
    private final JSplitPane splitLeftRight;
    private final JSplitPane sidebar;
    private final JSplitPane cpuWatches;
    private final DebugTableModel debugTableModel;
    private final JTable debugTable;
    private final StepBackAction stepBackAction;
    private final ResetAction resetAction;
    private final JumpToBeginningAction jumpToBeginningAction;
    private final StopAction stopAction;
    private final PauseAction pauseAction;
    private final RunAction runAction;
    private final RunTimedAction runTimedAction;
    private final StepAction stepAction;
    private final JumpAction jumpAction;
    private final BreakpointAction breakpointAction;
    private final ShowMemoryAction showMemoryAction;
    private final ShowDeviceSettingsAction showDeviceSettingsAction;
    private final ShowDeviceGuiAction showDeviceGuiAction;
    private final MemoryContext<?> memoryContext;
    private final net.emustudio.application.emulation.debugger.DebuggerSession session;
    private final MemoryContext.MemoryListener memoryListener;
    private final DebuggerPanel debugger;
    private final CPU cpu;
    private final EmulationController execution;
    private boolean dividersInitialized;
    private CPUContext.CPUListener executionListener;
    private Consumer<CPU.RunState> hostExecutionListener;
    private boolean closed;
    private boolean commandBusy;
    private volatile CPU.RunState runState = CPU.RunState.STATE_STOPPED_BREAK;

    public EmulatorPanel(JFrame parent, VirtualComputer computer, DebugTableModel debugTableModel, Dialogs dialogs,
                         EmulationController emulationController, MemoryContext<?> memoryContext,
                         Consumer<SourceCodePosition> sourceNavigator, EmuStudioGui gui) {
        this.gui = Objects.requireNonNull(gui);
        this.execution = emulationController;
        Objects.requireNonNull(sourceNavigator);
        this.memoryContext = memoryContext;
        this.session = emulationController == null ? null : emulationController.getDebugger().orElse(null);
        this.debugTableModel = Objects.requireNonNull(debugTableModel);
        this.statusWindow = gui.section("CPU status / registers", "insets 0, fill", "[grow]", "[grow]");
        this.debugTable = new DebugTableImpl(debugTableModel);
        this.debugTable.getAccessibleContext().setAccessibleName("Instruction listing");
        this.toolDebug = gui.toolBar();

        paneDebug = gui.scrollPane(debugTable);
        paneDebug.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
        debugTable.setFillsViewportHeight(true);

        gui.styleTable(debugTable);
        debugTable.setShowHorizontalLines(true);

        debugTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(event) || memoryContext == null
                        || (debugger != null && !debugger.isInstructionView())) {
                    return;
                }
                int viewRow = debugTable.rowAtPoint(event.getPoint());
                if (viewRow < 0) {
                    return;
                }
                navigateToSource(viewRow);
            }
        });

        paneDebug.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                debugTable.dispatchEvent(e); // Debug table is not shrinking, just expanding...
            }
        });

        computer.getCPU().flatMap(cpu -> Optional.ofNullable(cpu.getStatusPanel())).ifPresentOrElse(
                this::setStatusPanel,
                () -> statusWindow.add(gui.label("CPU status is unavailable for this virtual computer."), "growx"));

        this.stepBackAction = new StepBackAction(computer, emulationController, debugTableModel, this::refreshDebugTable);
        this.resetAction = new ResetAction(emulationController);
        this.jumpToBeginningAction = new JumpToBeginningAction(computer, this::refreshDebugTable);
        this.stopAction = new StopAction(emulationController);
        this.pauseAction = new PauseAction(emulationController, () -> this.setStateNotRunning(CPU.RunState.STATE_STOPPED_BREAK, false));
        this.runAction = new RunAction(emulationController, debugTable);
        this.runTimedAction = new RunTimedAction(emulationController, dialogs);
        this.stepAction = new StepAction(emulationController, this::stepCompleted);
        this.jumpAction = new JumpAction(computer, dialogs, this::refreshDebugTable);
        this.cpu = computer.getCPU().orElse(null);
        panelPages = PagesPanel.create(debugTableModel, dialogs, gui);
        JPanel debuggerPanel = gui.panel("insets 0, fill", "[grow]", "[grow][]");
        debuggerPanel.add(paneDebug, "grow, wrap, hmin 0");
        debuggerPanel.add(gui.toolbarScrollPane(panelPages), "growx, hmin pref");

        this.debugger = session == null ? null : new DebuggerPanel(
                session, execution, (DebugTableImpl) debugTable, debuggerPanel,
                sourceNavigator, this::refreshDebugTable, gui);
        if (debugger != null) debugger.addInstructionAnnotations(panelPages.toolbar());
        this.breakpointAction = new BreakpointAction(() -> {
            if (debugger != null) debugger.showBreakpointDialog(parent);
        });
        this.showMemoryAction = new ShowMemoryAction(parent, computer, dialogs);

        showMemoryAction.setEnabled(computer.getMemory().filter(Memory::isShowSettingsSupported).isPresent());
        breakpointAction.setEnabled(debugger != null && debugger.isBreakpointDialogSupported());

        setupDebugToolbar();
        debugTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting() && debugger != null && debugger.isInstructionView()
                    && runState != CPU.RunState.STATE_RUNNING && debugTable.getSelectedRow() >= 0) {
                int location = debugTableModel.getLocationAt(debugTable.convertRowIndexToModel(debugTable.getSelectedRow()));
                if (location >= 0) debugger.followAddress(location);
            }
        });
        debugTable.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "showSource");
        debugTable.getActionMap().put("showSource", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                if (debugger != null && !debugger.isInstructionView()) {
                    return;
                }
                int row = debugTable.getSelectedRow();
                if (row >= 0) navigateToSource(row);
            }
        });

        this.showDeviceSettingsAction = new ShowDeviceSettingsAction(parent, computer, dialogs, lstDevices::getSelectedIndex);
        this.showDeviceGuiAction = new ShowDeviceGuiAction(parent, computer, dialogs, lstDevices::getSelectedIndex);

        lstDevices.setName("devices");
        lstDevices.getAccessibleContext().setAccessibleName("Peripheral devices");
        lstDevices.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lstDevices.setModel(new AbstractListModel<>() {
            private final List<String> titles = computer.getDevices().stream()
                    .map(device -> computer.getPluginDescriptor(device).map(PluginDescriptor::title).orElse(""))
                    .collect(Collectors.toList());

            @Override
            public int getSize() {
                return titles.size();
            }

            @Override
            public String getElementAt(int index) {
                String title = titles.get(index);
                if (Collections.frequency(titles, title) < 2) return title;
                String name = computer.getComputerConfig().getDevices().get(index).getPluginName();
                return title + " (" + name + ")";
            }
        });
        lstDevices.addListSelectionListener(listSelectionEvent -> {
            if (!listSelectionEvent.getValueIsAdjusting()) {
                int i = lstDevices.getSelectedIndex();
                showDeviceSettingsAction.setEnabled(i >= 0 && computer.getDevices().get(i).isShowSettingsSupported());
                showDeviceGuiAction.setEnabled(i >= 0);
            }
        });
        lstDevices.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && lstDevices.getSelectedIndex() >= 0) {
                    showDeviceGuiAction.actionPerformed(new ActionEvent(this, 0, ""));
                }
            }
        });

        lstDevices.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "showDevice");
        lstDevices.getActionMap().put("showDevice", showDeviceGuiAction);

        JPanel peripheralPanel = gui.section("Peripheral devices", "insets dialog", "[grow]", "[grow][]");
        JScrollPane paneDevices = gui.scrollPane(lstDevices);
        lstDevices.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JButton btnShowSettings = new JButton(showDeviceSettingsAction);
        JButton btnShowGUI = new JButton(showDeviceGuiAction);

        if (computer.getDevices().isEmpty()) {
            peripheralPanel.add(gui.label("No peripheral devices configured."), "wrap");
        }
        peripheralPanel.add(paneDevices, "grow, wrap");
        peripheralPanel.add(btnShowSettings, "split 2, sizegroup btns, tag ok");
        peripheralPanel.add(btnShowGUI, "sizegroup btns, tag cancel");

        JScrollPane statusScroll = gui.scrollPane(new CpuStatusView(statusWindow));
        statusScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        int sidebarMinWidth = Math.max(SIDEBAR_MIN_WIDTH,
                statusWindow.getMinimumSize().width + statusScroll.getVerticalScrollBar().getPreferredSize().width);
        statusScroll.setMinimumSize(new Dimension(sidebarMinWidth, 140));
        JPanel watches = gui.section("Watches", "insets 0, fill", "[grow]", "[grow]");
        watches.add(debugger != null ? debugger.watchesPanel() : gui.label("Watches need a CPU."), "grow");
        watches.setMinimumSize(new Dimension(SIDEBAR_MIN_WIDTH, SIDEBAR_SECONDARY_MIN_HEIGHT));
        cpuWatches = gui.splitPane(JSplitPane.VERTICAL_SPLIT, statusScroll, watches, 2.0 / 3);
        cpuWatches.setName("debuggerCpuWatches");
        peripheralPanel.setMinimumSize(new Dimension(SIDEBAR_MIN_WIDTH, SIDEBAR_SECONDARY_MIN_HEIGHT));
        sidebar = gui.splitPane(JSplitPane.VERTICAL_SPLIT, cpuWatches, peripheralPanel, 0.75);
        sidebar.setName("debuggerSidebar");
        sidebar.setPreferredSize(new Dimension(Math.max(360, sidebarMinWidth), 650));
        sidebar.setMinimumSize(new Dimension(sidebarMinWidth, 420));

        JComponent workspace = debugger != null ? debugger : debuggerPanel;
        workspace.setMinimumSize(new Dimension(360, 180));
        workspace.setPreferredSize(new Dimension(680, 650));
        splitLeftRight = gui.splitPane(JSplitPane.HORIZONTAL_SPLIT, workspace, sidebar, 0.75);
        splitLeftRight.setContinuousLayout(false);
        splitLeftRight.setName("debuggerColumns");
        splitLeftRight.setDividerLocation(700);
        splitLeftRight.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                if (isShowing()) resizeComponents(getHeight());
            }
        });

        setLayout(new net.miginfocom.swing.MigLayout("insets dialog, fill", "[grow]", "[][grow]"));
        JScrollPane headerScroll = gui.scrollPane(toolDebug);
        headerScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
        headerScroll.setMinimumSize(new Dimension(0, 0));
        add(headerScroll, "growx, hmin pref, wrap");
        add(splitLeftRight, "grow");
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                resizeComponents(getHeight());
            }
        });

        this.memoryListener = new MemoryContext.MemoryListener() {
            @Override
            public void memoryContentChanged(int fromLocation, int toLocation) {
                runOnEdt(() -> {
                    if (closed) return;
                    debugTableModel.memoryChanged(fromLocation, toLocation + 1);
                    refreshDebugTable();
                });
            }

            @Override
            public void memorySizeChanged() {
                runOnEdt(EmulatorPanel.this::refreshDebugTable);
            }
        };

        if (cpu != null && execution != null) {
            executionListener = new CPUContext.CPUListener() {
                @Override
                public void runStateChanged(CPU.RunState state) {
                    runOnEdt(EmulatorPanel.this::refreshExecutionState);
                }

                @Override
                public void internalStateChanged() {
                    runOnEdt(() -> {
                        if (closed || execution.isStepping()) return;
                        commandBusy = false;
                        updateExecutionControls();
                        refreshDebugTable();
                    });
                }
            };
            execution.cpuContext().addCPUListener(executionListener);
            if (session != null) {
                hostExecutionListener = state -> runOnEdt(this::refreshExecutionState);
                execution.addExecutionListener(hostExecutionListener);
            }
            runState = execution.getRunState();
        }

        // initial state
        setStateNotRunning(runState, false);
    }

    private static void runOnEdt(Runnable action) {
        if (SwingUtilities.isEventDispatchThread()) {
            action.run();
        } else {
            SwingUtilities.invokeLater(action);
        }
    }

    public Optional<DebuggerPanel> getDebuggerPanel() {
        return Optional.ofNullable(debugger);
    }

    public void resizeComponents(int height) {
        // Establish the initial proportions once; resizing must preserve the user's dividers.
        if (!dividersInitialized && height > 0 && splitLeftRight.getWidth() > 0 && splitLeftRight.getHeight() > 0) {
            int sidebarWidth = Math.max(370, sidebar.getMinimumSize().width + splitLeftRight.getDividerSize());
            splitLeftRight.setDividerLocation(Math.max(360, splitLeftRight.getWidth() - sidebarWidth));
            int contentHeight = splitLeftRight.getHeight() - sidebar.getDividerSize() - cpuWatches.getDividerSize();
            int secondaryHeight = Math.max(SIDEBAR_SECONDARY_MIN_HEIGHT, contentHeight / 4);
            sidebar.setDividerLocation(contentHeight - secondaryHeight + cpuWatches.getDividerSize());
            cpuWatches.setDividerLocation(contentHeight - 2 * secondaryHeight);
            dividersInitialized = true;
        }
    }

    private void navigateToSource(int viewRow) {
        if (memoryContext == null || debugger == null) return;
        if (((DebugTableImpl) debugTable).expandFoldedRow(viewRow)) return;
        int address = debugTableModel.getLocationAt(debugTable.convertRowIndexToModel(viewRow));
        if (address < 0) return;
        debugger.showSource(address);
    }

    public CPU.RunState getRunState() {
        return runState;
    }

    private void setStatusPanel(JPanel statusPanel) {
        statusWindow.removeAll();
        statusWindow.add(statusPanel, "grow");
        statusWindow.revalidate();
        statusWindow.repaint();
    }

    @Override
    public void removeNotify() {
        close();
        super.removeNotify();
    }

    public void close() {
        if (closed) return;
        closed = true;
        if (debugger != null) debugger.close();
        if (hostExecutionListener != null) execution.removeExecutionListener(hostExecutionListener);
        if (executionListener != null) execution.cpuContext().removeCPUListener(executionListener);
        if (memoryContext != null) memoryContext.removeMemoryListener(memoryListener);
    }

    private void setupDebugToolbar() {
        toolDebug.add(gui.toolbarButton(resetAction));
        toolDebug.addSeparator();
        toolDebug.add(gui.toolbarButton(jumpToBeginningAction));
        toolDebug.add(gui.toolbarButton(stepBackAction));
        toolDebug.add(gui.toolbarButton(stopAction));
        toolDebug.add(gui.toolbarButton(pauseAction));
        toolDebug.add(gui.toolbarButton(runAction));
        toolDebug.add(gui.toolbarButton(runTimedAction));
        toolDebug.add(gui.toolbarButton(stepAction));
        toolDebug.addSeparator();
        toolDebug.add(gui.toolbarButton(jumpAction));
        toolDebug.addSeparator();
        toolDebug.add(gui.toolbarButton(breakpointAction));
        toolDebug.addSeparator();
        toolDebug.add(gui.toolbarButton(showMemoryAction));
        for (java.awt.Component component : toolDebug.getComponents()) {
            if (component instanceof JButton) {
                JButton button = (JButton) component;
                button.setFocusable(true);
                button.getAccessibleContext().setAccessibleName(button.getToolTipText());
            }
        }
    }

    private void refreshDebugTable() {
        if (!closed && debugTable.isEnabled()) {
            debugTable.repaint();
        }
    }

    private void stepCompleted() {
        if (!closed && debugger != null) debugger.stepCompleted();
    }

    private void setStateNotRunning(CPU.RunState state, boolean timedRunning) {
        resetAction.setEnabled(true);
        jumpAction.setEnabled(true);
        breakpointAction.setEnabled(debugger != null && debugger.isBreakpointDialogSupported());
        pauseAction.setEnabled(false);
        stepBackAction.setEnabled(true);
        jumpToBeginningAction.setEnabled(true);
        paneDebug.setEnabled(true);
        debugTable.setEnabled(true);
        debugTable.setVisible(true);
        paneDebug.setVisible(true);
        panelPages.setVisible(true);
        panelPages.setEnabled(true);

        if (state == CPU.RunState.STATE_STOPPED_BREAK && !timedRunning) {
            stopAction.setEnabled(true);
            runTimedAction.setEnabled(true);
            runAction.setEnabled(true);
            stepAction.setEnabled(true);
        } else if (state == CPU.RunState.STATE_STOPPED_BREAK) {
            stopAction.setEnabled(true);
            runTimedAction.setEnabled(false);
            pauseAction.setEnabled(true);
            runAction.setEnabled(false);
            stepAction.setEnabled(false);
            stepBackAction.setEnabled(false);
            jumpToBeginningAction.setEnabled(false);
        } else {
            stopAction.setEnabled(false);
            runTimedAction.setEnabled(false);
            runAction.setEnabled(false);
            stepAction.setEnabled(false);
            debugTableModel.currentPage();
        }
        refreshDebugTable();

        Optional.ofNullable(memoryContext).ifPresent(m -> {
            m.removeMemoryListener(memoryListener);
            m.addMemoryListener(memoryListener);
        });
    }

    private void setStateRunning() {
        resetAction.setEnabled(true);
        jumpAction.setEnabled(session != null && session.debug != null);
        breakpointAction.setEnabled(debugger != null && debugger.isBreakpointDialogSupported());
        stopAction.setEnabled(true);
        stepBackAction.setEnabled(false);
        runAction.setEnabled(false);
        stepAction.setEnabled(false);
        jumpToBeginningAction.setEnabled(session != null && session.debug != null);
        pauseAction.setEnabled(true);
        runTimedAction.setEnabled(false);
        debugTable.setEnabled(false);
        paneDebug.setEnabled(false);

        Optional.ofNullable(memoryContext).ifPresent(m -> m.removeMemoryListener(memoryListener));
    }

    private void refreshExecutionState() {
        if (closed || execution.isStepping()) return;
        runState = execution.getRunState();
        if (runState == CPU.RunState.STATE_RUNNING) setStateRunning();
        else setStateNotRunning(runState, execution.isTimedRunning());
    }

    private void updateExecutionControls() {
        if (closed || execution == null || execution.isStepping()) return;
        boolean busy = execution.isBusy();
        if (!busy && commandBusy) {
            if (runState == CPU.RunState.STATE_RUNNING) setStateRunning();
            else setStateNotRunning(runState, execution.isTimedRunning());
        }
        commandBusy = busy;
        if (busy) {
            resetAction.setEnabled(false);
            stopAction.setEnabled(false);
            pauseAction.setEnabled(false);
            runAction.setEnabled(false);
            runTimedAction.setEnabled(false);
            stepAction.setEnabled(false);
            stepBackAction.setEnabled(false);
            jumpAction.setEnabled(false);
            jumpToBeginningAction.setEnabled(false);
            breakpointAction.setEnabled(false);
            debugTable.setEnabled(false);
            paneDebug.setEnabled(false);
            panelPages.setEnabled(false);
        }
    }

    private static final class CpuStatusView extends JPanel implements Scrollable {
        private CpuStatusView(JPanel statusWindow) {
            super(new BorderLayout());
            add(statusWindow);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() >= getPreferredSize().height;
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return Math.max(16, visible.height - 16);
        }
    }
}
