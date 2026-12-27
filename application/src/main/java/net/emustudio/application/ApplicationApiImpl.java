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
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.debugging.Expression;
import net.emustudio.emulib.application.debugging.ExpressionException;
import net.emustudio.emulib.application.debugging.Symbol;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;
import net.emustudio.emulib.ui.Window;
import net.jcip.annotations.Immutable;

import java.util.List;
import java.util.Objects;

/**
 * Services of emuStudio for one plugin.
 * <p>
 * Annotations, debugging and plugin windows are not implemented yet: annotations are not kept, debugging symbols and
 * columns are ignored, and expressions cannot be compiled.
 */
@Immutable
public class ApplicationApiImpl implements ApplicationApi {
    private final long pluginId;
    private final RunMode runMode;
    private final ContextPool contextPool;
    private final MachineControl machineControl;
    private final Dialogs dialogs;
    private final Console console;

    /**
     * @param console console of the plugin; required in automation, ignored otherwise
     */
    public ApplicationApiImpl(long pluginId, RunMode runMode, ContextPool contextPool, MachineControl machineControl,
                              Dialogs dialogs, Console console) {
        this.pluginId = pluginId;
        this.runMode = Objects.requireNonNull(runMode);
        this.contextPool = Objects.requireNonNull(contextPool);
        this.machineControl = Objects.requireNonNull(machineControl);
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
        return new NoAnnotations(pluginId);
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
        return NoDebugging.INSTANCE;
    }

    @Override
    public GUI getGUI() {
        return NoGUI.INSTANCE;
    }

    @Override
    public Dialogs getDialogs() {
        return dialogs;
    }

    private static final class NoAnnotations implements Annotations {
        private final long pluginId;

        NoAnnotations(long pluginId) {
            this.pluginId = pluginId;
        }

        @Override
        public Annotation add(int start, int end, Kind kind, String text) {
            return add(start, end, kind, text, null);
        }

        @Override
        public Annotation add(int start, int end, Kind kind, String text, SourceCodePosition source) {
            return Annotation.ofPlugin(pluginId, start, end, kind, text, source);
        }

        @Override
        public void remove(Annotation annotation) {
        }

        @Override
        public void removeAll() {
        }

        @Override
        public boolean contains(int address, Kind kind) {
            return false;
        }

        @Override
        public List<Annotation> get(int address) {
            return List.of();
        }

        @Override
        public List<Annotation> get(int start, int end) {
            return List.of();
        }

        @Override
        public void addListener(AnnotationListener listener) {
        }

        @Override
        public void removeListener(AnnotationListener listener) {
        }
    }

    private static final class NoDebugging implements Debugging {
        static final NoDebugging INSTANCE = new NoDebugging();

        @Override
        public void register(Symbol<?> symbol) {
        }

        @Override
        public void addDebugColumn(String title, String expression) {
        }

        @Override
        public void addStatusEntry(String group, String label, String expression) {
        }

        @Override
        public Expression compile(String expression) throws ExpressionException {
            throw new ExpressionException("Expressions are not supported yet", 0);
        }
    }

    private static final class NoGUI implements GUI {
        static final NoGUI INSTANCE = new NoGUI();

        @Override
        public Window window(String title) {
            throw new UnsupportedOperationException("Plugin windows are not supported yet");
        }
    }
}
