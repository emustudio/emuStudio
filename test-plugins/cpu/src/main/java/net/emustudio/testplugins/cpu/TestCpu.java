/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.testplugins.cpu;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.debugging.ValueType;
import net.emustudio.emulib.number.Numbers;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.AbstractCPUContext;
import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.plugin.cpu.InvalidInstructionException;
import net.emustudio.emulib.plugin.device.DeviceContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CPU with six instructions: {@code 00} halts it, {@code 01 nn} loads the register A, {@code 02 pp} reads a port to A,
 * {@code 03 pp} writes A to a port, {@code 04 nn} writes A to the memory at {@code nn} and {@code 05 nn} jumps to
 * {@code nn}.
 */
public class TestCpu extends AbstractCPU {
    private final Map<Integer, DeviceContext<Byte>> devices = new ConcurrentHashMap<>();
    private MemoryContext<Byte> memory;
    private volatile int pc;
    private volatile int a;

    public TestCpu(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginId, applicationApi, settings);
        applicationApi.getContextPool().register(TestCpuContext.class, new Context());
    }

    @Override
    @SuppressWarnings("unchecked")
    public void initialize() throws PluginInitializationException {
        memory = applicationApi.getContextPool().getOrThrow(MemoryContext.class);

        Debugging debugging = applicationApi.getDebugging();
        debugging.register(Symbol.value("a", "Register A", ValueType.number(8), () -> a));
        debugging.addDebugColumn("Length", "dec(len())");
        debugging.addStatusEntry("Registers", "PC", "pc");
        debugging.addStatusEntry("Registers", "A", "a");
        debugging.addStatusEntry("CPU", "State", "state");
        debugging.addStatusEntry("CPU", "Frequency", "freq");
    }

    @Override
    protected RunState stepInternal() {
        int opcode = memory.read(pc) & 0xFF;
        if (opcode == 0) {
            pc = (pc + 1) & 0xFFFF;
            addCycles(4);
            return RunState.STATE_STOPPED_NORMAL;
        }
        int operand = memory.read((pc + 1) & 0xFFFF) & 0xFF;
        switch (opcode) {
            case 1:
                a = operand;
                break;
            case 2:
                DeviceContext<Byte> input = devices.get(operand);
                a = (input != null && input.canRead()) ? input.read(operand) & 0xFF : 0xFF;
                reportInput("port", operand, a);
                break;
            case 3:
                DeviceContext<Byte> output = devices.get(operand);
                if (output != null && output.canWrite()) {
                    output.write(operand, (byte) a);
                }
                reportOutput("port", operand, a);
                break;
            case 4:
                memory.write(operand, (byte) a);
                break;
            case 5:
                pc = operand;
                addCycles(7);
                return RunState.STATE_RUNNING;
            default:
                return RunState.STATE_STOPPED_BAD_INSTR;
        }
        pc = (pc + 2) & 0xFFFF;
        addCycles(7);
        return RunState.STATE_RUNNING;
    }

    @Override
    protected void resetInternal(int address) {
        pc = address;
        a = 0;
    }

    @Override
    protected int getInstructionLocation() {
        return pc;
    }

    @Override
    protected void setInstructionLocationInternal(int address) {
        pc = address;
    }

    @Override
    public int getAddressSpaceSize() {
        return 0x10000;
    }

    @Override
    public void destroy() {
    }

    @Override
    public boolean isAutomationSupported() {
        return true;
    }

    private DecodedInstruction decode(int address) throws InvalidInstructionException {
        byte opcode = memory.peek(address);
        if (opcode == 0) {
            return new DecodedInstruction(address, 1, "halt", new byte[]{opcode});
        }
        if (opcode < 0 || opcode > 5) {
            throw new InvalidInstructionException("Unknown opcode " + Numbers.formatHex(opcode, 8));
        }
        byte operand = memory.peek((address + 1) & 0xFFFF);
        String[] formats = {"load a, %s", "in a, %s", "out a, %s", "store a, [%s]", "jump %s"};
        String text = String.format(formats[opcode - 1], Numbers.formatHex(operand, 8));
        return new DecodedInstruction(address, 2, text, new byte[]{opcode, operand});
    }

    private final class Context extends AbstractCPUContext implements TestCpuContext {
        Context() {
            super(TestCpu.this);
        }

        @Override
        public Decoder getDecoder() {
            return TestCpu.this::decode;
        }

        @Override
        public void attachDevice(int port, DeviceContext<Byte> device) {
            if (devices.putIfAbsent(port, device) != null) {
                throw new IllegalArgumentException("Port " + Numbers.formatHex(port, 8) + " is already used");
            }
        }
    }
}
