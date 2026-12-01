/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.debugger;

import net.emustudio.application.emulation.debugger.DebuggerSession;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.debugger.InstructionRecording;
import net.emustudio.application.emulation.debugger.SourceAddressMap;
import net.emustudio.application.gui.debugger.DebuggerWidgets.Operation;
import net.emustudio.application.gui.dialogs.BreakpointDialog;
import net.emustudio.application.gui.framework.EmuStudioGui;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static net.emustudio.application.gui.debugger.DebuggerWidgets.*;

/**
 * Unified debugger workspace over CPU-visible addresses; browsing never changes PC.
 * <p>
 * Every emulator, memory and annotation event only schedules one coalesced {@link #sync()} on the EDT,
 * which reads the current state and brings all views up to date.
 */
public final class DebuggerPanel extends JPanel implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(DebuggerPanel.class);

    private IntConsumer addressSelectionListener = address -> {};
    private IntFunction<Optional<SourceCodePosition>> sourceAt;
    private Supplier<List<SourceAddressMap.Symbol>> compiledSymbols = List::of;
    private boolean sourceMappingsCurrent;
    private final DebuggerSession session;
    private final EmulationController execution;
    private final EmuStudioGui gui;
    private final Consumer<SourceCodePosition> sourceNavigator;
    private final Runnable breakpointsChanged;
    private final DebugTableImpl table;
    private final DebugTableModel instructionModel;
    private final JComponent instructionView;
    private final WatchesPanel watchesPanel;
    private final RecordingPanel recordingPanel;
    private final AnnotationEditor annotationEditor;
    private AnnotationSearchPanel search;
    private final JTabbedPane tabs = new JTabbedPane();
    private final Map<JComponent, BooleanSupplier> enablers = new LinkedHashMap<>();
    private boolean disposed, running, pcMoved;
    private int selectedAddress, lastInstructionAddress;
    private CPU.RunState appliedState;
    private int appliedPc;
    private long appliedAnnotationRevision = -1;

    private final AtomicBoolean syncQueued = new AtomicBoolean();
    private final Runnable annotationListener = this::changed;
    private final Consumer<CPU.RunState> executionListener = state -> changed();
    private final MemoryContext.MemoryListener memoryListener = new MemoryContext.MemoryListener() {
        @Override public void memoryContentChanged(int from, int to) { changed(); }
        @Override public void memorySizeChanged() { changed(); }
    };
    private final CPUContext.CPUListener stateListener = new CPUContext.CPUListener() {
        @Override public void runStateChanged(CPU.RunState state) { changed(); }
        @Override public void internalStateChanged() { changed(); }
    };

    public DebuggerPanel(
            DebuggerSession session,
            EmulationController execution,
            DebugTableImpl table,
            JComponent instructionView,
            Consumer<SourceCodePosition> sourceNavigator,
            Runnable breakpointsChanged,
            EmuStudioGui gui) {
        this.session = Objects.requireNonNull(session);
        this.sourceAt = session::sourceAt;
        this.execution = Objects.requireNonNull(execution);
        this.gui = Objects.requireNonNull(gui);
        this.table = Objects.requireNonNull(table);
        this.instructionView = Objects.requireNonNull(instructionView);
        this.sourceNavigator = sourceNavigator;
        this.breakpointsChanged = Objects.requireNonNull(breakpointsChanged);
        instructionModel = table.instructionModel();
        lastInstructionAddress = execution.cpuContext().getInstructionLocation();
        selectedAddress = lastInstructionAddress;
        instructionModel.setDebuggerSession(session);
        table.setFlowNavigation(address -> guard(() -> navigate(address)));
        watchesPanel = new WatchesPanel(gui, session, this::live, this::submitUpdate);
        recordingPanel = new RecordingPanel(gui, session);
        annotationEditor = new AnnotationEditor(gui, this, session);
        instructionModel.setPresentation(this::sourceLabelsAt, this::areListingValuesVisible,
                () -> areListingValuesVisible() && !execution.isBusy());
        instructionModel.setFoldBoundaries(() -> sourceMappingsCurrent ? compiledSymbols.get().stream()
                .flatMap(symbol -> symbol.location.stream()).map(location -> location.address).collect(Collectors.toSet()) : Set.of());
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setInstructionRowPresentation(row -> {
            if (!areListingValuesVisible()) return false;
            int address = instructionModel.getLocationAt(row);
            return address >= 0 && session.isBreakpointSet(address);
        }, row -> areListingValuesVisible() ? annotationTooltip(instructionModel.getLocationAt(row)) : null,
                this::selectInstructionAddress);
        table.setRowBackground(row -> areListingValuesVisible()
                ? annotationBackground(instructionModel.getLocationAt(row)) : null);
        enabledWhen(table, () -> !running);
        setLayout(new BorderLayout(6, 6));
        tabs.setName("debuggerViews");
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        tabs.addTab("Debugger", instructionView);
        tabs.addTab("Recording", recordingPanel);
        add(tabs, BorderLayout.CENTER);
        tabs.addChangeListener(event -> activateView());
        activateView();
        execution.cpuContext().addCPUListener(stateListener);
        execution.addExecutionListener(executionListener);
        session.annotationEngine.addListener(annotationListener);
        if (session.memory != null) session.memory.addMemoryListener(memoryListener);
        setMinimumSize(new Dimension(300, 160));
        installSelectionMenu();
        changed();
    }

    private void installSelectionMenu() {
        JPopupMenu selectionMenu = new JPopupMenu();
        JMenuItem goToSource = new JMenuItem("Go to source");
        goToSource.addActionListener(event -> guard(() -> showSource(selectedInstructionAddress())));
        selectionMenu.add(goToSource);
        selectionMenu.addSeparator();
        JMenuItem toggleBreakpoint = new JMenuItem("Set breakpoint");
        toggleBreakpoint.addActionListener(event -> guard(() -> {
            int address = selectedInstructionAddress();
            applyBreakpointRequest(new BreakpointDialog.Request(
                    session.isBreakpointSet(address) ? BreakpointDialog.Operation.UNSET : BreakpointDialog.Operation.SET,
                    address));
        }));
        selectionMenu.add(toggleBreakpoint);
        selectionMenu.addPopupMenuListener(new PopupMenuListener() {
            public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
                boolean enabled = isInstructionView() && table.getSelectedRow() >= 0 && !running
                        && !instructionModel.isFolded(table.convertRowIndexToModel(table.getSelectedRow()));
                int address = enabled ? selectedRowAddress() : -1;
                goToSource.setEnabled(address >= 0 && sourceAt.apply(address).isPresent());
                toggleBreakpoint.setEnabled(address >= 0 && isBreakpointDialogSupported());
                toggleBreakpoint.setText(address >= 0 && session.isBreakpointSet(address)
                        ? "Unset breakpoint" : "Set breakpoint");
            }
            public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {}
            public void popupMenuCanceled(PopupMenuEvent event) {}
        });
        table.addMouseListener(new MouseAdapter() {
            private void selectPopupRow(MouseEvent event) {
                if (!event.isPopupTrigger() && !SwingUtilities.isRightMouseButton(event)) return;
                int row = table.rowAtPoint(event.getPoint());
                if (isInstructionView()) {
                    if (row >= 0) table.setRowSelectionInterval(row, row);
                    else table.clearSelection();
                }
            }
            @Override public void mousePressed(MouseEvent event) { selectPopupRow(event); }
            @Override public void mouseReleased(MouseEvent event) {
                // Right-button press already selected the instruction and may have recentered the listing.
                if (!SwingUtilities.isRightMouseButton(event)) selectPopupRow(event);
            }
        });
        table.setComponentPopupMenu(selectionMenu);
    }

    public JComponent watchesPanel() {
        return watchesPanel;
    }

    public void addInstructionAnnotations(JToolBar tools) {
        if (session.cpu.getAddressSpaceSize() < 1) return;
        tools.add(new JToolBar.Separator(), "growy");
        search = new AnnotationSearchPanel(gui, session, annotationEditor, tools,
                () -> selectedAddress, entry -> guard(() -> navigate(entry.start)));
    }

    public void setAddressSelectionListener(IntConsumer listener) {
        addressSelectionListener = Objects.requireNonNull(listener);
    }

    public void setSourceLookup(IntFunction<Optional<SourceCodePosition>> lookup) {
        sourceAt = Objects.requireNonNull(lookup);
    }

    public void setSourceMappingsCurrent(boolean current) {
        if (sourceMappingsCurrent == current) return;
        sourceMappingsCurrent = current;
        repaintLabels();
    }

    public void setSymbols(Supplier<List<SourceAddressMap.Symbol>> values) {
        compiledSymbols = Objects.requireNonNull(values);
        repaintLabels();
    }

    private void repaintLabels() {
        instructionModel.refreshFolding();
        table.repaint();
    }

    private boolean areListingValuesVisible() {
        // Paint events can run before the queued UI update for continuous execution.
        return !disposed && !running
                && (execution.isStepping() || execution.getRunState() != CPU.RunState.STATE_RUNNING);
    }

    /** Automatic source following keeps the active debugger view. */
    public void synchronizeSourceAddress(SourceAddressMap.Location location) {
        if (!location.instruction) return;
        alignInstructionAddress(location.address);
        inspectAddress(location.address, () -> {
            selectListingInstruction(location.address);
        });
    }

    public void alignInstructionAddress(int address) {
        if (lastInstructionAddress == address) return;
        lastInstructionAddress = address;
        instructionModel.showAddress(address);
    }

    public void stepCompleted() {
        if (!disposed) changed();
    }

    void addRecording(List<InstructionRecording.Event> captured) {
        recordingPanel.addRecording(captured);
    }

    @Override
    public void close() {
        if (disposed) return;
        disposed = true;
        recordingPanel.close();
        if (search != null) search.close();
        execution.cpuContext().removeCPUListener(stateListener);
        execution.removeExecutionListener(executionListener);
        session.annotationEngine.removeListener(annotationListener);
        if (session.memory != null) session.memory.removeMemoryListener(memoryListener);
    }

    /** Called from any thread; schedules one {@link #sync()} for any number of changes. */
    private void changed() {
        if (syncQueued.compareAndSet(false, true)) SwingUtilities.invokeLater(() -> {
            syncQueued.set(false);
            sync();
        });
    }

    /** Brings all views up to date with the emulator state; runs on the EDT. */
    private void sync() {
        if (disposed) return;
        watchesPanel.refresh();
        long annotationRevision = session.annotationEngine.revision();
        if (annotationRevision != appliedAnnotationRevision) {
            appliedAnnotationRevision = annotationRevision;
            if (search != null) search.refresh();
            repaintLabels();
        }
        if (execution.isStepping()) return;
        CPU.RunState state = execution.getRunState();
        int pc = execution.cpuContext().getInstructionLocation();
        pcMoved |= state != appliedState || pc != appliedPc;
        appliedState = state;
        appliedPc = pc;
        if (running != (state == CPU.RunState.STATE_RUNNING)) {
            running = !running;
            updateActions();
        }
        if (running || execution.isBusy() || !isPaused()) return;
        if (!inspectBreakpointHit() && pcMoved) followPc(pc);
        pcMoved = false;
        recordingPanel.updateControls();
        if (tabs.getSelectedComponent() == recordingPanel) {
            try { recordingPanel.refresh(); } catch (IllegalArgumentException failure) { logFailure(LOGGER, failure); }
        }
        instructionModel.refreshFolding();
        table.repaint();
    }

    private void followPc(int pc) {
        lastInstructionAddress = pc;
        instructionModel.currentPage();
        if (pc >= 0) guard(() -> inspectAddress(pc, () -> {
            if (table.getSelectedRow() >= 0) selectInstructionAddress();
        }));
    }

    private boolean inspectBreakpointHit() {
        OptionalInt hit = session.takeBreakpointHit();
        if (hit.isEmpty()) return false;
        instructionModel.currentPage();
        lastInstructionAddress = execution.cpuContext().getInstructionLocation();
        showInstructions();
        guard(() -> navigate(hit.getAsInt()));
        return true;
    }

    private boolean isPaused() {
        try {
            session.requirePaused();
            return true;
        } catch (IllegalStateException notPaused) {
            return false;
        }
    }

    /** Runs a user action that needs a paused CPU; failures are reported. */
    private void guard(Operation operation) {
        if (disposed || execution.isBusy()) return;
        try {
            session.requirePaused();
            operation.run();
        } catch (Exception e) {
            logFailure(LOGGER, e);
        }
    }

    /** Runs a user action that does not require a paused CPU; failures are reported. */
    private void live(Operation operation) {
        if (disposed) return;
        try { operation.run(); } catch (Exception failure) { logFailure(LOGGER, failure); }
    }

    /** Applies a settings change; the session applies it immediately, even while the CPU runs. */
    private void submitUpdate(Operation operation) {
        live(() -> session.update(() -> {
            try { operation.run(); }
            catch (Exception failure) { throw new CompletionException(failure); }
        }).join());
        if (disposed) return;
        watchesPanel.refresh();
        recordingPanel.refresh();
    }

    private <C extends JComponent> C enabledWhen(C component, BooleanSupplier enabled) {
        enablers.put(component, enabled);
        return component;
    }

    private void updateActions() {
        enablers.forEach((component, enabled) -> component.setEnabled(enabled.getAsBoolean()));
        if (search != null) search.updateState();
        recordingPanel.updateControls();
        annotationEditor.updateState();
    }

    public void showInstructions() {
        tabs.setSelectedComponent(instructionView);
    }

    public boolean isInstructionView() {
        return tabs.getSelectedComponent() == instructionView;
    }

    private int selectedInstructionAddress() {
        int address = isInstructionView() ? selectedRowAddress() : -1;
        if (address < 0) throw new IllegalStateException("Select an instruction first");
        return address;
    }

    /** Address of the selected listing row, or -1 when no row (or an empty row) is selected. */
    private int selectedRowAddress() {
        int row = table.getSelectedRow();
        return row < 0 ? -1 : instructionModel.getLocationAt(table.convertRowIndexToModel(row));
    }

    private void activateView() {
        int previous = selectedAddress;
        if (search != null) search.hideResults();
        if (tabs.getSelectedComponent() == recordingPanel) recordingPanel.refresh();
        if (isInstructionView()) {
            selectedAddress = lastInstructionAddress;
            if (table.getSelectedRow() >= 0) selectInstructionAddress();
            table.getAccessibleContext().setAccessibleName("Instruction listing");
        }
        updateActions();
        revalidate();
        repaint();
        if (selectedAddress != previous) notifyAddressSelection();
    }

    public boolean isBreakpointDialogSupported() {
        return session.debug != null;
    }

    public void showBreakpointDialog(JFrame parent) {
        if (!isBreakpointDialogSupported()) return;
        if (table.getSelectedRow() >= 0 && instructionModel.isFolded(table.convertRowIndexToModel(table.getSelectedRow())))
            navigate(selectedRowAddress());
        BreakpointDialog dialog = new BreakpointDialog(parent, gui, selectedAddress,
                session.cpu.getAddressSpaceSize(), session::isBreakpointSet,
                this::applyBreakpointRequest);
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
    }

    boolean applyBreakpointRequest(BreakpointDialog.Request request) {
        try {
            if (request.address < 0 || request.address >= session.cpu.getAddressSpaceSize())
                throw new IllegalArgumentException("Address outside CPU");
            session.setBreakpoint(request.address, request.operation == BreakpointDialog.Operation.SET).join();
            breakpointsChanged.run();
            sync();
            return true;
        } catch (Exception e) {
            logFailure(LOGGER, e);
            return false;
        }
    }

    /** Follows a listing selection made outside the panel. */
    public void followAddress(int at) {
        int row = table.getSelectedRow();
        if (row >= 0 && instructionModel.isFolded(table.convertRowIndexToModel(row)) && selectedRowAddress() == at) {
            selectedAddress = lastInstructionAddress = at;
            return;
        }
        if (at != selectedAddress) guard(() -> navigate(at));
    }

    public void navigate(int at) {
        inspectAddress(at, () -> {
            selectListingInstruction(at);
            showInstructions();
        });
    }

    private void selectListingInstruction(int at) {
        lastInstructionAddress = at;
        selectedAddress = at;
        instructionModel.showAddress(at);
        selectInstructionAddress();
    }

    private void selectInstructionAddress() {
        if (running || disposed) return;
        int row = instructionModel.rowForAddress(lastInstructionAddress);
        if (row >= 0) table.setRowSelectionInterval(table.convertRowIndexToView(row), table.convertRowIndexToView(row));
    }

    /** Selects the address, lets the views follow, then notifies listeners. */
    private void inspectAddress(int at, Runnable updateViews) {
        session.requirePaused();
        if (at < 0 || at >= session.cpu.getAddressSpaceSize())
            throw new IllegalArgumentException("Address outside memory");
        selectedAddress = at;
        updateViews.run();
        notifyAddressSelection();
    }

    private void notifyAddressSelection() {
        if (!disposed && !running) addressSelectionListener.accept(selectedAddress);
    }

    public void showSource(int at) {
        sourceAt.apply(at).ifPresent(sourceNavigator);
    }

    private List<MemoryAnnotations.Entry> annotationsCovering(int address) {
        if (address < 0 || session.cpu.getAddressSpaceSize() < 1 || address >= session.addressSpaceSize())
            return List.of();
        return AnnotationEditor.userAnnotations(session.annotationEngine.at(address));
    }

    private String annotationTooltip(int address) {
        String tooltip = annotationsCovering(address).stream()
                .map(entry -> entry.text.trim())
                .map(text -> text.isEmpty() ? "Annotation" : text)
                .collect(Collectors.joining(" | "));
        return tooltip.isEmpty() ? null : tooltip;
    }

    private Color annotationBackground(int address) {
        List<MemoryAnnotations.Entry> entries = annotationsCovering(address);
        if (entries.isEmpty()) return null;
        Color background = table.getBackground();
        for (MemoryAnnotations.Entry entry : entries) {
            int hue = Math.floorMod((entry.start * 31 + entry.end) * 0x9E3779B9, 360);
            Color lane = Color.getHSBColor(hue / 360f, .55f, .78f);
            background = new Color((lane.getRed() * 28 + background.getRed() * 227 + 127) / 255,
                    (lane.getGreen() * 28 + background.getGreen() * 227 + 127) / 255,
                    (lane.getBlue() * 28 + background.getBlue() * 227 + 127) / 255);
        }
        return background;
    }

    private String sourceLabelsAt(int address) {
        if (!sourceMappingsCurrent || address < 0 || session.sourceMappings().isEmpty()) return "";
        return session.annotationEngine.at(address).stream()
                .filter(entry -> entry.start == address)
                .filter(entry -> entry.kind.equals("label"))
                .map(entry -> entry.text.trim()).filter(label -> !label.isEmpty()).distinct()
                .collect(Collectors.joining(", "));
    }

}
