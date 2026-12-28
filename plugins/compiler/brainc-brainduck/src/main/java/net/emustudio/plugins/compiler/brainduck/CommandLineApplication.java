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
package net.emustudio.plugins.compiler.brainduck;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.Console;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.application.annotations.Annotation;
import net.emustudio.emulib.application.annotations.AnnotationListener;
import net.emustudio.emulib.application.annotations.Annotations;
import net.emustudio.emulib.application.debugging.Debugging;
import net.emustudio.emulib.application.plugins.ContextPool;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.GUI;

import java.util.List;
import java.util.Optional;

/**
 * The application of the command-line compiler.
 * <p>
 * There is no emulated computer, so nobody uses the context and the annotations of the compiler, and the compiler has
 * no settings.
 */
class CommandLineApplication implements ApplicationApi {
    static final PluginSettings NO_SETTINGS = new NoSettings();

    private final ContextPool contextPool = new NoContextPool();
    private final Annotations annotations = new NoAnnotations();

    @Override
    public RunMode getRunMode() {
        return RunMode.CLI_AUTO;
    }

    @Override
    public ContextPool getContextPool() {
        return contextPool;
    }

    @Override
    public MachineControl getMachineControl() {
        throw unavailable();
    }

    @Override
    public Annotations getAnnotations() {
        return annotations;
    }

    @Override
    public Console getConsole() {
        throw unavailable();
    }

    @Override
    public Debugging getDebugging() {
        throw unavailable();
    }

    @Override
    public GUI getGUI() {
        throw unavailable();
    }

    @Override
    public Dialogs getDialogs() {
        throw unavailable();
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Not available in the command-line compiler");
    }

    private static final class NoContextPool implements ContextPool {

        @Override
        public <T extends Context> void register(Class<T> type, T context) {
        }

        @Override
        public <T extends Context> void register(Class<T> type, String id, T context) {
        }

        @Override
        public <T extends Context> Optional<T> get(Class<T> type) {
            return Optional.empty();
        }

        @Override
        public <T extends Context> Optional<T> get(Class<T> type, String id) {
            return Optional.empty();
        }

        @Override
        public <T extends Context> T getOrThrow(Class<T> type) {
            throw unavailable();
        }

        @Override
        public <T extends Context> T getOrThrow(Class<T> type, String id) {
            throw unavailable();
        }
    }

    private static final class NoSettings implements PluginSettings {

        @Override
        public <T> Optional<T> get(String name, Class<T> type) {
            return Optional.empty();
        }

        @Override
        public <T> Optional<List<T>> getList(String name, Class<T> itemType) {
            return Optional.empty();
        }

        @Override
        public void set(String name, Object value) {
        }

        @Override
        public void remove(String name) {
        }
    }

    private static final class NoAnnotations implements Annotations {

        @Override
        public Annotation add(int start, int end, Kind kind, String text) {
            return Annotation.ofUser(start, end, kind, text);
        }

        @Override
        public Annotation add(int start, int end, Kind kind, String text, SourceCodePosition source) {
            return Annotation.ofPlugin(0, start, end, kind, text, source);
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
}
