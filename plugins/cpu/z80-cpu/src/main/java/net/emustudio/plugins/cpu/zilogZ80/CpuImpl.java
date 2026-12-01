/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.zilogZ80;


import net.emustudio.emulib.plugin.cpu.CPUContext;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.zilogZ80.api.ContextZ80;
import net.emustudio.plugins.cpu.zilogZ80.gui.StatusPanel;

import javax.swing.*;

@PluginRoot(
        type = PLUGIN_TYPE.CPU,
        title = "Zilog Z80 CPU",
        description = "Emulates the Zilog Z80, the 8-bit processor used in the ZX Spectrum and Z80-based Altair configurations. "
                + "The debugger shows main and alternate registers, flags, and interrupt state. You can adjust the emulated clock speed and step through instructions.",
        documentationUrl = "https://www.emustudio.net/documentation/user/altair8800/z80-cpu"
)
@SuppressWarnings("unused")
public class CpuImpl extends AbstractCPU implements net.emustudio.emulib.plugin.debugger.Debugging {
    private final ContextZ80Impl context = new ContextZ80Impl();
    private final InitializerZ80 initializer;

    private StatusPanel statusPanel;
    private Decoder disassembler;
    private EmulatorEngine engine;

    public CpuImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);
        applicationApi.getContextPool().register(pluginID, context, Context8080.class);
        applicationApi.getContextPool().register(pluginID, context, CPUContext.class);
        applicationApi.getContextPool().register(pluginID, context, ContextZ80.class);
        context.setCPUFrequency(settings.getInt("frequency_khz").orElse(ContextZ80Impl.DEFAULT_FREQUENCY_KHZ));
        initializer = new InitializerZ80(
                pluginID, applicationApi.getContextPool(), context
        );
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
        initializer.initialize();
        disassembler = initializer.getDecoder();
        engine = initializer.getEngine();
        context.setEngine(engine);
        context.addPassedCyclesListener(context.frequencyCalculator);
        if (applicationApi.getGUI() != null) {
            statusPanel = new StatusPanel(
                    this, context, applicationApi.getGUI(), context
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
        context.clearDevices();
    }

    @Override
    protected ContextZ80Impl cpuContext() {
        return context;
    }
}
