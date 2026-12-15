/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;


import net.emustudio.emulib.plugin.cpu.CPUContext;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.ContextNotFoundException;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.CpuClockControl;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.cpu.zilogZ80.api.OpcodeMemory;
import net.emustudio.plugins.cpu.zilogZ80.gui.DecoderImpl;
import net.emustudio.plugins.cpu.zilogZ80.gui.StatusPanel;

import javax.swing.*;

@SuppressWarnings("unused")
public class CpuImpl extends AbstractCPU implements net.emustudio.emulib.plugin.debugger.Debugging {
    private final ContextZ80Impl context;

    private StatusPanel statusPanel;
    private Decoder disassembler;
    private EmulatorEngine engine;

    public CpuImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        context = new ContextZ80Impl(settings.getInt("frequency_khz").orElse(ContextZ80Impl.DEFAULT_FREQUENCY_KHZ));
        applicationApi.getContextPool().register(pluginID, context, Context8080.class);
        applicationApi.getContextPool().register(pluginID, context, CPUContext.class);
        applicationApi.getContextPool().register(pluginID, context, ContextZ80.class);
        applicationApi.getContextPool().register(pluginID, (CpuClockControl) context::setCPUFrequency, CpuClockControl.class);
    }

    @Override
    public int getAddressSpaceSize() {
        return 0x10000;
    }

    @Override
    protected boolean setInstructionLocationInternal(int location) {
        if (location < 0) {
            return false;
        }
        engine.PC = location & 0xFFFF;
        return true;
    }

    @Override
    public void initialize() throws PluginInitializationException {
        var pool = applicationApi.getContextPool();
        MemoryContext<Byte> memory = pool.getMemory(pluginID, Byte.class);
        OpcodeMemory opcodeMemory;
        try {
            OpcodeMemory connected = pool.get(pluginID, OpcodeMemory.class);
            opcodeMemory = connected == memory ? connected : null;
        } catch (ContextNotFoundException absent) {
            // Ordinary memory also supplies opcodes.
            opcodeMemory = null;
        }
        disassembler = new DecoderImpl(MachineDebugging.inspectionMemory(memory));
        engine = new EmulatorEngine(memory, context, opcodeMemory);
        context.setEngine(engine);
        context.addPassedCyclesListener(context.frequencyCalculator);
        if (applicationApi.getGUI() != null) {
            statusPanel = new StatusPanel(
                    this, context, context::setCPUFrequency, applicationApi.getGUI()
            );
        }
    }

    @Override
    public Expression compile(String source) { return engine.debugger.compile(source); }

    @Override
    public String getExpressionsHelp() { return engine.debugger.getExpressionsHelp(); }

    @Override
    public AutoCloseable observe(Observer observer, Capture capture) { return engine.debugger.observe(observer, capture); }

    public EmulatorEngine getEngine() {
        return engine;
    }

    @Override
    public JPanel getStatusPanel() {
        return statusPanel;
    }

    @Override
    protected RunState executeInternal() {
        try {
            context.frequencyCalculator.start();
            return engine.run();
        } finally {
            context.frequencyCalculator.stop();
        }
    }

    @Override
    protected void resetInternal(int startPos) {
        context.frequencyCalculator.stop();
        engine.reset(startPos);
        context.logStartupPorts();
    }

    @Override
    protected RunState stepInternal() throws Exception {
        return engine.step();
    }

    @Override
    public Decoder getDecoder() {
        return disassembler;
    }

    @Override
    protected void destroyInternal() {
        context.removePassedCyclesListener(context.frequencyCalculator);
        context.frequencyCalculator.stop();
        context.detachAllDevices();
    }

    @Override
    protected ContextZ80Impl cpuContext() {
        return context;
    }
}
