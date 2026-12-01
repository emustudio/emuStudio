/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.settings.DebuggerConfig;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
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

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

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
    private final Set<Integer> breakpoints = new ConcurrentSkipListSet<>();
    private UserAnnotations annotations;
    private SourceAddressMap sourceMappings;
    private boolean sourceMappingsCleared;
    private int addressSpaceSize;
    // Memory notifications advance the revision before waiting for the session monitor.
    private final Object programLock = new Object();
    private final AtomicLong memoryRevision = new AtomicLong();
    // Source addresses survive execution and its data writes, but not explicit machine edits.
    private final AtomicLong memoryImageRevision = new AtomicLong();
    private final FlowAnalysis.Observations observedFlow = new FlowAnalysis.Observations();
    private long generation;
    private boolean closed;
    // Inspection eligibility follows host notifications; command scheduling remains outside this module.
    private boolean running;
    private boolean compiling;
    private boolean inObservationCallback;
    private int activeMutations;
    private OptionalInt pendingHit = OptionalInt.empty();
    public final InstructionRecording recording;
    private final WatchExpressions watches;
    private AutoCloseable observation;
    private Debugging.Capture captureAttached;
    private boolean skipBeforeStep, observationDirty;
    private boolean ignoreBreakpoints;
    private int stoppedAddress = -1;
    private final MemoryContext.MemoryListener memoryListener = new MemoryContext.MemoryListener() {
        @Override
        public void memoryContentChanged(int from, int to) {
            invalidateAnalysis();
        }

        @Override
        public void memorySizeChanged() {
            memoryImageRevision.incrementAndGet();
            invalidateAnalysis();
        }
    };

    /**
     * Machine provenance of a source capture; publication requires it to still match.
     */
    static final class SourceCaptureGuard {
        private final DebuggerSession session;
        private final int size;
        private final long generation, memoryRevision, annotationRevision;

        // Capture provenance while holding the owning session's monitor.
        private SourceCaptureGuard(DebuggerSession session) {
            this.session = session;
            size = session.addressSpaceSize;
            generation = session.generation;
            memoryRevision = session.memoryRevision();
            annotationRevision = session.annotationEngine.revision();
        }

        private boolean matches(DebuggerSession current) {
            return current == session && current.generation == generation
                    && current.cpu.getAddressSpaceSize() == size && current.memoryRevision() == memoryRevision
                    && current.annotationEngine.revision() == annotationRevision;
        }
    }

    public DebuggerSession(CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, Config settings) {
        this(cpu, cpuContext, memory, settings, new MemoryAnnotations());
    }

    public DebuggerSession(CPU cpu, CPUContext cpuContext, MemoryContext<?> memory, Config settings, MemoryAnnotations annotationEngine) {
        this.cpu = Objects.requireNonNull(cpu);
        this.cpuContext = Objects.requireNonNull(cpuContext);
        this.annotationEngine = Objects.requireNonNull(annotationEngine);
        this.debug = cpu instanceof Debugging ? (Debugging) cpu : null;
        watches = new WatchExpressions(debug);
        recording = new InstructionRecording(debug != null, cpu::getTitle, cpu::getAddressSpaceSize);
        this.memory = memory;
        if (this.memory != null || cpu.getAddressSpaceSize() > 0) addressSpaceSize();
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
            if (this.memory != null) this.memory.addMemoryListener(memoryListener);
            update(() -> {}).join();
        } catch (RuntimeException | Error failure) {
            if (this.memory != null) this.memory.removeMemoryListener(memoryListener);
            detachObservation();
            throw failure;
        }
    }

    public synchronized void record(int limit) {
        if (limit == 0) stopRecording();
        else startRecording(new InstructionRecording.Options(InstructionRecording.Mode.LAST, limit, null));
    }

    /** Inspection eligibility follows host notifications, even before the CPU context updates. */
    public synchronized boolean isRunning() {
        return running;
    }

    /**
     * CPU-visible cells; querying the layout never reads memory.
     */
    public synchronized int addressSpaceSize() {
        if (closed) throw new IllegalStateException("Debugger session closed");
        int size = cpu.getAddressSpaceSize();
        if (size < 1) throw new IllegalStateException("Memory unavailable");
        if (addressSpaceSize != size) {
            addressSpaceSize = size;
            memoryImageRevision.incrementAndGet();
            invalidateProgram();
            generation++;
        }
        return size;
    }

    public long memoryRevision() {
        return memoryRevision.get();
    }

    long memoryImageRevision() {
        return memoryImageRevision.get();
    }

    public long programRevision() {
        return memoryRevision.get() + annotationEngine.revision();
    }

    public synchronized int lastExecutedAddress() {
        return observedFlow.lastExecutedAddress();
    }

    /**
     * Address-ordered observed predecessors for the instruction listing.
     */
    public synchronized List<Integer> observedInstructionsBefore(int address, int count) {
        return observedFlow.instructionsBefore(address, count);
    }

    public synchronized int nextObservedInstruction(int address) {
        return observedFlow.nextInstruction(address);
    }

    /** Direct incoming and outgoing observations, ordered by source then target; does not change instruction selection. */
    public synchronized List<FlowAnalysis.Edge> observedEdges(int address) {
        return observedFlow.edgesAt(address);
    }

    /** Repeat candidates from all observations; does not change instruction selection. */
    public synchronized List<List<Integer>> observedInstructionRuns() {
        return observedFlow.instructionRuns();
    }

    public synchronized long observedFlowRevision() {
        return observedFlow.revision();
    }

    /**
     * Called only after a successful explicit CPU reset; annotations are retained.
     */
    public synchronized void cpuReset() {
        observedFlow.reset();
    }

    public synchronized void setSourceMappings(SourceAddressMap mappings) {
        requirePaused();
        if (mappings.session() != this && !(memory == null && mappings.session() == null))
            throw new IllegalStateException("Source mappings belong to another memory image");
        sourceMappings = mappings;
        sourceMappingsCleared = false;
    }

    public synchronized Optional<SourceAddressMap> sourceMappings() {
        return compiling ? Optional.empty() : Optional.ofNullable(sourceMappings);
    }

    /** Captures and installs the active mapping under the same provenance check. */
    private void captureSources(SourceCaptureGuard guard, Compiler compiler, SourceInputs inputs) {
        applySourceCapture(guard, () -> {
            try {
                setSourceMappings(SourceAddressMap.capture(compiler, memory, inputs,
                        memory == null ? null : this, annotationEngine));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    /**
     * Checks captured mappings for staleness; uncaptured compiler mappings remain directly accessible.
     */
    public synchronized Optional<SourceCodePosition> sourceAt(int address) {
        if (compiling) return Optional.empty();
        if (sourceMappings != null) {
            if (sourceMappings.session() != this) return Optional.empty();
            return sourceMappings.sourceAt(address).map(location -> location.position);
        }
        return annotatedSourceAt(address);
    }

    /** Source positions supplied by plugins before a compiled mapping has been captured. */
    public synchronized Optional<SourceCodePosition> annotatedSourceAt(int address) {
        if (compiling || sourceMappings != null || sourceMappingsCleared) return Optional.empty();
        return annotationEngine.at(address).stream().filter(entry -> entry.source != null).min(Comparator.comparingLong(entry -> entry.ownerId)).map(entry -> entry.source);
    }

    public synchronized void clearSourceMappings() {
        sourceMappings = null;
        sourceMappingsCleared = true;
    }

    /**
     * Host reports execution transitions and completed machine work.
     */
    public synchronized void executionChanged(CPU.RunState previous, CPU.RunState current) {
        boolean starting = previous != CPU.RunState.STATE_RUNNING && current == CPU.RunState.STATE_RUNNING;
        generation++;
        running = current == CPU.RunState.STATE_RUNNING;
        if (starting) {
            watches.clearChanges();
            pendingHit = OptionalInt.empty();
            if (sourceMappings == null) sourceMappingsCleared = true;
            invalidateProgram();
        }
        if (!running && observationDirty) updateProbe();
    }

    public synchronized void requirePaused() {
        if (closed) throw new IllegalStateException("Debugger session closed");
        if (running) throw new IllegalStateException("Pause CPU first");
    }

    synchronized SourceCaptureGuard captureSourceGuard() {
        requirePaused();
        if (activeMutations != 0) throw new IllegalStateException("Machine mutation prevents source capture");
        return new SourceCaptureGuard(this);
    }

    synchronized void applySourceCapture(SourceCaptureGuard guard, Runnable apply) {
        // An execution boundary or memory write after compilation makes the mappings stale.
        synchronized (programLock) {
            if (closed || running || activeMutations != 0 || !guard.matches(this))
                throw new IllegalStateException("Source mappings discarded: machine or metadata changed after compilation");
            apply.run();
        }
    }

    /**
     * Applies debugger settings immediately without pausing execution.
     */
    public CompletableFuture<Void> update(Runnable change) {
        try {
            applyUpdate(change);
            return CompletableFuture.completedFuture(null);
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    public synchronized void startRecording(InstructionRecording.Options options) {
        recording.start(options);
        updateProbe();
    }

    public synchronized void startPreparedRecording(InstructionRecording.Recording prepared) throws IOException {
        recording.startPrepared(prepared);
        updateProbe();
    }

    public synchronized void startRecording(Path path, InstructionRecording.AddressRange range) throws IOException {
        recording.start(path, range);
        updateProbe();
    }

    public synchronized void stopRecording() {
        recording.stop();
        updateProbe();
    }

    public synchronized void setRecordingPaused(boolean paused) {
        recording.setPaused(paused);
        updateProbe();
    }

    public synchronized void recordTo(Path path) throws IOException {
        try {
            recording.recordTo(path);
        } finally {
            updateProbe();
        }
    }

    public synchronized void stopRecordingFile() throws IOException {
        try {
            recording.stopFile();
        } finally {
            updateProbe();
        }
    }

    public synchronized void updateProbe() {
        // Keep the observer attached throughout guest effects; rebind only at an instruction boundary.
        if (running && !inObservationCallback) {
            observationDirty = true;
            return;
        }
        observationDirty = false;
        if (closed) return;
        Debugging.Capture capture = recording.requiresFullCapture() ? Debugging.Capture.FULL : Debugging.Capture.INSTRUCTION;
        if (debug == null) return;
        if (observation != null && capture != captureAttached) detachObservation();
        if (observation == null) {
            observation = debug.observe(this, capture);
            captureAttached = capture;
        }
    }

    public Map<String, ValueView> watchValues() {
        return watches.values();
    }

    public Map<String, String> watchErrors() {
        return watches.errors();
    }

    public CompletableFuture<Void> refreshWatches() {
        return update(() -> {
        });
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

    @Override
    public synchronized boolean canBatchInstructions() {
        return !closed && (ignoreBreakpoints || breakpoints.isEmpty()) && !recording.requiresFullCapture();
    }

    @Override
    public synchronized void afterBlock(ExecutedBlock block) {
        Objects.requireNonNull(block);
        inObservationCallback = true;
        try {
            // The block was authorized before its effects; changed settings apply at this boundary.
            observedFlow.executed(block);
            if (observationDirty) updateProbe();
        } finally {
            inObservationCallback = false;
        }
    }

    @Override
    public synchronized boolean beforeStep() {
        inObservationCallback = true;
        try {
            int address = cpuContext.getInstructionLocation();
            boolean stop = false;
            if (skipBeforeStep || stoppedAddress == address) skipBeforeStep = false;
            else stop = checkBreakpoints(address);
            stoppedAddress = -1;
            if (stop) stoppedAddress = address;
            if (observationDirty) updateProbe();
            return stop;
        } finally {
            inObservationCallback = false;
        }
    }

    @Override
    public synchronized boolean afterStep(boolean completed, Optional<DecodedInstruction> instruction, OptionalInt nextAddress, Optional<StepView> captured) {
        inObservationCallback = true;
        try {
            if (completed && instruction.isPresent()) {
                observedFlow.executed(instruction.get(), nextAddress);
            }
            recording.capture(completed, captured);
            if ((captureAttached == Debugging.Capture.FULL) != recording.requiresFullCapture()) observationDirty = true;
            if (observationDirty) updateProbe();
            return false;
        } finally {
            inObservationCallback = false;
        }
    }

    @Override
    public synchronized void failed(String message) {
        recording.fail(message);
        captureAttached = null;
        observationDirty = true;
    }

    public boolean isBreakpointSet(int address) {
        return breakpoints.contains(address);
    }

    /** Disables breakpoint checks for the rest of this session. */
    public synchronized void ignoreBreakpoints() {
        ignoreBreakpoints = true;
    }

    public CompletableFuture<Void> setBreakpoint(int address, boolean enabled) {
        if (address < 0 || address >= cpu.getAddressSpaceSize())
            throw new IllegalArgumentException("Address outside CPU");
        if (debug == null) throw new IllegalStateException("Breakpoints unavailable for this CPU");
        return update(() -> {
            if (enabled) breakpoints.add(address);
            else breakpoints.remove(address);
            config.setBreakpoints(breakpoints);
        });
    }

    public synchronized OptionalInt takeBreakpointHit() {
        if (closed || running) return OptionalInt.empty();
        OptionalInt hit = pendingHit;
        pendingHit = OptionalInt.empty();
        return hit;
    }

    @Override
    public void close() {
        // The machine owner stops execution before releasing debugger resources.
        synchronized (this) {
            if (closed) return;
            if (running || compiling || activeMutations != 0)
                throw new IllegalStateException("Machine work must finish before closing debugger resources");
            closed = true;
        }
        try {
            recording.close();
        } catch (IOException e) {
            LOGGER.error("Could not finish instruction recording", e);
        }
        if (memory != null) memory.removeMemoryListener(memoryListener);
        detachObservation();
        synchronized (this) {
            memoryImageRevision.incrementAndGet();
            invalidateProgram();
            pendingHit = OptionalInt.empty();
            generation++;
        }
    }

    /**
     * Invalidates analysis before and after a machine edit, even if the CPU emits no event.
     */
    public void runMutation(Runnable mutation) {
        memoryImageRevision.incrementAndGet();
        synchronized (this) {
            stoppedAddress = -1;
            watches.clearChanges();
        }
        try {
            runExecution(mutation);
        } finally {
            memoryImageRevision.incrementAndGet();
        }
    }

    /**
     * Manual steps skip a breakpoint at the current PC without changing subsequent breakpoint policy.
     */
    public void runStep(Runnable step) {
        synchronized (this) {
            skipBeforeStep = true;
        }
        try {
            runExecution(step);
        } finally {
            synchronized (this) {
                skipBeforeStep = false;
            }
        }
    }

    public void runExecution(Runnable execution) {
        try {
            runMachineOperation(execution, true);
        } finally {
            // A paused view must show the final machine value, even after a very short step.
            synchronized (this) {
                if (!closed) watches.refresh(config.getWatches());
            }
        }
    }

    /**
     * Collects compiler-read inputs and installs mappings after compilation and CPU reset succeed.
     */
    public void runCompilation(Runnable compilation, Compiler compiler) {
        long previousRevision;
        synchronized (this) {
            requirePaused();
            if (compiling) throw new IllegalStateException("Compilation already in progress");
            compiling = true;
            previousRevision = programRevision();
            stoppedAddress = -1;
            skipBeforeStep = false;
        }
        boolean completed = false;
        boolean installed = false;
        try {
            SourceInputs.Collector inputsRead = new SourceInputs.Collector();
            SourceCaptureGuard guard;
            if (compiler != null) compiler.addCompilerListener(inputsRead);
            try {
                boolean restoreNotifications = memory != null && !memory.areMemoryNotificationsEnabled();
                if (restoreNotifications) memory.setMemoryNotificationsEnabled(true);
                try {
                    guard = runMachineOperation(compilation, false);
                    completed = true;
                } finally {
                    if (restoreNotifications) memory.setMemoryNotificationsEnabled(false);
                }
            } finally {
                if (compiler != null) compiler.removeCompilerListener(inputsRead);
            }
            if (compiler != null) {
                try {
                    SourceInputs inputs = inputsRead.snapshot(compiler);
                    if (!inputs.files().isEmpty()) {
                        captureSources(guard, compiler, inputs);
                        installed = true;
                    }
                } catch (RuntimeException failure) {
                    LOGGER.debug("Source navigation unavailable", failure);
                }
            }
        } finally {
            synchronized (this) {
                // A completed source build needs its own inputs, even if it produced the same bytes and annotations.
                if (!installed && ((completed && compiler != null) || programRevision() != previousRevision)) {
                    clearSourceMappings();
                }
                compiling = false;
            }
        }
    }

    synchronized boolean isCurrentMemoryImage(int size, long revision) {
        return !closed && cpu.getAddressSpaceSize() == size && memoryImageRevision() == revision;
    }

    List<Integer> ordinaryBreakpoints() {
        return List.copyOf(breakpoints);
    }

    private SourceCaptureGuard runMachineOperation(Runnable mutation, boolean invalidateMemory) {
        Objects.requireNonNull(mutation);
        synchronized (this) {
            if (closed) throw new IllegalStateException("Debugger session closed");
            pendingHit = OptionalInt.empty();
            generation++;
            if (invalidateMemory) invalidateProgram();
            activeMutations++;
        }
        SourceCaptureGuard guard;
        try {
            mutation.run();
        } finally {
            synchronized (this) {
                activeMutations--;
                generation++;
                if (invalidateMemory) invalidateProgram();
                if (memory != null && !closed) addressSpaceSize();
                guard = invalidateMemory ? null : new SourceCaptureGuard(this);
            }
        }
        return guard;
    }

    private void invalidateAnalysis() {
        // Writers notify after changing cells. Advance the revision before waiting for a paused
        // analysis lease, so its publication cannot race a blocked memory-listener callback.
        invalidateProgram();
        synchronized (this) {
            if (sourceMappings == null) sourceMappingsCleared = true;
            generation++;
        }
    }

    private void invalidateProgram() {
        synchronized (programLock) {
            memoryRevision.incrementAndGet();
        }
    }

    private synchronized void applyUpdate(Runnable change) {
        if (closed) throw new IllegalStateException("Debugger session closed");
        try {
            change.run();
        } finally {
            // An I/O failure after editing settings must not leave hidden old runtime behavior.
            updateProbe();
            // Watches are evaluated only at execution boundaries, never while the CPU runs.
            List<String> expressions = config.getWatches();
            if (!running) watches.refresh(expressions);
            watches.retain(expressions);
        }
    }

    private void detachObservation() {
        AutoCloseable current = observation;
        observation = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception failure) {
                LOGGER.warn("Debugger detach failed: " + failure.getMessage(), failure);
            }
        }
    }

    private boolean checkBreakpoints(int address) {
        if (ignoreBreakpoints || !breakpoints.contains(address)) return false;
        pendingHit = OptionalInt.of(address);
        return true;
    }

}
