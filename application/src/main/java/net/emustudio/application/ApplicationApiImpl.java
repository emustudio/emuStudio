/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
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
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.Immutable;

import java.util.Objects;

/**
 * Services of emuStudio for one plugin.
 * <p>
 * Plugin windows are not implemented yet.
 */
@Immutable
public class ApplicationApiImpl implements ApplicationApi {
    private final RunMode runMode;
    private final ContextPool contextPool;
    private final MachineControl machineControl;
    private final Annotations annotations;
    private final Debugging debugging;
    private final Dialogs dialogs;
    private final Console console;

    /**
     * @param annotations annotations as the plugin sees them
     * @param debugging   debugging of the computer, shared by all plugins
     * @param console     console of the plugin; required in automation, ignored otherwise
     */
    public ApplicationApiImpl(RunMode runMode, ContextPool contextPool, MachineControl machineControl,
                              Annotations annotations, Debugging debugging, Dialogs dialogs, Console console) {
        this.runMode = Objects.requireNonNull(runMode);
        this.contextPool = Objects.requireNonNull(contextPool);
        this.machineControl = Objects.requireNonNull(machineControl);
        this.annotations = Objects.requireNonNull(annotations);
        this.debugging = Objects.requireNonNull(debugging);
        this.dialogs = Objects.requireNonNull(dialogs);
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
        return NoGUI.INSTANCE;
    }

    @Override
    public Dialogs getDialogs() {
        return dialogs;
    }

    private static final class NoGUI implements GUI {
        static final NoGUI INSTANCE = new NoGUI();

        @Override
        public Window window(String title) {
            throw new UnsupportedOperationException("Plugin windows are not supported yet");
        }
    }
}
