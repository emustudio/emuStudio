/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.Debugging;
import net.emustudio.emulib.plugin.debugger.DebuggingSupport;
import net.emustudio.emulib.plugin.debugger.StepView;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Consumer;

/**
 * Records steps the way CPU plugins do, through {@link DebuggingSupport}. Fields change from their before value to
 * their after value during each step.
 */
public final class TestSteps {
    private final DebuggingSupport support;
    private final List<Consumer<DebuggingSupport>> accesses = new ArrayList<>();
    private boolean after;

    public TestSteps(String machine, StepView.AccessFormat format) {
        support = new DebuggingSupport(machine, format, null);
    }

    public TestSteps(String machine, List<String> tapes) {
        support = new DebuggingSupport(machine, tapes, null);
    }

    /** A located step without fields or accesses. */
    public static StepView step(String summary, int address) {
        return new TestSteps("test", StepView.AccessFormat.BYTE).build(summary, "", OptionalInt.of(address));
    }

    public TestSteps field(String name, long before, long after) {
        support.register(name, 8, () -> this.after ? after : before);
        return this;
    }

    public TestSteps symbol(String name, Object before, Object after) {
        support.inspect(name, () -> this.after ? after : before);
        return this;
    }

    public TestSteps access(int address, int value, boolean write) {
        accesses.add(support -> support.access(address, value, write));
        return this;
    }

    public TestSteps tape(String tape, int address, Object before, Object after, boolean write) {
        accesses.add(support -> support.tapeAccess(tape, address, before, after, write));
        return this;
    }

    /**
     * Records one step. A step without a location is described like an interrupt.
     *
     * @throws IllegalArgumentException if the step cannot be recorded
     */
    public StepView build(String summary, String encoding, OptionalInt location) {
        StepView[] view = new StepView[1];
        String[] failure = new String[1];
        Debugging.Observer observer = new Debugging.Observer() {
            @Override public boolean beforeStep() { return false; }
            @Override public void failed(String message) { failure[0] = message; }

            @Override
            public boolean afterStep(Debugging.Step step) {
                view[0] = step.capture().orElse(null);
                return false;
            }
        };
        try (AutoCloseable ignored = support.observe(observer, Debugging.Capture.FULL)) {
            after = false;
            support.begin(location.orElse(0));
            after = true;
            accesses.forEach(access -> access.accept(support));
            if (location.isPresent()) support.describe(DecodedInstruction.of(0, 1, summary, encoding));
            else support.describeInterrupt(summary, encoding);
            support.end(true, location.orElse(0) + 1);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            after = false;
        }
        if (view[0] == null) throw new IllegalArgumentException(failure[0]);
        return view[0];
    }
}
