/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.application.gui.dialogs;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AnnotationOwners;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.gui.actions.emulator.*;
import net.emustudio.application.gui.debugtable.AnnotationMenu;
import net.emustudio.application.gui.debugtable.DebugTableImpl;
import net.emustudio.application.gui.debugtable.DebugTableModel;
import net.emustudio.application.gui.debugtable.DebugTableModelImpl;
import net.emustudio.application.gui.debugtable.PagesPanel;
import net.emustudio.application.gui.debugging.StatusPanel;
import net.emustudio.application.gui.debugging.WatchesPanel;
import net.emustudio.application.gui.recording.RecordingPanel;
import net.emustudio.application.recording.Recordings;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.gui.ToolbarButton;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

public class EmulatorPanel extends JPanel {
    private final static int MIN_PERIPHERAL_PANEL_HEIGHT = 100;
    private final static int TABS_HEADER_HEIGHT = 30;

    private final JToolBar toolDebug = new JToolBar();
    private final JPanel panelPages;
    private final JScrollPane paneDebug = new JScrollPane();

    private final JList<String> lstDevices = new JList<>();
    private final JSplitPane splitPerDebug = new JSplitPane();

    private final DebugTableModel debugTableModel;
    private final JTable debugTable;
    private final StatusPanel statusPanel;
    private final WatchesPanel watchesPanel;
    private final Recordings recordings;
    private final RecordingPanel recordingPanel;
    private final JTabbedPane debuggerTabs;
    private int lastHeight;
    private int instructionsDividerLocation = -1;

    private final StepBackAction stepBackAction;
    private final ResetAction resetAction;
    private final JumpToBeginningAction jumpToBeginningAction;
    private final StopAction stopAction;
    private final PauseAction pauseAction;
    private final RunAction runAction;
    private final RunTimedAction runTimedAction;
    private final StepAction stepAction;
    private final JumpAction jumpAction;
    private final BreakpointsAction breakpointsAction;
    private final ShowMemoryAction showMemoryAction;

    private final ShowDeviceGuiAction showDeviceGuiAction;

    private final EmulationController emulationController;
    private final MemoryContext<?> memoryContext;
    private final MemoryListener memoryListener;
    private boolean listensToMemory;

    public EmulatorPanel(VirtualComputer computer, ExtendedDialogs dialogs, EmulationController emulationController,
                         AnnotationStore annotations, DebuggingImpl debugging, AnnotationOwners owners) {
        this.emulationController = Objects.requireNonNull(emulationController);
        this.memoryContext = computer.getMemory()
                .flatMap(memory -> computer.findContext(memory, MemoryContext.class))
                .orElse(null);
        Optional<CPU> cpu = computer.getCPU();
        Optional<CPUContext> cpuContext = cpu.flatMap(c -> computer.findContext(c, CPUContext.class));
        List<DebuggingImpl.Column> columns = debugging.getDebugColumns();
        this.debugTableModel = cpuContext
                .<DebugTableModel>map(context -> new DebugTableModelImpl(
                        cpu.get(), context, columns, annotations, owners
                ))
                .orElseGet(() -> new DebugTableModelImpl(columns));
        this.debugTable = new DebugTableImpl(debugTableModel);
        boolean breakpointsSupported = cpu.filter(CPU::isBreakpointSupported).isPresent();
        if (cpuContext.isPresent()) {
            AnnotationMenu.install(debugTable, debugTableModel, annotations, dialogs, breakpointsSupported);
        }
        annotations.addListener(new AnnotationRefresh(this::refreshDebugTable));

        paneDebug.setViewportView(debugTable);
        paneDebug.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
        debugTable.setFillsViewportHeight(true);

        paneDebug.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                debugTable.dispatchEvent(e); // Debug table is not shrinking, just expanding...
            }
        });

        this.statusPanel = new StatusPanel(
                cpu.orElse(null), cpuContext.orElse(null), debugging.getStatusEntries(), dialogs
        );
        statusPanel.setBorder(BorderFactory.createTitledBorder("CPU status"));
        this.watchesPanel = new WatchesPanel(debugging);
        JPanel watchesWindow = new JPanel(new BorderLayout());
        watchesWindow.setBorder(BorderFactory.createTitledBorder("Watches"));
        watchesWindow.add(watchesPanel, BorderLayout.CENTER);

        JSplitPane splitStatusWatches = new JSplitPane(JSplitPane.VERTICAL_SPLIT, statusPanel, watchesWindow);
        splitStatusWatches.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        splitStatusWatches.setContinuousLayout(true);
        splitStatusWatches.setResizeWeight(0.5);
        splitStatusWatches.setPreferredSize(new Dimension(330, 400));

        this.stepBackAction = new StepBackAction(emulationController, debugTableModel, this::refreshDebugTable);
        this.resetAction = new ResetAction(emulationController);
        this.jumpToBeginningAction = new JumpToBeginningAction(emulationController, this::refreshDebugTable);
        this.stopAction = new StopAction(emulationController);
        this.pauseAction = new PauseAction(emulationController);
        this.runAction = new RunAction(emulationController, debugTable);
        this.runTimedAction = new RunTimedAction(emulationController, dialogs);
        this.stepAction = new StepAction(emulationController);
        this.jumpAction = new JumpAction(emulationController, dialogs, this::refreshDebugTable);
        this.breakpointsAction = new BreakpointsAction(() -> new BreakpointDialog(
                SwingUtilities.getWindowAncestor(this), annotations, owners, emulationController, dialogs,
                debugTableModel::formatAddress, cpu.map(CPU::getAddressSpaceSize).orElse(0), this::refreshDebugTable
        ));
        this.showMemoryAction = new ShowMemoryAction(computer, dialogs);

        breakpointsAction.setEnabled(breakpointsSupported && cpuContext.isPresent());
        showMemoryAction.setEnabled(computer.getMemory().filter(Memory::isGuiSupported).isPresent());

        setupDebugToolbar();

        panelPages = PagesPanel.create(debugTableModel, dialogs);

        this.recordings = cpuContext.map(context -> new Recordings(
                computer.getComputerConfig().getName(), cpu.get(), context, memoryContext, debugging.getPluginSymbols()
        )).orElse(null);
        this.recordingPanel = recordings == null ? null : new RecordingPanel(recordings, dialogs);
        JPanel instructionsPanel = new JPanel(new BorderLayout(0, 5));
        instructionsPanel.add(paneDebug, BorderLayout.CENTER);
        instructionsPanel.add(panelPages, BorderLayout.SOUTH);
        JComponent debuggerViews = instructionsPanel;
        if (recordingPanel != null) {
            debuggerTabs = new JTabbedPane();
            debuggerTabs.addTab("Instructions", instructionsPanel);
            debuggerTabs.addTab("Recording", recordingPanel);
            debuggerTabs.addChangeListener(e -> debuggerTabChanged());
            debuggerViews = debuggerTabs;
        } else {
            debuggerTabs = null;
        }

        JPanel debuggerPanel = new JPanel();
        debuggerPanel.setBorder(BorderFactory.createTitledBorder("Debugger"));
        GroupLayout debuggerPanelLayout = new GroupLayout(debuggerPanel);

        debuggerPanelLayout.setAutoCreateGaps(true);
        debuggerPanelLayout.setAutoCreateContainerGaps(true);

        debuggerPanel.setLayout(debuggerPanelLayout);
        debuggerPanelLayout.setHorizontalGroup(
                debuggerPanelLayout.createParallelGroup(GroupLayout.Alignment.LEADING)
                        .addComponent(toolDebug)
                        .addComponent(debuggerViews));
        debuggerPanelLayout.setVerticalGroup(
                debuggerPanelLayout.createSequentialGroup()
                        .addComponent(toolDebug, GroupLayout.PREFERRED_SIZE, GroupLayout.PREFERRED_SIZE, GroupLayout.PREFERRED_SIZE)
                        .addComponent(debuggerViews, 0, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE));

        this.showDeviceGuiAction = new ShowDeviceGuiAction(computer, dialogs, lstDevices::getSelectedIndex);

        lstDevices.setModel(new AbstractListModel<>() {
            private final List<String> titles = computer.getDevices().stream()
                    .map(device -> device.getDescriptor().getTitle())
                    .collect(Collectors.toList());

            @Override
            public int getSize() {
                return titles.size();
            }

            @Override
            public String getElementAt(int index) {
                return titles.get(index);
            }
        });
        lstDevices.addListSelectionListener(listSelectionEvent -> {
            if (!listSelectionEvent.getValueIsAdjusting()) {
                int i = lstDevices.getSelectedIndex();
                showDeviceGuiAction.setEnabled(i >= 0 && computer.getDevices().get(i).isGuiSupported());
            }
        });
        lstDevices.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    showDeviceGuiAction.actionPerformed(new ActionEvent(this, 0, ""));
                }
            }
        });

        JPanel peripheralPanel = new JPanel();
        peripheralPanel.setBorder(BorderFactory.createTitledBorder("Peripheral devices"));
        JScrollPane paneDevices = new JScrollPane();
        paneDevices.setViewportView(lstDevices);

        JButton btnShowGUI = new JButton(showDeviceGuiAction);

        GroupLayout peripheralPanelLayout = new GroupLayout(peripheralPanel);
        peripheralPanel.setLayout(peripheralPanelLayout);
        peripheralPanelLayout.setHorizontalGroup(
                peripheralPanelLayout.createParallelGroup(GroupLayout.Alignment.LEADING)
                        .addComponent(paneDevices)
                        .addGroup(GroupLayout.Alignment.TRAILING,
                                peripheralPanelLayout.createSequentialGroup()
                                        .addContainerGap()
                                        .addComponent(btnShowGUI)
                                        .addContainerGap()));
        peripheralPanelLayout.setVerticalGroup(
                peripheralPanelLayout.createSequentialGroup()
                        .addComponent(paneDevices)
                        .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                        .addGroup(peripheralPanelLayout.createParallelGroup(GroupLayout.Alignment.BASELINE)
                                .addComponent(btnShowGUI)));

        splitPerDebug.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        splitPerDebug.setDividerLocation(500);
        splitPerDebug.setOrientation(JSplitPane.VERTICAL_SPLIT);
        splitPerDebug.setAutoscrolls(true);
        splitPerDebug.setContinuousLayout(true);
        splitPerDebug.setTopComponent(debuggerPanel);
        splitPerDebug.setRightComponent(peripheralPanel);

        JSplitPane splitLeftRight = new JSplitPane();
        splitLeftRight.setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        splitLeftRight.setContinuousLayout(true);
        splitLeftRight.setFocusable(false);
        splitLeftRight.setResizeWeight(1.0);
        splitLeftRight.setRightComponent(splitStatusWatches);
        splitLeftRight.setLeftComponent(splitPerDebug);

        GroupLayout panelEmulatorLayout = new GroupLayout(this);
        setLayout(panelEmulatorLayout);
        panelEmulatorLayout.setHorizontalGroup(
                panelEmulatorLayout.createParallelGroup(GroupLayout.Alignment.LEADING)
                        .addComponent(splitLeftRight));
        panelEmulatorLayout.setVerticalGroup(
                panelEmulatorLayout.createSequentialGroup()
                        .addContainerGap()
                        .addComponent(splitLeftRight, 0, GroupLayout.PREFERRED_SIZE, Short.MAX_VALUE)
                        .addContainerGap());

        this.memoryListener = (from, to) -> {
            debugTableModel.memoryChanged(from, to);
            SwingUtilities.invokeLater(this::refreshDebugTable);
        };

        cpuContext.ifPresent(context -> context.addCPUListener(new CPUListener() {
            @Override
            public void internalStateChanged() {
                SwingUtilities.invokeLater(EmulatorPanel.this::refreshDebugTable);
            }
        }));
        emulationController.addRunStateListener(state -> SwingUtilities.invokeLater(() -> updateRunState(state)));

        updateRunState(emulationController.getRunState());
    }

    public void resizeComponents(int height) {
        lastHeight = height;
        if (height <= 0) {
            return;
        }
        double rowHeight = debugTable.getRowHeight();
        double additionalHeight = toolDebug.getHeight() + panelPages.getHeight() + 140
                + (debuggerTabs != null ? TABS_HEADER_HEIGHT : 0);
        double heightTogether = additionalHeight + rowHeight * debugTableModel.getRowCount();

        boolean recordingShown = debuggerTabs != null && debuggerTabs.getSelectedComponent() == recordingPanel;
        if (recordingShown || heightTogether + MIN_PERIPHERAL_PANEL_HEIGHT > height) {
            heightTogether = Math.max(0, height - MIN_PERIPHERAL_PANEL_HEIGHT);
        }

        double dividerLocation = Math.min(1.0, heightTogether / (double) height);
        splitPerDebug.setDividerLocation(dividerLocation);
    }

    private void debuggerTabChanged() {
        if (debuggerTabs.getSelectedComponent() == recordingPanel) {
            instructionsDividerLocation = splitPerDebug.getDividerLocation();
            resizeComponents(lastHeight);
        } else if (instructionsDividerLocation >= 0) {
            splitPerDebug.setDividerLocation(instructionsDividerLocation);
        }
    }

    /**
     * Stops and closes the recordings.
     */
    public void dispose() {
        if (recordingPanel != null) {
            recordingPanel.dispose();
            recordings.close();
        }
    }

    private void updateRunState(CPU.RunState state) {
        if (state != CPU.RunState.STATE_RUNNING) {
            setStateNotRunning(state, false);
        } else if (emulationController.isTimedRunning()) {
            setStateNotRunning(CPU.RunState.STATE_STOPPED_BREAK, true);
        } else {
            setStateRunning();
        }
    }

    private void setupDebugToolbar() {
        toolDebug.setFloatable(false);
        toolDebug.setRollover(true);
        toolDebug.setBorderPainted(false);

        toolDebug.add(new ToolbarButton(resetAction));
        toolDebug.addSeparator();
        toolDebug.add(new ToolbarButton(jumpToBeginningAction));
        toolDebug.add(new ToolbarButton(stepBackAction));
        toolDebug.add(new ToolbarButton(stopAction));
        toolDebug.add(new ToolbarButton(pauseAction));
        toolDebug.add(new ToolbarButton(runAction));
        toolDebug.add(new ToolbarButton(runTimedAction));
        toolDebug.add(new ToolbarButton(stepAction));
        toolDebug.addSeparator();
        toolDebug.add(new ToolbarButton(jumpAction));
        toolDebug.add(new ToolbarButton(breakpointsAction));
        toolDebug.addSeparator();
        toolDebug.add(new ToolbarButton(showMemoryAction));
    }

    private void refreshDebugTable() {
        if (debugTable.isEnabled()) {
            debugTable.repaint();
            statusPanel.refresh();
            watchesPanel.refresh();
        }
    }


    private void setStateNotRunning(CPU.RunState state, boolean timedRunning) {
        pauseAction.setEnabled(false);
        stepBackAction.setEnabled(true);
        jumpToBeginningAction.setEnabled(true);
        paneDebug.setEnabled(true);
        debugTable.setEnabled(true);
        debugTable.setVisible(true);
        panelPages.setVisible(true);
        statusPanel.setRunning(false);
        watchesPanel.emulationStopped();
        if (recordingPanel != null) {
            if (timedRunning) {
                recordingPanel.emulationStarted();
            } else {
                recordingPanel.emulationStopped();
            }
        }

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

        if (memoryContext != null && !listensToMemory) {
            memoryContext.addMemoryListener(memoryListener);
            listensToMemory = true;
        }
    }

    private void setStateRunning() {
        stopAction.setEnabled(true);
        stepBackAction.setEnabled(false);
        runAction.setEnabled(false);
        stepAction.setEnabled(false);
        jumpToBeginningAction.setEnabled(false);
        pauseAction.setEnabled(true);
        runTimedAction.setEnabled(false);
        debugTable.setEnabled(false);
        debugTable.setVisible(false);
        paneDebug.setEnabled(false);
        panelPages.setVisible(false);
        statusPanel.setRunning(true);
        watchesPanel.emulationStarted();
        if (recordingPanel != null) {
            recordingPanel.emulationStarted();
        }

        if (memoryContext != null && listensToMemory) {
            memoryContext.removeMemoryListener(memoryListener);
            listensToMemory = false;
        }
    }
}
