/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import com.electronwill.nightconfig.core.Config;
import net.emustudio.emulib.application.annotations.MemoryAnnotations;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.ExpressionParser;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static net.emustudio.application.TestCpu.mockCpu;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Plugin-owned expression meanings exercised through the real host execution worker.
 */
public final class DebuggerTestMachine {
    public final CPU cpu;
    public final Debugging debug;
    public final MemoryContext<Byte> memory;
    public final Map<String, Object> values = new ConcurrentHashMap<>(Map.of("A", 0L));
    final List<MemoryContext.MemoryListener> memoryListeners = new ArrayList<>();
    final AtomicInteger detached = new AtomicInteger();
    final AtomicReference<Debugging.Capture> captureMode = new AtomicReference<>();
    private final AtomicReference<Debugging.Observer> observer = new AtomicReference<>();
    private final AtomicReference<CPU.RunState> result = new AtomicReference<>(CPU.RunState.STATE_RUNNING);
    public net.emustudio.application.emulation.EmulationController execution;
    private DebuggerSession session;
    private CountDownLatch entered;

    public DebuggerTestMachine(byte[][] banks, int commonBoundary) throws Exception {
        this(banks, commonBoundary, true);
    }

    @SuppressWarnings("unchecked")
    public DebuggerTestMachine(byte[][] banks, int commonBoundary, boolean debugging) throws Exception {
        cpu = debugging ? mockCpu(withSettings().extraInterfaces(Debugging.class)) : mockCpu();
        debug = debugging ? (Debugging) cpu : null;
        memory = mock(MemoryContext.class);
        when(cpu.getAddressSpaceSize()).thenReturn(banks[0].length);
        when(cpu.execute()).thenAnswer(call -> {
            entered.countDown();
            while (!Thread.currentThread().isInterrupted()) {
                Thread.onSpinWait();
            }
            return result.get();
        });
        when(cpu.step()).thenReturn(CPU.RunState.STATE_STOPPED_BREAK);
        if (debug != null) {
            when(debug.compile(anyString())).thenAnswer(call -> ExpressionParser.parse(
                    call.getArgument(0), this::variable, this::function));
            when(debug.observe(any(), any(Debugging.Capture.class))).thenAnswer(call -> {
                Debugging.Observer installed = call.getArgument(0);
                if (!observer.compareAndSet(null, installed))
                    throw new IllegalStateException("Observer already installed");
                captureMode.set(call.getArgument(1));
                return (AutoCloseable) () -> {
                    if (observer.compareAndSet(installed, null)) {
                        captureMode.set(null);
                        detached.incrementAndGet();
                    }
                };
            });
        }
        when(memory.getCellTypeClass()).thenReturn(Byte.class);
        when(memory.getSize()).thenReturn(banks[0].length);
        when(memory.read(anyInt())).thenAnswer(call -> banks[0][(int) call.getArgument(0)]);
        when(memory.peek(anyInt())).thenAnswer(call -> memory.read(call.getArgument(0)));
        doAnswer(call -> {
            memoryListeners.add(call.getArgument(0));
            return null;
        })
                .when(memory).addMemoryListener(any());
        doAnswer(call -> {
            memoryListeners.remove(call.getArgument(0));
            return null;
        })
                .when(memory).removeMemoryListener(any());
    }

    /**
     * Recording that captures now or captured last; prepared recordings stay pending until started.
     */
    public static InstructionRecording.Recording activeRecording(DebuggerSession session) {
        List<InstructionRecording.Recording> started = session.recording.recordings().stream()
                .filter(recording -> !recording.isPending()).collect(Collectors.toList());
        return started.isEmpty() ? null : started.get(started.size() - 1);
    }

    /**
     * In-memory events of the active recording; file recordings retain none in memory.
     */
    public static List<InstructionRecording.Event> recordedEvents(DebuggerSession session) {
        InstructionRecording.Recording active = activeRecording(session);
        if (active == null || active.isFile()) return List.of();
        List<InstructionRecording.Event> events = new ArrayList<>();
        try {
            for (long page = InstructionRecording.FIRST_PAGE; page >= 0; ) {
                InstructionRecording.Page next = session.recording.page(active, page);
                events.addAll(next.events);
                page = next.next;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return Collections.unmodifiableList(events);
    }

    private Supplier<Object> variable(String name) {
        String key = name.toUpperCase(Locale.ROOT);
        if (key.equals("PC") || key.equals("IP"))
            return () -> (long) net.emustudio.application.TestCpu.context(cpu).getInstructionLocation();
        if (!values.containsKey(key)) throw new IllegalArgumentException("Unknown name: " + name);
        return () -> values.get(key);
    }

    private Function<List<Object>, Object> function(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "reg":
                return args -> args.get(0) instanceof String
                        ? variable((String) args.get(0)).get() : args.get(0);
            case "mem":
                return args -> bytes(args, 1, false);
            case "mem16":
                return args -> bytes(args, 2, false);
            case "mem16be":
                return args -> bytes(args, 2, true);
            case "mem32":
                return args -> bytes(args, 4, false);
            case "mem32be":
                return args -> bytes(args, 4, true);
            default:
                throw new IllegalArgumentException("Unknown function: " + name);
        }
    }

    private long bytes(List<Object> arguments, int width, boolean bigEndian) {
        int at = Math.toIntExact(((Number) arguments.get(0)).longValue());
        if (at < 0 || at > memory.getSize() - width) throw new IllegalArgumentException("Outside byte memory");
        long value = 0;
        for (int i = 0; i < width; i++) value |= (memory.peek(at + i) & 255L) << (8 * (bigEndian ? width - i - 1 : i));
        return value;
    }

    void observedStep(DecodedInstruction instruction, OptionalInt nextAddress, boolean completed) {
        Debugging.Observer installed = observer.get();
        if (installed == null) throw new AssertionError("No runtime observer installed");
        if (instruction != null)
            when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(instruction.address());
        if (installed.beforeStep()) throw new AssertionError("Unexpected pre-execution stop");
        installed.afterStep(new Debugging.Step(
                completed, Optional.ofNullable(instruction), nextAddress, Optional.empty()));
    }

    boolean beforeStep(int address) {
        when(net.emustudio.application.TestCpu.context(cpu).getInstructionLocation()).thenReturn(address);
        return session.beforeStep();
    }

    public void state(CPU.RunState state) {
        if (state == CPU.RunState.STATE_RUNNING) {
            result.set(CPU.RunState.STATE_RUNNING);
            entered = new CountDownLatch(1);
            execution.start().join();
            try {
                if (!entered.await(2, TimeUnit.SECONDS)) throw new AssertionError("CPU did not enter execution");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        } else if (execution.getRunState() == CPU.RunState.STATE_RUNNING) {
            result.set(state);
            execution.pause().join();
        } else if (state == CPU.RunState.STATE_STOPPED_BREAK) {
            execution.step().join();
        }
        net.emustudio.application.TestCpu.publish(cpu, state);
    }

    public DebuggerSession session(Config settings) {
        return session(settings, true);
    }

    public DebuggerSession session(Config settings, boolean withMemory) {
        return session(settings, withMemory, null);
    }

    DebuggerSession session(Config settings, boolean withMemory, Compiler compiler) {
        session = new DebuggerSession(cpu, "Test CPU", net.emustudio.application.TestCpu.context(cpu), withMemory ? memory : null, settings, new MemoryAnnotations());
        execution = new net.emustudio.application.emulation.EmulationController(
                cpu, net.emustudio.application.TestCpu.context(cpu), null, List.of(), compiler);
        execution.attachDebugger(session);
        return session;
    }

    public void memoryChanged(int address) {
        List.copyOf(memoryListeners).forEach(listener -> listener.memoryContentChanged(address, address));
    }
}
