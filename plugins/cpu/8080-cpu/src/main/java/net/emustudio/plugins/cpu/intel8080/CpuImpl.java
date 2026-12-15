/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.intel8080;


import net.emustudio.emulib.plugin.cpu.CPUContext;

import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.Decoder;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.plugins.cpu.intel8080.api.Context8080;
import net.emustudio.plugins.cpu.intel8080.api.CpuClockControl;
import net.emustudio.plugins.cpu.intel8080.gui.StatusPanel;

import javax.swing.*;

@SuppressWarnings("unused")
public class CpuImpl extends AbstractCPU implements net.emustudio.emulib.plugin.debugger.Debugging {
    private final Context8080Impl context;
    private final InitializerFor8080 initializer;

    private EmulatorEngine engine;
    private StatusPanel statusPanel;
    private Decoder disassembler;

    public CpuImpl(long pluginID, ApplicationApi applicationApi, PluginSettings settings) {
        super(pluginID, applicationApi, settings);

        context = new Context8080Impl(settings.getInt("frequency_khz").orElse(Context8080Impl.DEFAULT_FREQUENCY_KHZ));
        applicationApi.getContextPool().register(pluginID, context, Context8080.class);
        applicationApi.getContextPool().register(pluginID, context, CPUContext.class);
        applicationApi.getContextPool().register(pluginID, (CpuClockControl) context::setCPUFrequency, CpuClockControl.class);
        initializer = new InitializerFor8080(
                pluginID, applicationApi.getContextPool(), context
        );
    }

    @Override
    public void initialize() throws PluginInitializationException {
        initializer.initialize();
        engine = initializer.getEngine();
        context.setCpu(engine);
        disassembler = initializer.getDecoder();
        context.addPassedCyclesListener(context.frequencyCalculator);
        if (applicationApi.getGUI() != null) {
            statusPanel = new StatusPanel(this, context, applicationApi.getGUI(), context);
        }
    }

    @Override
    protected void destroyInternal() {
        context.removePassedCyclesListener(context.frequencyCalculator);
        context.frequencyCalculator.stop();
        context.detachAllDevices();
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
    protected void resetInternal(int startPos) {
        engine.reset(startPos);
        context.frequencyCalculator.stop();
        context.logStartupPorts();
    }

    @Override
    protected RunState stepInternal() throws Exception {
        return engine.step();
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
    public Decoder getDecoder() {
        return disassembler;
    }

    @Override
    public int getAddressSpaceSize() {
        return 0x10000;
    }

    @Override
    protected boolean setInstructionLocationInternal(int position) {
        if (position < 0) {
            return false;
        }
        engine.PC = position & 0xFFFF;
        return true;
    }

    @Override
    protected Context8080Impl cpuContext() {
        return context;
    }
}
