/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * Services of emuStudio for one plugin.
 */
@Immutable
public class ApplicationApiImpl implements ApplicationApi {
    private final RunMode runMode;
    private final ContextPool contextPool;
    private final MachineControl machineControl;
    private final Annotations annotations;
    private final Debugging debugging;
    private final Dialogs dialogs;
    private final GUI gui;
    private final Console console;

    /**
     * @param annotations annotations as the plugin sees them
     * @param debugging   debugging of the computer, shared by all plugins
     * @param gui         windows of the plugins, shared by all plugins
     * @param console     console of the plugin; required in automation, ignored otherwise
     */
    public ApplicationApiImpl(RunMode runMode, ContextPool contextPool, MachineControl machineControl,
                              Annotations annotations, Debugging debugging, Dialogs dialogs, GUI gui,
                              Console console) {
        this.runMode = Objects.requireNonNull(runMode);
        this.contextPool = Objects.requireNonNull(contextPool);
        this.machineControl = Objects.requireNonNull(machineControl);
        this.annotations = Objects.requireNonNull(annotations);
        this.debugging = Objects.requireNonNull(debugging);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.gui = Objects.requireNonNull(gui);
        this.console = runMode.isAutomation() ? Objects.requireNonNull(console) : null;
    }

    @Override
    public RunMode getRunMode() {
        return runMode;
    }

    @Override
    public ContextPool getContextPool() {
        return contextPool;
    }

    @Override
    public MachineControl getMachineControl() {
        return machineControl;
    }

    @Override
    public Annotations getAnnotations() {
        return annotations;
    }

    @Override
    public Console getConsole() {
        if (!runMode.isAutomation()) {
            throw new IllegalStateException("Console is available only in automation");
        }
        return console;
    }

    @Override
    public Debugging getDebugging() {
        return debugging;
    }

    @Override
    public GUI getGUI() {
        return gui;
    }

    @Override
    public Dialogs getDialogs() {
        return dialogs;
    }
}
