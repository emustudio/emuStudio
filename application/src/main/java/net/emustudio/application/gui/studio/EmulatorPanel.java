/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import com.formdev.flatlaf.util.UIScale;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggerState;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.flow.ExecutedJumps;
import net.emustudio.application.debugging.view.StatusView;
import net.emustudio.application.debugging.view.WatchesView;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.StepObservers;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.gui.ArrowSplitPaneUI;
import net.emustudio.application.gui.GuiUtils;
import net.emustudio.application.gui.debugging.BreakpointsWindow;
import net.emustudio.application.gui.debugging.StatusPanel;
import net.emustudio.application.gui.debugging.SymbolsWindow;
import net.emustudio.application.gui.debugging.TargetFrequency;
import net.emustudio.application.gui.debugtable.AnnotationBar;
import net.emustudio.application.gui.debugtable.AnnotationEditor;
import net.emustudio.application.gui.debugtable.AnnotationMenu;
import net.emustudio.application.gui.debugtable.DebugTable;
import net.emustudio.application.gui.debugtable.DebugTableModel;
import net.emustudio.application.gui.recording.RecordingPanel;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.recording.Recordings;
import net.emustudio.application.ui.swing.SwingContent;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Toggle;
import net.emustudio.emulib.ui.Toolbar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Debugger, and a sidebar with status of the CPU, watches and devices. The debugger table, comments and the status are Swing
 * components; the rest is built with the UI API.
 * <p>
 * The sidebar keeps its width and the debugger gets the rest of the window. Dividers are placed when the panel is shown for
 * the first time; then they stay where the user moves them.
 */
public class EmulatorPanel extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulatorPanel.class);
    private static final int GAP = 8;
    private static final int SIDEBAR_WIDTH = 370;
    private static final int MIN_SIDEBAR_WIDTH = 280;
    private static final int MIN_DEBUGGER_WIDTH = 360;
    private static final int MIN_STATUS_HEIGHT = 140;
    private static final int MIN_SECTION_HEIGHT = 120;

    private final VirtualComputer computer;
    private final Dialogs dialogs;
    private final GUI gui;
    private final EmulationController controller;

    private final DebugTableModel debugTableModel;
    private final DebugTable debugTable;
    private final ExecutedJumps jumps; // null if there is no CPU
    private final List<Button> pageButtons = new ArrayList<>();
    private final StatusPanel status;
    private final WatchesView watches;
    private final TargetFrequency targetFrequency; // null if there is no CPU
    private final Timer liveRefresh = new Timer(StatusView.LIVE_REFRESH_MILLIS, e -> refreshLive());
    private final Recordings recordings;
    private final RecordingPanel recordingPanel;
    private final JSplitPane workspace; // debugger | sidebar
    private final JSplitPane sidebar; // status and watches | devices
    private final JSplitPane statusAndWatches;
    private boolean dividersPlaced;

    private Button first;
    private Button stepBack;
    private Button stop;
    private Button pause;
    private Button run;
    private Button runTimed;
    private Button step;
    private Toggle fold;

    private final CPUContext cpuContext; // null if there is no CPU
    private int followedLocation = -1;
    private IntConsumer locationListener = location -> {
    };

    private final MemoryContext<?> memoryContext;
    private final MemoryListener memoryListener;
    private boolean listensToMemory;

    /**
     * @param debuggerState saved watches
     * @param showSource    shows a position in the source code
     */
    public EmulatorPanel(VirtualComputer computer, Dialogs dialogs, GUI gui,
                         EmulationController controller, AnnotationStore annotations, DebuggingImpl debugging,
                         DebuggerState debuggerState, AnnotationOwners owners, Consumer<SourceCodePosition> showSource) {
        super(new BorderLayout(0, UIScale.scale(GAP)));
        this.computer = computer;
        this.dialogs = dialogs;
        this.gui = Objects.requireNonNull(gui);
        this.controller = Objects.requireNonNull(controller);
        this.memoryContext = computer.getMemory()
                .flatMap(memory -> computer.findContext(memory, MemoryContext.class))
                .orElse(null);
        CPU cpu = computer.getCPU().orElse(null);
        CPUContext cpuContext = Optional.ofNullable(cpu)
                .flatMap(c -> computer.findContext(c, CPUContext.class))
                .orElse(null);
        this.cpuContext = cpuContext;
        boolean breakpointsSupported = cpuContext != null && cpu.isBreakpointSupported();

        List<DebuggingImpl.Column> columns = debugging.getDebugColumns();
        this.debugTableModel = (cpuContext == null)
                ? new DebugTableModel(columns)
                : new DebugTableModel(cpu, cpuContext, memoryContext, columns, annotations, owners);
        StepObservers stepObservers = (cpu == null) ? null : new StepObservers(cpu);
        this.jumps = (cpuContext == null) ? null
                : new ExecutedJumps(stepObservers, cpuContext.getDecoder(), cpu::getAddressSpaceSize);
        this.debugTable = new DebugTable(debugTableModel, jumps);
        AnnotationEditor annotationEditor = (cpuContext == null) ? null : new AnnotationEditor(
                gui, annotations, debugTableModel::formatAddress, cpu.getAddressSpaceSize()
        );
        if (cpuContext != null) {
            AnnotationMenu.install(
                    debugTable, debugTableModel, annotations, annotationEditor, breakpointsSupported, showSource
            );
        }
        annotations.addListener(new AnnotationRefresh(this::refresh));
        debugTable.addPropertyChangeListener(
                DebugTable.SELECTED_LOCATION, e -> locationListener.accept((Integer) e.getNewValue())
        );

        this.watches = new WatchesView(
                debugging, Runnable::run, debuggerState.getWatches(), debuggerState::setWatches
        );
        this.targetFrequency = (cpuContext == null) ? null : new TargetFrequency(cpu, cpuContext, dialogs);
        this.status = new StatusPanel(cpu != null, debugging.getStatusEntries(), createTargetFrequency());
        this.recordings = (cpuContext == null) ? null : new Recordings(
                computer.getComputerConfig().getName(), cpu, stepObservers, cpuContext, memoryContext,
                debugging.getPluginSymbols()
        );
        this.recordingPanel = (recordings == null) ? null : new RecordingPanel(recordings, gui, dialogs);

        BreakpointsWindow breakpoints = breakpointsSupported ? new BreakpointsWindow(
                gui, annotations, owners, controller, dialogs, debugTableModel::formatAddress,
                cpu.getAddressSpaceSize(), this::refresh, SwingUtilities::invokeLater
        ) : null;
        JComponent toolbar = embed(content -> buildDebugToolbar(content.toolbar(), breakpoints));
        JComponent annotationBar = (cpuContext == null) ? null : new AnnotationBar(
                debugTable, debugTableModel, annotations, annotationEditor, gui, dialogs,
                cpuContext::getInstructionLocation, cpu.getAddressSpaceSize()
        );
        JComponent debugger = createDebugger(annotationBar);
        JComponent statusSection = createStatusSection();
        JComponent watchesSection = embed(content -> buildWatches(content, new SymbolsWindow(gui, debugging)));
        JComponent devices = embed(this::buildDevices);
        setMinimumSize(debugger, MIN_DEBUGGER_WIDTH, 180);
        setMinimumSize(statusSection, MIN_SIDEBAR_WIDTH, MIN_STATUS_HEIGHT);
        setMinimumSize(watchesSection, MIN_SIDEBAR_WIDTH, MIN_SECTION_HEIGHT);
        setMinimumSize(devices, MIN_SIDEBAR_WIDTH, MIN_SECTION_HEIGHT);

        this.statusAndWatches = split(JSplitPane.VERTICAL_SPLIT, statusSection, watchesSection, 2.0 / 3);
        this.sidebar = split(JSplitPane.VERTICAL_SPLIT, statusAndWatches, devices, 0.75);
        this.workspace = split(JSplitPane.HORIZONTAL_SPLIT, debugger, sidebar, 1.0);
        int gap = UIScale.scale(GAP);
        setBorder(BorderFactory.createEmptyBorder(gap, gap, gap, gap));
        add(toolbar, BorderLayout.NORTH);
        add(workspace, BorderLayout.CENTER);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) {
                placeDividers();
            }
        });
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                placeDividers();
            }
        });

        this.memoryListener = (from, to) -> {
            debugTableModel.memoryChanged(from, to);
            if (jumps != null) {
                jumps.forget(from, to);
            }
            refreshLater();
        };
        if (cpuContext != null) {
            cpuContext.addCPUListener(new CPUListener() {
                @Override
                public void internalStateChanged() {
                    refreshLater();
                }
            });
        }
        controller.addRunStateListener(runState -> SwingUtilities.invokeLater(() -> updateRunState(runState)));
        updateRunState(controller.getRunState());
    }

    /**
     * @param listener receives the address which the user selects in the debugger, and the address of the current
     *                 instruction when it changes in a stopped CPU while the debugger is visible
     */
    void setLocationListener(IntConsumer listener) {
        this.locationListener = Objects.requireNonNull(listener);
    }

    /**
     * Selects an address in the debugger. It does nothing when the debugger does not follow the CPU.
     */
    void showLocation(int location) {
        if (cpuContext != null && debugTable.isEnabled()) {
            debugTable.showLocation(location);
        }
    }

    private void followInstruction() {
        int location = (cpuContext == null) ? -1 : cpuContext.getInstructionLocation();
        if (location != followedLocation) {
            followedLocation = location;
            if (isShowing()) {
                locationListener.accept(location);
            }
        }
    }

    /**
     * Stops and closes the recordings.
     */
    public void dispose() {
        liveRefresh.stop();
        if (recordingPanel != null) {
            recordingPanel.dispose();
            recordings.close();
        }
    }

    private JComponent embed(Consumer<Panel> build) {
        Panel content = gui.panel();
        build.accept(content);
        return SwingContent.component(content);
    }

    private static JSplitPane split(int orientation, JComponent first, JComponent second, double weight) {
        JSplitPane split = new JSplitPane(orientation, true, first, second);
        split.setBorder(null);
        split.setResizeWeight(weight);
        split.setOneTouchExpandable(true);
        split.setDividerSize(ArrowSplitPaneUI.DIVIDER_SIZE);
        split.setFocusable(false);
        return split;
    }

    private static void setMinimumSize(JComponent component, int width, int height) {
        component.setMinimumSize(UIScale.scale(new Dimension(width, height)));
    }

    private JComponent createStatusSection() {
        JScrollPane scroll = new JScrollPane(
                status, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );
        scroll.setBorder(null);
        JPanel section = new JPanel(new BorderLayout());
        section.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("CPU status / registers"), BorderFactory.createEmptyBorder(2, 6, 6, 6)
        ));
        section.add(scroll, BorderLayout.CENTER);
        return section;
    }

    /**
     * @return field with the frequency of the CPU; null if the CPU has none
     */
    private JComponent createTargetFrequency() {
        Panel content = gui.panel();
        return (targetFrequency != null && targetFrequency.build(content)) ? SwingContent.component(content) : null;
    }

    /**
     * @param annotationBar null if there is no CPU
     */
    private JComponent createDebugger(JComponent annotationBar) {
        JScrollPane scroll = new JScrollPane(
                debugTable, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        );
        scroll.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                debugTable.dispatchEvent(e); // Debug table is not shrinking, just expanding...
            }
        });
        scroll.setBorder(null);
        JPanel bar = new JPanel(new BorderLayout(UIScale.scale(GAP), 0));
        bar.add(embed(content -> buildPagesToolbar(content.toolbar())), BorderLayout.LINE_START);
        if (annotationBar != null) {
            bar.add(annotationBar, BorderLayout.CENTER);
        }
        JPanel debugger = new JPanel(new BorderLayout(0, UIScale.scale(4)));
        debugger.add(scroll, BorderLayout.CENTER);
        debugger.add(bar, BorderLayout.SOUTH);

        JTabbedPane views = new JTabbedPane();
        views.add("Debugger", debugger);
        if (recordingPanel != null) {
            views.add("Recording", SwingContent.component(recordingPanel.getPanel()));
        }
        return views;
    }

    /**
     * @param breakpoints null if breakpoints are not supported
     */
    private void buildDebugToolbar(Toolbar toolbar, BreakpointsWindow breakpoints) {
        button(toolbar, "Reset emulation", "reset.svg", controller::reset);
        toolbar.separator();
        first = button(toolbar, "Jump to beginning", "jump-to-beginning.svg", () -> moveTo(0));
        stepBack = button(toolbar, "Step back", "step-back.svg",
                () -> moveTo(debugTableModel.guessPreviousInstructionLocation()));
        stop = button(toolbar, "Stop emulation", "stop.svg", controller::stop);
        pause = button(toolbar, "Pause emulation", "pause.svg", controller::pause);
        run = button(toolbar, "Run emulation", "run.svg", () -> {
            debugTable.setEnabled(false);
            controller.start();
        });
        runTimed = button(toolbar, "Run \"timed\" emulation", "run-timed.svg", () -> dialogs
                .readInteger("Enter time slice in milliseconds:", "Timed emulation", 500)
                .ifPresent(slice -> controller.startTimed(slice, TimeUnit.MILLISECONDS)));
        step = button(toolbar, "Step forward", "step.svg", controller::step);
        toolbar.separator();
        button(toolbar, "Jump to address", "jump.svg", this::jumpToAddress);
        button(toolbar, "Show all breakpoints", "breakpoints.svg", () -> breakpoints.show())
                .enabled(breakpoints != null);
        toolbar.separator();
        button(toolbar, "Show operating memory", "grid.svg", () -> computer.getMemory().ifPresent(Memory::showGUI))
                .enabled(computer.getMemory().filter(Memory::isGuiSupported).isPresent());
    }

    private void buildPagesToolbar(Toolbar toolbar) {
        pageButton(toolbar, "Go to the first page", "page-first.svg", debugTableModel::firstPage);
        seekButton(toolbar, "backward", debugTableModel::seekBackwardPage);
        pageButton(toolbar, "Go to the previous page", "page-back.svg", debugTableModel::previousPage);
        pageButton(toolbar, "Go to the current page", "page-current.svg", debugTableModel::currentPage);
        pageButton(toolbar, "Go to the next page", "page-forward.svg", debugTableModel::nextPage);
        seekButton(toolbar, "forward", debugTableModel::seekForwardPage);
        toolbar.separator();
        fold = toolbar.toggle("Fold identical repeats").icon(GuiUtils.icon("emulation/fold.svg"))
                .onChange(debugTableModel::setFolding);
    }

    private void pageButton(Toolbar toolbar, String text, String icon, Runnable action) {
        pageButtons.add(button(toolbar, text, icon, action));
    }

    private void seekButton(Toolbar toolbar, String direction, IntConsumer seek) {
        int[] lastPages = {10};
        pageButton(toolbar, "Seek several pages " + direction, "page-seek-" + direction + ".svg", () -> dialogs
                .readInteger("Number of pages to seek " + direction + ":", "Seek", lastPages[0])
                .ifPresent(pages -> {
                    lastPages[0] = pages;
                    seek.accept(pages);
                }));
    }

    private static Button button(Toolbar toolbar, String text, String icon, Runnable action) {
        return toolbar.button(text, action).icon(GuiUtils.icon(icon));
    }

    private void buildDevices(Container<?> container) {
        List<Device> devices = computer.getDevices();
        List<String> names = PluginNames.ofDevices(computer);
        Section section = container.section("Peripheral devices").grow();
        ListBox<Device> list = section.listBox(devices)
                .format(device -> names.get(devices.indexOf(device)))
                .grow()
                .onOpen(this::showDevice);
        Panel buttons = section.row();
        buttons.label("").grow();
        Button show = buttons.button("Show device...", () -> list.getSelected().ifPresent(this::showDevice))
                .enabled(false);
        list.onSelect(device -> show.enabled(device.isGuiSupported()));
    }

    private void buildWatches(Container<?> container, SymbolsWindow symbols) {
        watches.build(container.section("Watches").grow())
                .button("Symbols...", symbols::show)
                .tooltip("Show symbols and operators which expressions can use");
    }

    /**
     * Gives the status of the CPU the height which it needs, if enough is left for watches and devices.
     */
    private void placeDividers() {
        if (dividersPlaced || !isShowing() || workspace.getWidth() <= 0 || workspace.getHeight() <= 0) {
            return;
        }
        dividersPlaced = true;
        validate();
        workspace.setDividerLocation(Math.max(
                UIScale.scale(MIN_DEBUGGER_WIDTH),
                workspace.getWidth() - UIScale.scale(SIDEBAR_WIDTH) - workspace.getDividerSize()
        ));
        int height = sidebar.getHeight() - sidebar.getDividerSize() - statusAndWatches.getDividerSize();
        int rest = height - statusAndWatches.getTopComponent().getPreferredSize().height;
        int section = Math.max(UIScale.scale(MIN_SECTION_HEIGHT), Math.min(rest / 2, height / 4));
        sidebar.setDividerLocation(sidebar.getHeight() - section - sidebar.getDividerSize());
        validate();
        statusAndWatches.setDividerLocation(statusAndWatches.getHeight() - section - statusAndWatches.getDividerSize());
    }

    private void showDevice(Device device) {
        try {
            device.showGUI();
        } catch (Exception e) {
            LOGGER.error("Cannot show device.", e);
            dialogs.showError("Unexpected error. Please see log file for details", "Show device");
        }
    }

    private void moveTo(int location) {
        controller.setInstructionLocation(location).thenRun(this::refreshLater);
    }

    private void jumpToAddress() {
        dialogs.readInteger("Memory address:", "Jump to address", 0).ifPresent(address -> controller
                .setInstructionLocation(address)
                .whenComplete((result, error) -> SwingUtilities.invokeLater(() -> {
                    if (error == null) {
                        refresh();
                    } else {
                        Throwable cause = (error instanceof CompletionException) ? error.getCause() : error;
                        dialogs.showError("Cannot jump: " + cause.getMessage(), "Jump to address");
                    }
                })));
    }

    private void refreshLater() {
        SwingUtilities.invokeLater(this::refresh);
    }

    private void refresh() {
        observeJumps();
        if (debugTable.isEnabled()) {
            debugTableModel.refresh();
            debugTable.repaint();
            status.refresh();
            watches.refresh();
            refreshTargetFrequency();
            if (controller.getRunState() != CPU.RunState.STATE_RUNNING) {
                followInstruction();
            }
        }
    }

    private void refreshLive() {
        observeJumps();
        status.refreshLive();
        refreshTargetFrequency();
    }

    private void observeJumps() {
        if (jumps != null) {
            jumps.observe();
        }
    }

    private void refreshTargetFrequency() {
        if (targetFrequency != null) {
            targetFrequency.refresh();
        }
    }

    private void updateRunState(CPU.RunState state) {
        boolean active = state == CPU.RunState.STATE_RUNNING;
        boolean timed = active && controller.isTimedRunning();
        boolean running = active && !timed;
        boolean canRun = state == CPU.RunState.STATE_STOPPED_BREAK;

        first.enabled(!active);
        stepBack.enabled(!active);
        stop.enabled(active || canRun);
        pause.enabled(active);
        run.enabled(canRun);
        runTimed.enabled(canRun);
        step.enabled(canRun);

        // The debugger does not follow the CPU while it runs; in timed emulation it does
        debugTable.setEnabled(!running);
        debugTable.setVisible(!running);
        pageButtons.forEach(button -> button.enabled(!running));
        fold.enabled(!running && debugTableModel.isFoldingSupported());
        listenToMemory(!running);

        status.setRunning(running);
        if (running) {
            liveRefresh.start();
            watches.emulationStarted();
        } else {
            liveRefresh.stop();
            watches.emulationStopped();
        }
        if (recordingPanel != null) {
            if (active) {
                recordingPanel.emulationStarted();
            } else {
                recordingPanel.emulationStopped();
            }
        }
        if (!active && !canRun) {
            debugTableModel.currentPage();
        }
        refresh();
    }

    private void listenToMemory(boolean listen) {
        if (memoryContext != null && listen != listensToMemory) {
            listensToMemory = listen;
            if (listen) {
                memoryContext.addMemoryListener(memoryListener);
            } else {
                memoryContext.removeMemoryListener(memoryListener);
            }
        }
    }
}
