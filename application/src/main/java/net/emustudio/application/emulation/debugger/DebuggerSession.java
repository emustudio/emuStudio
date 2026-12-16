/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.ExecutedBlock;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.debugger.ValueView;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Host debugging policy; plugins interpret machine state at the execution seam.
 */
public final class DebuggerSession implements AutoCloseable, Debugging.Observer {
    private static final Logger LOGGER = LoggerFactory.getLogger(DebuggerSession.class);

    public final CPU cpu;
    public final CPUContext cpuContext;
    public final Debugging debug;
    public final MemoryContext<?> memory;
    public final MemoryAnnotations annotationEngine;
    public final DebuggerConfig config;
    public final InstructionRecording recording;
    public final FlowAnalysis.Observations flow = new FlowAnalysis.Observations();
    private final WatchExpressions watches;
    private final Set<Integer> breakpoints = new ConcurrentSkipListSet<>();
    // Advances on every memory write and execution boundary.
    private final AtomicLong memoryRevision = new AtomicLong();
    // Source addresses survive execution and its data writes, but not explicit machine edits.
    private final AtomicLong memoryImageRevision = new AtomicLong();
    private int addressSpaceSize;
    private boolean closed, running, ignoreBreakpoints, skipBeforeStep;
    private int machineWork;
    private int stoppedAddress = -1;
    private OptionalInt pendingHit = OptionalInt.empty();
    private UserAnnotations annotations;
    private SourceAddressMap sourceMappings;
    // Plugin source annotations describe the initial memory image only.
    private volatile boolean pluginSourcesStale;
    private volatile boolean sourceSteppingUnavailable;
    private Set<Long> loadedAnnotationOwners = Set.of();
    private AutoCloseable observation;
    private Debugging.Capture captureAttached;
    private boolean observationDirty;
    private final MemoryContext.MemoryListener memoryListener = new MemoryContext.MemoryListener() {
        @Override
        public void memoryContentChanged(int from, int to) {
            memoryChanged();
        }

        @Override
        public void memorySizeChanged() {
            memoryImageRevision.incrementAndGet();
            memoryChanged();
        }
    };

    public DebuggerSession(CPU cpu, String cpuTitle, CPUContext cpuContext, MemoryContext<?> memory, Config settings) {
        this(cpu, cpuTitle, cpuContext, memory, settings, new MemoryAnnotations());
    }

    public DebuggerSession(CPU cpu, String cpuTitle, CPUContext cpuContext, MemoryContext<?> memory, Config settings,
                           MemoryAnnotations annotationEngine) {
        this.cpu = Objects.requireNonNull(cpu);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.annotationEngine = Objects.requireNonNull(annotationEngine);
        this.debug = cpu instanceof Debugging ? (Debugging) cpu : null;
        this.memory = memory;
        watches = new WatchExpressions(debug);
        recording = new InstructionRecording(debug != null, () -> cpuTitle, cpu::getAddressSpaceSize);
        if (memory != null || cpu.getAddressSpaceSize() > 0) addressSpaceSize();
        config = new DebuggerConfig(settings == null ? Config.inMemory() : settings);
        int size = cpu.getAddressSpaceSize();
        int skipped = 0;
        for (int address : config.getBreakpoints()) {
            if (address >= 0 && address < size) breakpoints.add(address);
            else skipped++;
        }
        if (size > 0) {
            List<UserAnnotations.Entry> saved = config.getAnnotations();
            if (!saved.isEmpty()) skipped += annotations().merge(saved);
        }
        if (skipped > 0) LOGGER.warn("Skipped {} invalid debugger setting(s) in computer configuration.", skipped);
        try {
            if (memory != null) memory.addMemoryListener(memoryListener);
            update(() -> {});
        } catch (RuntimeException | Error failure) {
            if (memory != null) memory.removeMemoryListener(memoryListener);
            detachObservation();
            throw failure;
        }
    }

    /** Inspection eligibility follows host notifications, even before the CPU context updates. */
    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized void requirePaused() {
        if (closed) throw new IllegalStateException("Debugger session closed");
        if (running) throw new IllegalStateException("Pause CPU first");
    }

    /** CPU-visible cells; querying the layout never reads memory. */
    public synchronized int addressSpaceSize() {
        if (closed) throw new IllegalStateException("Debugger session closed");
        int size = cpu.getAddressSpaceSize();
        if (size < 1) throw new IllegalStateException("Memory unavailable");
        if (addressSpaceSize != size) {
            addressSpaceSize = size;
            memoryImageRevision.incrementAndGet();
            memoryRevision.incrementAndGet();
        }
        return size;
    }

    public long memoryRevision() {
        return memoryRevision.get();
    }

    long memoryImageRevision() {
        return memoryImageRevision.get();
    }

    synchronized boolean isCurrentMemoryImage(int size, long revision) {
        return !closed && cpu.getAddressSpaceSize() == size && memoryImageRevision() == revision;
    }

    public long programRevision() {
        return memoryRevision.get() + annotationEngine.revision();
    }


    /** Host reports execution transitions and completed machine work. */
    public synchronized void executionChanged(CPU.RunState previous, CPU.RunState current) {
        boolean starting = previous != CPU.RunState.STATE_RUNNING && current == CPU.RunState.STATE_RUNNING;
        running = current == CPU.RunState.STATE_RUNNING;
        if (starting) {
            watches.clearChanges();
            pendingHit = OptionalInt.empty();
            pluginSourcesStale = true;
            memoryRevision.incrementAndGet();
        }
        if (!running && observationDirty) attachObservation();
    }

    /** Runs a machine edit; source addresses captured before it become stale. */
    public <T> T editMachine(Callable<T> edit) throws Exception {
        synchronized (this) {
            beginMachineWork(false);
            memoryImageRevision.incrementAndGet();
            stoppedAddress = -1;
            watches.clearChanges();
        }
        try {
            return edit.call();
        } finally {
            endMachineWork();
        }
    }

    /** Runs CPU work; a single step skips the breakpoint at the current PC. */
    public <T> T execute(Callable<T> cpuWork, boolean singleStep) throws Exception {
        beginMachineWork(singleStep);
        try {
            return cpuWork.call();
        } finally {
            endMachineWork();
        }
    }

    /** Installs source mappings after the loaded program becomes the active memory image. */
    public void installCompiledProgram(Compiler compiler, CompiledProgram<?> program) {
        clearSourceMappings();
        replaceCompiledAnnotations(program.getSourceMappings());
        sourceSteppingUnavailable = false;
        if (program.getSourceTexts().isEmpty()) return;
        try {
            requirePaused();
            SourceAddressMap mappings = SourceAddressMap.capture(compiler, program.getSourceTexts(), memory,
                    memory == null ? null : this, annotationEngine);
            synchronized (this) {
                requirePaused();
                sourceMappings = mappings;
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.debug("Source navigation unavailable", failure);
            sourceSteppingUnavailable = true;
        }
    }

    /** True when the last loaded program has sources, but their mappings could not be captured. */
    public boolean isSourceSteppingUnavailable() {
        return sourceSteppingUnavailable;
    }


    public synchronized Optional<SourceAddressMap> sourceMappings() {
        return Optional.ofNullable(sourceMappings);
    }

    /** Captured mappings take precedence over plugin source annotations. */
    public synchronized Optional<SourceCodePosition> sourceAt(int address) {
        if (sourceMappings == null) return annotatedSourceAt(address);
        if (sourceMappings.session() != this) return Optional.empty();
        return sourceMappings.sourceAt(address).map(location -> location.position);
    }

    /** Source positions supplied by plugins before a compiled mapping has been captured. */
    public synchronized Optional<SourceCodePosition> annotatedSourceAt(int address) {
        if (sourceMappings != null || pluginSourcesStale) return Optional.empty();
        return annotationEngine.at(address).stream().filter(entry -> entry.source != null)
                .min(Comparator.comparingLong(entry -> entry.ownerId)).map(entry -> entry.source);
    }

    public synchronized void clearSourceMappings() {
        sourceMappings = null;
        pluginSourcesStale = true;
    }


    /** Applies debugger settings immediately without pausing execution. */
    public synchronized void update(Runnable change) {
        if (closed) throw new IllegalStateException("Debugger session closed");
        try {
            change.run();
        } finally {
            // An I/O failure after editing settings must not leave hidden old runtime behavior.
            updateObservation();
            // Watches are evaluated only at execution boundaries, never while the CPU runs.
            List<String> expressions = config.getWatches();
            if (!running) watches.refresh(expressions);
            watches.retain(expressions);
        }
    }

    public Map<String, ValueView> watchValues() {
        return watches.values();
    }

    public Map<String, String> watchErrors() {
        return watches.errors();
    }

    public synchronized void editWatches(Consumer<List<String>> edit) {
        List<String> expressions = new ArrayList<>(config.getWatches());
        edit.accept(expressions);
        config.setWatches(expressions);
    }

    public synchronized UserAnnotations annotations() {
        int size = cpu.getAddressSpaceSize();
        if (size < 1) throw new IllegalStateException("Memory unavailable");
        if (annotations == null || annotations.addressSpaceSize() != size)
            annotations = new UserAnnotations(size, annotationEngine);
        return annotations;
    }

    public synchronized void editAnnotations(Consumer<UserAnnotations> edit) {
        UserAnnotations current = annotations();
        edit.accept(current);
        config.setAnnotations(current.entries());
    }

    public synchronized int importAnnotations(Path source) throws IOException {
        return config.importAnnotations(source, annotations());
    }

    public void exportAnnotations(Path target) throws IOException {
        DebuggerConfig.exportAnnotations(target, annotations().entries());
    }


    public boolean isBreakpointSet(int address) {
        return breakpoints.contains(address);
    }

    public void setBreakpoint(int address, boolean enabled) {
        if (address < 0 || address >= cpu.getAddressSpaceSize())
            throw new IllegalArgumentException("Address outside CPU");
        if (debug == null) throw new IllegalStateException("Breakpoints unavailable for this CPU");
        update(() -> {
            if (enabled) breakpoints.add(address);
            else breakpoints.remove(address);
            config.setBreakpoints(breakpoints);
        });
    }

    /** Disables breakpoint checks for the rest of this session. */
    public synchronized void ignoreBreakpoints() {
        ignoreBreakpoints = true;
    }

    public synchronized OptionalInt takeBreakpointHit() {
        if (closed || running) return OptionalInt.empty();
        OptionalInt hit = pendingHit;
        pendingHit = OptionalInt.empty();
        return hit;
    }


    public synchronized void record(int limit) {
        if (limit == 0) stopRecording();
        else startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, limit, null));
    }

    public synchronized void startRecording(InstructionRecording.Options options) {
        recording.start(options);
        updateObservation();
    }

    public synchronized void startPreparedRecording(InstructionRecording.Recording prepared) throws IOException {
        recording.startPrepared(prepared);
        updateObservation();
    }

    public synchronized void stopRecording() {
        recording.stop();
        updateObservation();
    }

    public synchronized void setRecordingPaused(boolean paused) {
        recording.setPaused(paused);
        updateObservation();
    }


    @Override
    public synchronized boolean canBatchInstructions() {
        return !closed && (ignoreBreakpoints || breakpoints.isEmpty()) && !recording.requiresFullCapture();
    }

    @Override
    public synchronized void afterBlock(ExecutedBlock block) {
        // The block was authorized before its effects; changed settings apply at this boundary.
        flow.executed(Objects.requireNonNull(block));
        if (observationDirty) attachObservation();
    }

    @Override
    public synchronized boolean beforeStep() {
        int address = cpuContext.getInstructionLocation();
        // Manual steps and resuming from the breakpoint just hit run the instruction.
        boolean skip = skipBeforeStep || stoppedAddress == address;
        skipBeforeStep = false;
        boolean stop = !skip && !ignoreBreakpoints && breakpoints.contains(address);
        stoppedAddress = stop ? address : -1;
        if (stop) pendingHit = OptionalInt.of(address);
        if (observationDirty) attachObservation();
        return stop;
    }

    @Override
    public synchronized boolean afterStep(boolean completed, Optional<DecodedInstruction> instruction,
                                          OptionalInt nextAddress, Optional<StepView> captured) {
        if (completed) instruction.ifPresent(executed -> flow.executed(executed, nextAddress));
        recording.capture(completed, captured);
        if (observationDirty || (captureAttached == Debugging.Capture.FULL) != recording.requiresFullCapture())
            attachObservation();
        return false;
    }

    @Override
    public synchronized void failed(String message) {
        recording.fail(message);
        captureAttached = null;
        observationDirty = true;
    }

    @Override
    public void close() {
        // EmulationController stops execution before releasing debugger resources.
        synchronized (this) {
            if (closed) return;
            if (running || machineWork != 0)
                throw new IllegalStateException("Machine work must finish before closing debugger resources");
            closed = true;
            memoryImageRevision.incrementAndGet();
            memoryRevision.incrementAndGet();
        }
        recording.close();
        if (memory != null) memory.removeMemoryListener(memoryListener);
        detachObservation();
    }

    private synchronized void beginMachineWork(boolean singleStep) {
        if (closed) throw new IllegalStateException("Debugger session closed");
        machineWork++;
        if (singleStep) skipBeforeStep = true;
        pendingHit = OptionalInt.empty();
        memoryRevision.incrementAndGet();
    }

    private synchronized void endMachineWork() {
        if (--machineWork == 0) skipBeforeStep = false;
        memoryRevision.incrementAndGet();
        if (closed) return;
        // A paused view must show the final machine value, even after a very short step.
        watches.refresh(config.getWatches());
        if (memory != null) addressSpaceSize();
    }

    private void memoryChanged() {
        memoryRevision.incrementAndGet();
        pluginSourcesStale = true;
    }

    private void replaceCompiledAnnotations(List<MemoryAnnotations.Entry> mappings) {
        Map<Long, List<MemoryAnnotations.Entry>> owners = new LinkedHashMap<>();
        for (Long owner : loadedAnnotationOwners) owners.put(owner, new ArrayList<>());
        for (MemoryAnnotations.Entry entry : mappings)
            owners.computeIfAbsent(entry.ownerId, key -> new ArrayList<>()).add(entry);
        owners.forEach(annotationEngine::replaceOwner);
        loadedAnnotationOwners = mappings.stream().map(entry -> entry.ownerId).collect(Collectors.toSet());
    }

    /** Rebinding waits for an instruction boundary while the CPU runs. */
    private void updateObservation() {
        if (running) observationDirty = true;
        else attachObservation();
    }

    private void attachObservation() {
        observationDirty = false;
        if (closed || debug == null) return;
        Debugging.Capture capture = recording.requiresFullCapture() ? Debugging.Capture.FULL : Debugging.Capture.INSTRUCTION;
        if (observation != null && capture != captureAttached) detachObservation();
        if (observation == null) {
            observation = debug.observe(this, capture);
            captureAttached = capture;
        }
    }

    private void detachObservation() {
        AutoCloseable current = observation;
        observation = null;
        if (current == null) return;
        try {
            current.close();
        } catch (Exception failure) {
            LOGGER.warn("Debugger detach failed: " + failure.getMessage(), failure);
        }
    }
}
