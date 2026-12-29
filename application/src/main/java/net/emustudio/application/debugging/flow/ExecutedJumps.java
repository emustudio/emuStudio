/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.flow;

import net.emustudio.application.emulation.StepObservers;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

/**
 * Remembers where the CPU jumped. It works with any CPU, because it compares the address after an instruction with the
 * end of the instruction.
 * <p>
 * An observed CPU can be hundreds of times slower, so only a limited number of instructions is observed after each call of
 * {@link #observe()}. Single steps are thus always observed, and a running CPU is sampled.
 * <p>
 * A jump is forgotten when the instruction which jumped is not in the memory any more.
 */
@ThreadSafe
public final class ExecutedJumps implements StepObserver {
    static final int OBSERVED_INSTRUCTIONS = 20_000;

    private final StepObservers observers;
    private final Decoder decoder;
    private final IntSupplier addressSpaceSize;
    private final Map<Integer, Executed> executed = new ConcurrentHashMap<>();
    private final AtomicInteger remaining = new AtomicInteger();
    @GuardedBy("this")
    private boolean observing;

    // Only the emulation thread uses these
    private int address;
    private boolean interrupted;

    public ExecutedJumps(StepObservers observers, Decoder decoder, IntSupplier addressSpaceSize) {
        this.observers = Objects.requireNonNull(observers);
        this.decoder = Objects.requireNonNull(decoder);
        this.addressSpaceSize = Objects.requireNonNull(addressSpaceSize);
    }

    /**
     * Observes a limited number of further instructions.
     */
    public synchronized void observe() {
        remaining.set(OBSERVED_INSTRUCTIONS);
        if (!observing) {
            observing = true;
            observers.add(this);
        }
    }

    private synchronized void endObserving() {
        if (observing && remaining.get() <= 0) {
            observing = false;
            observers.remove(this);
        }
    }

    /**
     * Forgets jumps of instructions in a range of the memory.
     *
     * @param from first address
     * @param to   last address
     */
    public void forget(int from, int to) {
        if ((long) to - from < executed.size()) {
            for (int i = from; i <= to; i++) {
                executed.remove(i);
            }
        } else {
            executed.keySet().removeIf(source -> source >= from && source <= to);
        }
    }

    /**
     * @param addresses tells whether an address is among the wanted ones
     * @return jumps which start or end at some of the addresses, in no particular order
     */
    public List<Jump> getJumps(IntPredicate addresses) {
        List<Jump> jumps = new ArrayList<>();
        executed.forEach((source, instruction) -> {
            boolean fromHere = addresses.test(source);
            int[] targets = IntStream.of(instruction.targets)
                    .filter(target -> fromHere || addresses.test(target))
                    .toArray();
            if (targets.length == 0) {
                return;
            }
            if (instruction.isSame(decode(source))) {
                for (int target : targets) {
                    jumps.add(new Jump(source, target));
                }
            } else {
                executed.remove(source, instruction);
            }
        });
        return jumps;
    }

    @Override
    public void beforeStep(int address) {
        this.address = address;
        interrupted = false;
    }

    @Override
    public void read(int address, Object value) {
    }

    @Override
    public void input(String source, int address, Object value) {
    }

    @Override
    public void output(String source, int address, Object value) {
    }

    @Override
    public void interrupt(String description) {
        interrupted = true;
    }

    @Override
    public void afterStep(int nextAddress, long cycles, CPU.RunState state) {
        if (!interrupted && state == CPU.RunState.STATE_RUNNING) {
            add(address, nextAddress);
        }
        if (remaining.decrementAndGet() <= 0) {
            endObserving();
        }
    }

    private void add(int source, int next) {
        Executed known = executed.get(source);
        if (known != null && known.isFollowedBy(next)) {
            return;
        }
        DecodedInstruction instruction = decode(source);
        if (instruction == null) {
            return;
        }
        if (known == null || !known.isSame(instruction)) {
            int end = source + instruction.getLength();
            int size = addressSpaceSize.getAsInt();
            known = new Executed(instruction, end == size ? 0 : end, new int[0]);
        }
        executed.put(source, known.isFollowedBy(next) ? known : known.withTarget(next));
    }

    /**
     * @return the instruction, or null if there is none
     */
    private DecodedInstruction decode(int address) {
        try {
            return decoder.decode(address);
        } catch (InvalidInstructionException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    @Immutable
    private static final class Executed {
        private final DecodedInstruction instruction;
        private final int end;
        private final int[] targets;

        Executed(DecodedInstruction instruction, int end, int[] targets) {
            this.instruction = instruction;
            this.end = end;
            this.targets = targets;
        }

        boolean isFollowedBy(int next) {
            if (next == end) {
                return true;
            }
            for (int target : targets) {
                if (target == next) {
                    return true;
                }
            }
            return false;
        }

        // The text matters too, because not all CPUs have instructions in bytes
        boolean isSame(DecodedInstruction other) {
            return other != null && instruction.getLength() == other.getLength()
                    && instruction.getText().equals(other.getText())
                    && Arrays.equals(instruction.getOpcode(), other.getOpcode());
        }

        Executed withTarget(int target) {
            int[] more = Arrays.copyOf(targets, targets.length + 1);
            more[targets.length] = target;
            return new Executed(instruction, end, more);
        }
    }
}
