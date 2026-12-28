/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.studio;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.view.StatusView;
import net.emustudio.application.debugging.view.WatchesView;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.AnnotationRefresh;
import net.emustudio.application.gui.debugging.BreakpointsWindow;
import net.emustudio.application.gui.debugging.SymbolsWindow;
import net.emustudio.application.gui.debugging.TargetFrequency;
import net.emustudio.application.gui.debugtable.AnnotationMenu;
import net.emustudio.application.gui.debugtable.DebugTable;
import net.emustudio.application.gui.debugtable.DebugTableModel;
import net.emustudio.application.gui.recording.RecordingPanel;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.recording.Recordings;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.application.ui.WindowWidget;
import net.emustudio.application.ui.swing.SwingDisplay;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Debugger, devices, status of the CPU and watches. The debugger table and recordings are Swing components; the rest is
 * built with the UI API.
 */
public class EmulatorPanel extends JPanel {
    private static final Logger LOGGER = LoggerFactory.getLogger(EmulatorPanel.class);
    private static final String ICONS = "/net/emustudio/application/gui/dialogs/";

    private final VirtualComputer computer;
    private final ExtendedDialogs dialogs;
    private final PluginWindows windows;
    private final EmulationController controller;

    private final DebugTableModel debugTableModel;
    private final DebugTable debugTable;
    private final JComponent pages;
    private final StatusView status;
    private final WatchesView watches;
    private final TargetFrequency targetFrequency; // null if there is no CPU
    private final Timer liveRefresh = new Timer(StatusView.LIVE_REFRESH_MILLIS, e -> refreshLive());
    private final Recordings recordings;
    private final RecordingPanel recordingPanel;
    private final JSplitPane splitDevices = new JSplitPane(JSplitPane.VERTICAL_SPLIT, true);
    private boolean devicesDividerPlaced;

    private Button first;
    private Button stepBack;
    private Button stop;
    private Button pause;
    private Button run;
    private Button runTimed;
    private Button step;

    private final MemoryContext<?> memoryContext;
    private final MemoryListener memoryListener;
    private boolean listensToMemory;

    public EmulatorPanel(VirtualComputer computer, ExtendedDialogs dialogs, PluginWindows windows,
                         EmulationController controller, AnnotationStore annotations, DebuggingImpl debugging,
                         AnnotationOwners owners) {
        super(new BorderLayout());
        this.computer = computer;
        this.dialogs = dialogs;
        this.windows = Objects.requireNonNull(windows);
        this.controller = Objects.requireNonNull(controller);
        this.memoryContext = computer.getMemory()
                .flatMap(memory -> computer.findContext(memory, MemoryContext.class))
                .orElse(null);
        CPU cpu = computer.getCPU().orElse(null);
        CPUContext cpuContext = Optional.ofNullable(cpu)
                .flatMap(c -> computer.findContext(c, CPUContext.class))
                .orElse(null);
        boolean breakpointsSupported = cpuContext != null && cpu.isBreakpointSupported();

        List<DebuggingImpl.Column> columns = debugging.getDebugColumns();
        this.debugTableModel = (cpuContext == null)
                ? new DebugTableModel(columns)
                : new DebugTableModel(cpu, cpuContext, columns, annotations, owners);
        this.debugTable = new DebugTable(debugTableModel);
        if (cpuContext != null) {
            AnnotationMenu.install(debugTable, debugTableModel, annotations, dialogs, breakpointsSupported);
        }
        annotations.addListener(new AnnotationRefresh(this::refresh));

        this.status = new StatusView(cpu != null, debugging.getStatusEntries());
        this.watches = new WatchesView(debugging, Runnable::run);
        this.targetFrequency = (cpuContext == null) ? null : new TargetFrequency(cpu, cpuContext, dialogs);
        this.recordings = (cpuContext == null) ? null : new Recordings(
                computer.getComputerConfig().getName(), cpu, cpuContext, memoryContext, debugging.getPluginSymbols()
        );
        this.recordingPanel = (recordings == null) ? null : new RecordingPanel(recordings, dialogs);

        BreakpointsWindow breakpoints = breakpointsSupported ? new BreakpointsWindow(
                windows, annotations, owners, controller, dialogs, debugTableModel::formatAddress,
                cpu.getAddressSpaceSize(), this::refresh
        ) : null;
        JComponent toolbar = embed(content -> buildDebugToolbar(content.toolbar(), breakpoints));
        this.pages = embed(content -> buildPagesToolbar(content.toolbar()));
        JComponent devices = embed(this::buildDevices);
        JComponent state = embed(content -> buildState(content, new SymbolsWindow(windows, debugging)));
        state.setPreferredSize(new Dimension(330, 400));

        splitDevices.setBorder(null);
        splitDevices.setResizeWeight(1.0);
        splitDevices.setTopComponent(createDebuggerPanel(toolbar));
        splitDevices.setBottomComponent(devices);
        splitDevices.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                placeDevicesDivider(devices);
            }
        });

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, true, splitDevices, state);
        split.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 0));
        split.setResizeWeight(1.0);
        split.setFocusable(false);
        add(split, BorderLayout.CENTER);

        this.memoryListener = (from, to) -> {
            debugTableModel.memoryChanged(from, to);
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
     * Stops and closes the recordings.
     */
    public void dispose() {
        liveRefresh.stop();
        if (recordingPanel != null) {
            recordingPanel.dispose();
            recordings.close();
        }
    }

    private JComponent embed(Consumer<Window> build) {
        WindowWidget content = windows.window("");
        build.accept(content);
        return SwingDisplay.embed(content);
    }

    private JComponent createDebuggerPanel(JComponent toolbar) {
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
        JPanel instructions = new JPanel(new BorderLayout(0, 5));
        instructions.add(scroll, BorderLayout.CENTER);
        instructions.add(pages, BorderLayout.SOUTH);

        JComponent views = instructions;
        if (recordingPanel != null) {
            views = new JTabbedPane();
            views.add("Instructions", instructions);
            views.add("Recording", recordingPanel);
        }
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder("Debugger"), BorderFactory.createEmptyBorder(4, 6, 6, 6)
        ));
        panel.add(toolbar, BorderLayout.NORTH);
        panel.add(views, BorderLayout.CENTER);
        return panel;
    }

    /**
     * @param breakpoints null if breakpoints are not supported
     */
    private void buildDebugToolbar(Toolbar toolbar, BreakpointsWindow breakpoints) {
        button(toolbar, "Reset emulation", "reset.png", controller::reset);
        toolbar.separator();
        first = button(toolbar, "Jump to beginning", "go-first.png", () -> moveTo(0));
        stepBack = button(toolbar, "Step back", "go-previous.png",
                () -> moveTo(debugTableModel.guessPreviousInstructionLocation()));
        stop = button(toolbar, "Stop emulation", "go-stop.png", controller::stop);
        pause = button(toolbar, "Pause emulation", "go-pause.png", controller::pause);
        run = button(toolbar, "Run emulation", "go-play.png", () -> {
            debugTable.setEnabled(false);
            controller.start();
        });
        runTimed = button(toolbar, "Run \"timed\" emulation", "go-play-time.png", () -> dialogs
                .readInteger("Enter time slice in milliseconds:", "Timed emulation", 500)
                .ifPresent(slice -> controller.startTimed(slice, TimeUnit.MILLISECONDS)));
        step = button(toolbar, "Step forward", "go-next.png", controller::step);
        toolbar.separator();
        button(toolbar, "Jump to address", "go-jump.png", this::jumpToAddress);
        button(toolbar, "Show all breakpoints", "breakpoints.png", () -> breakpoints.show())
                .enabled(breakpoints != null);
        toolbar.separator();
        button(toolbar, "Show operating memory", "grid_memory.gif", () -> computer.getMemory().ifPresent(Memory::showGUI))
                .enabled(computer.getMemory().filter(Memory::isGuiSupported).isPresent());
    }

    private void buildPagesToolbar(Toolbar toolbar) {
        toolbar.space();
        button(toolbar, "Go to the first page", "page-first.png", debugTableModel::firstPage);
        seekButton(toolbar, "backward", debugTableModel::seekBackwardPage);
        button(toolbar, "Go to the previous page", "page-back.png", debugTableModel::previousPage);
        button(toolbar, "Go to the current page", "page-current.png", debugTableModel::currentPage);
        button(toolbar, "Go to the next page", "page-forward.png", debugTableModel::nextPage);
        seekButton(toolbar, "forward", debugTableModel::seekForwardPage);
        toolbar.space();
    }

    private void seekButton(Toolbar toolbar, String direction, IntConsumer seek) {
        int[] lastPages = {10};
        button(toolbar, "Seek several pages " + direction, "page-seek-" + direction + ".png", () -> dialogs
                .readInteger("Number of pages to seek " + direction + ":", "Seek", lastPages[0])
                .ifPresent(pages -> {
                    lastPages[0] = pages;
                    seek.accept(pages);
                }));
    }

    private static Button button(Toolbar toolbar, String text, String icon, Runnable action) {
        return toolbar.button(text, action).icon(EmulatorPanel.class.getResource(ICONS + icon));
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

    private void buildState(Container<?> container, SymbolsWindow symbols) {
        Split split = container.splitColumn().ratio(0.5).grow();
        Section statusSection = split.first().section("CPU status").grow();
        if (targetFrequency != null) {
            targetFrequency.build(statusSection);
        }
        status.build(statusSection);
        watches.build(split.second().section("Watches").grow())
                .button("Symbols...", symbols::show)
                .tooltip("Show symbols and operators which expressions can use");
    }

    /**
     * Gives the peripheral devices panel its preferred height at first, and later whenever it is smaller; at most
     * half of the height. The debugger gets the rest and further growth.
     */
    private void placeDevicesDivider(JComponent devices) {
        int height = splitDevices.getHeight();
        int preferred = devices.getPreferredSize().height;
        if (height <= 0 || (devicesDividerPlaced && devices.getHeight() >= preferred)) {
            return;
        }
        devicesDividerPlaced = true;
        splitDevices.setDividerLocation(Math.max(height / 2, height - preferred - splitDevices.getDividerSize()));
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
        if (debugTable.isEnabled()) {
            debugTable.repaint();
            status.refresh();
            watches.refresh();
            refreshTargetFrequency();
        }
    }

    private void refreshLive() {
        status.refreshLive();
        refreshTargetFrequency();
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
        pages.setVisible(!running);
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
