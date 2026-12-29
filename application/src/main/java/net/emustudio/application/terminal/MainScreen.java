/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import net.emustudio.application.DaemonThreads;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.debugging.DebuggerState;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.debugging.view.StatusView;
import net.emustudio.application.debugging.view.WatchesView;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.gui.debugging.BreakpointsWindow;
import net.emustudio.application.gui.debugging.SymbolsWindow;
import net.emustudio.application.gui.debugging.TargetFrequency;
import net.emustudio.application.gui.dialogs.AboutDialog;
import net.emustudio.application.gui.settings.SettingsWindow;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.naming.PluginNames;
import net.emustudio.application.debugging.listing.DebugListing;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunStateListener;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.CPUListener;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.emulib.plugin.memory.MemoryListener;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Content of the main window when emuStudio runs in a terminal: machine control, debugger listing, status of the CPU,
 * watches, editing, compiling and loading a program, and the list of plugin windows.
 * <p>
 * The screen is built only from the widgets of emuLib, so any renderer can show it. Listeners of the emulation only
 * post work to one background thread, which evaluates the listing, the status and the watches; tables show snapshots
 * of the results, so the UI thread never waits for plugins.
 */
@ThreadSafe
public final class MainScreen {
    private static final Logger LOGGER = LoggerFactory.getLogger(MainScreen.class);
    private static final double SPLIT_RATIO = 0.6;
    private static final int TIMED_SLICE_MILLIS = 500;

    static final Key RESET_KEY = Key.of(Key.Code.F2);
    static final Key JUMP_KEY = Key.of(Key.Code.F4);
    static final Key RUN_KEY = Key.of(Key.Code.F5);
    static final Key RUN_TIMED_KEY = Key.of(Key.Code.F5).withShift();
    static final Key PAUSE_KEY = Key.of(Key.Code.F6);
    static final Key STEP_KEY = Key.of(Key.Code.F7);
    static final Key STEP_BACK_KEY = Key.of(Key.Code.F8);
    static final Key STOP_KEY = Key.of(Key.Code.F9);
    static final Key QUIT_KEY = Key.of(Key.Code.F10);

    private final VirtualComputer computer;
    private final EmulationController controller;
    private final AnnotationStore annotations;
    private final DebuggingImpl debugging;
    private final ExtendedDialogs dialogs;
    private final GUI gui;
    private final Executor uiThread;
    private final boolean hasInputFile;
    private final boolean hasCpu;
    private final CPUContext cpuContext;
    private final MemoryContext<?> memoryContext;

    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            DaemonThreads.named("emuStudio main screen")
    );
    private final Executor tasks = this::post;
    private final DebugListing debugListing;
    private final ListingView listing;
    private final StatusView status;
    private final WatchesView watches;
    private final ProgramView program;
    private final TargetFrequency frequency; // null without a CPU

    private final AtomicBoolean built = new AtomicBoolean();
    private final AtomicBoolean disposed = new AtomicBoolean();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final AtomicBoolean followPending = new AtomicBoolean();
    private final Object memoryLock = new Object();
    @GuardedBy("memoryLock")
    private boolean listensToMemory;

    private final RunStateListener runStateListener = state -> post(() -> updateRunState(state));
    private final CPUListener cpuListener = new CPUListener() {
        @Override
        public void internalStateChanged() {
            requestRefresh(false);
        }
    };
    private final AnnotationListener annotationListener = new AnnotationListener() {
        @Override
        public void added(Annotation annotation) {
            requestRefresh(false);
        }

        @Override
        public void removed(Annotation annotation) {
            requestRefresh(false);
        }
    };
    private final MemoryListener memoryListener;

    private volatile Window window;
    private Button run;
    private Button runTimed;
    private Button pause;
    private Button stop;
    private Button step;
    private Button stepBack;
    private Button jump;
    private Button reset;
    private Label state;

    /**
     * Creates the screen. Nothing is shown until {@link #build(Window)}.
     *
     * @param computer       virtual computer, initialized
     * @param controller     controller of the emulation, attached to the computer
     * @param annotations    annotations, e.g. breakpoints
     * @param debugging      debugging expressions, finished initialization
     * @param debuggerState  saved watches
     * @param programLoaders where a compiled program can be loaded
     * @param appSettings    settings of the application
     * @param dialogs        dialogs of the terminal
     * @param gui            creates windows opened from the main one
     * @param uiThread       runs actions later in the UI thread
     * @param inputFile      source file to edit, if given on the command line
     */
    public MainScreen(VirtualComputer computer, EmulationController controller, AnnotationStore annotations,
                      DebuggingImpl debugging, DebuggerState debuggerState, ProgramLoaders programLoaders,
                      AppSettings appSettings, ExtendedDialogs dialogs, GUI gui, Executor uiThread,
                      Optional<Path> inputFile) {
        this.computer = Objects.requireNonNull(computer);
        this.controller = Objects.requireNonNull(controller);
        this.annotations = Objects.requireNonNull(annotations);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = Objects.requireNonNull(gui);
        this.uiThread = Objects.requireNonNull(uiThread);
        this.debugging = Objects.requireNonNull(debugging);
        this.hasInputFile = inputFile.isPresent();
        Objects.requireNonNull(appSettings);

        Optional<CPU> cpu = computer.getCPU();
        Optional<CPUContext> context = cpu.flatMap(c -> computer.findContext(c, CPUContext.class));
        this.hasCpu = context.isPresent();
        this.cpuContext = context.orElse(null);
        this.memoryContext = computer.getMemory()
                .flatMap(memory -> computer.findContext(memory, MemoryContext.class))
                .orElse(null);

        List<DebuggingImpl.Column> columns = debugging.getDebugColumns();
        this.debugListing = context
                .map(ctx -> new DebugListing(
                        cpu.get(), ctx, null, columns, annotations, new AnnotationOwners(computer)
                ))
                .orElseGet(() -> new DebugListing(columns));
        this.listing = new ListingView(debugListing, annotations, dialogs, tasks);
        this.status = new StatusView(hasCpu, debugging.getStatusEntries());
        this.watches = new WatchesView(debugging, tasks, debuggerState.getWatches(), debuggerState::setWatches);
        this.frequency = context.map(ctx -> new TargetFrequency(cpu.get(), ctx, dialogs)).orElse(null);
        this.program = new ProgramView(computer, programLoaders, dialogs, inputFile);
        this.memoryListener = (from, to) -> {
            listing.memoryChanged(from, to);
            requestRefresh(false);
        };
    }

    /**
     * Fills the window. Call it once, before the window is shown.
     *
     * @param window empty main window
     */
    public void build(Window window) {
        Objects.requireNonNull(window);
        if (!built.compareAndSet(false, true)) {
            throw new IllegalStateException("The main screen is already built");
        }
        this.window = window;

        Toolbar toolbar = window.toolbar();
        run = machineButton(toolbar, "Run", "Run", RUN_KEY, controller::start);
        runTimed = machineButton(toolbar, "Timed", "Run with a delay", RUN_TIMED_KEY, this::runTimed);
        pause = machineButton(toolbar, "Pause", "Pause", PAUSE_KEY, controller::pause);
        stop = machineButton(toolbar, "Stop", "Stop", STOP_KEY, controller::stop);
        step = machineButton(toolbar, "Step", "Step one instruction", STEP_KEY, controller::step);
        stepBack = machineButton(toolbar, "Back", "Step back", STEP_BACK_KEY, this::stepBack);
        jump = machineButton(toolbar, "Jump", "Jump to an address", JUMP_KEY, this::jump);
        reset = machineButton(toolbar, "Reset", "Reset the computer", RESET_KEY, controller::reset);
        toolbar.space();
        state = toolbar.label(hasCpu ? "" : "no CPU").style(Style.MUTED);
        toolbar.button("Quit", this::quit).shortcut(QUIT_KEY).tooltip(withKey("Quit emuStudio", QUIT_KEY));
        reset.enabled(hasCpu);

        Split split = window.splitRow().ratio(SPLIT_RATIO).grow();
        Tabs tabs = split.first().tabs().grow();
        Panel debuggerTab = tabs.tab("Debugger");
        listing.build(debuggerTab);
        if (hasCpu && computer.getCPU().filter(CPU::isBreakpointSupported).isPresent()) {
            debuggerTab.button("Breakpoints", breakpointsWindow()::show).tooltip("Show all breakpoints");
        }
        Panel programTab = tabs.tab("Program");
        program.build(programTab);
        if (computer.getCompiler().isPresent() && hasInputFile) {
            tabs.select(programTab);
        }
        window.onKey(event -> event.isPressed() && program.shortcut(event.getKey(), () -> tabs.select(programTab)));

        Panel right = split.second();
        Section cpuSection = right.section("CPU").grow();
        status.build(cpuSection);
        if (frequency != null) {
            Panel frequencyRow = cpuSection.row("Frequency");
            frequencyRow.visible(frequency.build(frequencyRow));
        }
        watches.build(right.section("Watches").grow())
                .button("Symbols", new SymbolsWindow(gui, debugging)::show)
                .tooltip("Show names and functions which expressions can use");
        buildPluginWindows(right.section("Plugin windows"));
        buildApplicationWindows(right.row());

        controller.addRunStateListener(runStateListener);
        if (cpuContext != null) {
            cpuContext.addCPUListener(cpuListener);
        }
        annotations.addListener(annotationListener);
        post(() -> updateRunState(controller.getRunState()));
        worker.scheduleWithFixedDelay(
                this::refreshLive, StatusView.LIVE_REFRESH_MILLIS, StatusView.LIVE_REFRESH_MILLIS,
                TimeUnit.MILLISECONDS
        );
    }

    /**
     * Removes listeners and stops background threads. Call it after the window is closed, before the emulation is
     * closed. Calling it again does nothing.
     */
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        controller.removeRunStateListener(runStateListener);
        if (cpuContext != null) {
            cpuContext.removeCPUListener(cpuListener);
        }
        annotations.removeListener(annotationListener);
        stopListeningToMemory();
        worker.shutdownNow();
        try {
            if (!worker.awaitTermination(1, TimeUnit.SECONDS)) {
                LOGGER.warn("The main screen did not stop in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        program.dispose();
    }

    private Button machineButton(Toolbar toolbar, String text, String tooltip, Key key, Runnable action) {
        return toolbar.button(text, action)
                .shortcut(key)
                .tooltip(withKey(tooltip, key))
                .enabled(false);
    }

    private static String withKey(String tooltip, Key key) {
        return tooltip + " (" + key + ")";
    }

    private void buildPluginWindows(Container<?> container) {
        List<PluginWindow> windows = new ArrayList<>();
        computer.getMemory()
                .filter(Memory::isGuiSupported)
                .ifPresent(memory -> windows.add(new PluginWindow(
                        memory.getDescriptor().getTitle(), memory::showGUI, "Show memory"
                )));
        List<Device> devices = computer.getDevices();
        List<String> deviceNames = PluginNames.ofDevices(computer);
        for (int i = 0; i < devices.size(); i++) {
            Device device = devices.get(i);
            if (device.isGuiSupported()) {
                windows.add(new PluginWindow(deviceNames.get(i), device::showGUI, "Show device"));
            }
        }
        if (windows.isEmpty()) {
            container.label("No plugin has a window.").style(Style.MUTED);
        } else {
            container.listBox(windows)
                    .format(w -> w.title)
                    .tooltip("Enter shows the window")
                    .onOpen(this::show);
        }
    }

    private void buildApplicationWindows(Container<?> container) {
        container.button("Settings", () -> SettingsWindow.show(gui, computer, dialogs))
                .tooltip("Settings of plugins");
        container.button("Computer", () -> ComputerWindow.show(gui, computer))
                .tooltip("Details about plugins of the computer");
        String computerName = computer.getComputerConfig().getName();
        container.button("About", () -> dialogs.showInfo(AboutDialog.getText(computerName), "About emuStudio"));
    }

    private BreakpointsWindow breakpointsWindow() {
        return new BreakpointsWindow(
                gui, annotations, new AnnotationOwners(computer), controller, dialogs, debugListing::formatAddress,
                computer.getCPU().orElseThrow().getAddressSpaceSize(), () -> requestRefresh(true), uiThread
        );
    }

    private void quit() {
        if (program.confirmClose()) {
            window.close();
        }
    }

    private void show(PluginWindow pluginWindow) {
        try {
            pluginWindow.show.run();
        } catch (Exception e) {
            LOGGER.error("Cannot show window of {}", pluginWindow.title, e);
            dialogs.showError("Unexpected error. Please see log file for details", pluginWindow.action);
        }
    }

    private void runTimed() {
        dialogs.readInteger("Enter time slice in milliseconds:", "Timed emulation", TIMED_SLICE_MILLIS)
                .ifPresent(millis -> controller.startTimed(millis, TimeUnit.MILLISECONDS));
    }

    private void jump() {
        dialogs.readInteger("Memory address:", "Jump to address", 0).ifPresent(
                address -> controller.setInstructionLocation(address).whenComplete((result, error) -> {
                    if (error == null) {
                        requestRefresh(true);
                    } else {
                        Throwable cause = (error instanceof CompletionException) ? error.getCause() : error;
                        dialogs.showError("Cannot jump: " + cause.getMessage(), "Jump to address");
                    }
                })
        );
    }

    private void stepBack() {
        post(() -> controller.setInstructionLocation(listing.guessPreviousInstructionLocation())
                .thenRun(() -> requestRefresh(true)));
    }

    private void post(Runnable task) {
        try {
            worker.execute(() -> {
                try {
                    task.run();
                } catch (RejectedExecutionException e) {
                    LOGGER.debug("Task is ignored, the main screen is being disposed", e);
                } catch (RuntimeException e) {
                    LOGGER.error("Main screen failed", e);
                }
            });
        } catch (RejectedExecutionException e) {
            LOGGER.debug("Task is ignored, the main screen is disposed", e);
        }
    }

    /**
     * Refreshes all views in the worker thread. Many requests in a row cause one refresh.
     *
     * @param followCurrent select the current instruction in the listing
     */
    private void requestRefresh(boolean followCurrent) {
        if (followCurrent) {
            followPending.set(true);
        }
        if (refreshPending.compareAndSet(false, true)) {
            post(() -> {
                refreshPending.set(false);
                refreshAll(followPending.getAndSet(false));
            });
        }
    }

    // worker thread only
    private void refreshAll(boolean followCurrent) {
        listing.refresh(followCurrent);
        status.refresh();
        watches.refresh();
        refreshFrequency();
    }

    // worker thread only
    private void refreshLive() {
        status.refreshLive();
        refreshFrequency();
    }

    private void refreshFrequency() {
        if (frequency != null) {
            uiThread.execute(frequency::refresh);
        }
    }

    // worker thread only
    private void updateRunState(CPU.RunState runState) {
        if (!hasCpu) {
            return;
        }
        boolean timedRunning = runState == CPU.RunState.STATE_RUNNING && controller.isTimedRunning();
        if (runState != CPU.RunState.STATE_RUNNING) {
            stopped(runState, false);
        } else if (timedRunning) {
            stopped(CPU.RunState.STATE_STOPPED_BREAK, true);
        } else {
            running();
        }
        state.text(timedRunning ? "running (timed)" : runState.toString());
        if (runState == CPU.RunState.STATE_STOPPED_ADDR_FALLOUT || runState == CPU.RunState.STATE_STOPPED_BAD_INSTR) {
            state.style(Style.ERROR);
        } else {
            state.style();
        }
    }

    // worker thread only
    private void stopped(CPU.RunState runState, boolean timedRunning) {
        pause.enabled(false);
        stepBack.enabled(true);
        jump.enabled(true);
        if (runState == CPU.RunState.STATE_STOPPED_BREAK && !timedRunning) {
            stop.enabled(true);
            runTimed.enabled(true);
            run.enabled(true);
            step.enabled(true);
        } else if (runState == CPU.RunState.STATE_STOPPED_BREAK) {
            stop.enabled(true);
            runTimed.enabled(false);
            pause.enabled(true);
            run.enabled(false);
            step.enabled(false);
            stepBack.enabled(false);
            jump.enabled(false);
        } else {
            stop.enabled(false);
            runTimed.enabled(false);
            run.enabled(false);
            step.enabled(false);
        }
        listing.setRunning(false);
        status.setRunning(false);
        watches.emulationStopped();
        if (runState != CPU.RunState.STATE_STOPPED_BREAK) {
            listing.currentPage();
        }
        refreshAll(true);
        listenToMemory();
    }

    // worker thread only
    private void running() {
        stop.enabled(true);
        pause.enabled(true);
        stepBack.enabled(false);
        run.enabled(false);
        step.enabled(false);
        jump.enabled(false);
        runTimed.enabled(false);
        stopListeningToMemory();
        listing.setRunning(true);
        status.setRunning(true);
        watches.emulationStarted();
    }

    private void listenToMemory() {
        synchronized (memoryLock) {
            if (memoryContext != null && !listensToMemory && !disposed.get()) {
                memoryContext.addMemoryListener(memoryListener);
                listensToMemory = true;
            }
        }
    }

    private void stopListeningToMemory() {
        synchronized (memoryLock) {
            if (memoryContext != null && listensToMemory) {
                memoryContext.removeMemoryListener(memoryListener);
                listensToMemory = false;
            }
        }
    }

    @Immutable
    private static final class PluginWindow {
        final String title;
        final Runnable show;
        final String action;

        PluginWindow(String title, Runnable show, String action) {
            this.title = Objects.requireNonNull(title);
            this.show = Objects.requireNonNull(show);
            this.action = Objects.requireNonNull(action);
        }
    }
}
