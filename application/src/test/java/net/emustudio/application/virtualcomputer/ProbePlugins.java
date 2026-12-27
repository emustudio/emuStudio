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
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.PluginInitializationException;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.LexicalAnalyzer;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.StepObserver;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Plugins which record calls of their lifecycle. Tests choose which of them fail or refuse automation.
 */
final class ProbePlugins {
    static final List<String> EVENTS = new CopyOnWriteArrayList<>();
    static final Set<String> FAILING_CONSTRUCTORS = ConcurrentHashMap.newKeySet();
    static final Set<String> FAILING_INITIALIZATIONS = ConcurrentHashMap.newKeySet();
    static final Set<String> WITHOUT_AUTOMATION = ConcurrentHashMap.newKeySet();

    private ProbePlugins() {
    }

    static void clear() {
        EVENTS.clear();
        FAILING_CONSTRUCTORS.clear();
        FAILING_INITIALIZATIONS.clear();
        WITHOUT_AUTOMATION.clear();
    }

    /**
     * @return plugin classes of the computer {@link TestPlugins#computer}, replaced by probes
     */
    static VirtualComputer.PluginClasses classes() {
        return jars -> PluginLoader.of(List.of(
                loaded(PluginDescriptor.Type.COMPILER, Compiler.class, ProbeCompiler.class),
                loaded(PluginDescriptor.Type.CPU, CPU.class, ProbeCpu.class),
                loaded(PluginDescriptor.Type.MEMORY, Memory.class, ProbeMemory.class),
                loaded(PluginDescriptor.Type.DEVICE, Device.class, ProbeDevice.class)
        ));
    }

    private static PluginLoader.LoadedPlugin loaded(PluginDescriptor.Type type, Class<?> api,
                                                    Class<? extends Plugin> pluginClass) {
        String yaml = "type: " + type.name().toLowerCase(Locale.ROOT) + "\npluginClass: " + pluginClass.getName()
                + "\ntitle: Probe " + api.getSimpleName() + "\nversion: 1.0.0\n"
                + ((type == PluginDescriptor.Type.DEVICE) ? "category: other\n" : "");
        return new PluginLoader.LoadedPlugin(
                Path.of(pluginClass.getSimpleName() + ".jar"), PluginDescriptor.parse(yaml, pluginClass.getName()), pluginClass
        );
    }

    private abstract static class Probe implements Plugin {
        private final String name;

        Probe(String name) {
            this.name = name;
            EVENTS.add("create " + name);
            if (FAILING_CONSTRUCTORS.contains(name)) {
                throw new IllegalStateException(name + " is broken");
            }
        }

        @Override
        public PluginDescriptor getDescriptor() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isAutomationSupported() {
            return !WITHOUT_AUTOMATION.contains(name);
        }

        @Override
        public void initialize() throws PluginInitializationException {
            EVENTS.add("initialize " + name);
            if (FAILING_INITIALIZATIONS.contains(name)) {
                throw new PluginInitializationException(name + " is not connected");
            }
        }

        @Override
        public void reset() {
        }

        @Override
        public void destroy() {
            EVENTS.add("destroy " + name);
        }
    }

    public static class ProbeCompiler extends Probe implements Compiler {
        public ProbeCompiler(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            super("compiler");
        }

        @Override
        public boolean compile(Path source, Path output) {
            return false;
        }

        @Override
        public List<FileType> getSourceFileTypes() {
            return List.of();
        }

        @Override
        public List<FileType> getOutputFileTypes() {
            return List.of();
        }

        @Override
        public LexicalAnalyzer createLexer() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void addCompilerListener(CompilerListener listener) {
        }

        @Override
        public void removeCompilerListener(CompilerListener listener) {
        }
    }

    public static class ProbeCpu extends Probe implements CPU {
        public ProbeCpu(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            super("cpu");
        }

        @Override
        public RunState run() {
            return RunState.STATE_STOPPED_NORMAL;
        }

        @Override
        public RunState step() {
            return RunState.STATE_STOPPED_NORMAL;
        }

        @Override
        public void pause() {
        }

        @Override
        public void stop() {
        }

        @Override
        public void reset(int address) {
        }

        @Override
        public void setInstructionLocation(int address) {
        }

        @Override
        public int getAddressSpaceSize() {
            return 0;
        }

        @Override
        public boolean isBreakpointSupported() {
            return false;
        }

        @Override
        public void setTargetFrequencyKHz(double kHz) {
        }

        @Override
        public void setStepObserver(StepObserver observer) {
        }
    }

    public static class ProbeMemory extends Probe implements Memory {
        public ProbeMemory(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            super("memory");
        }

        @Override
        public boolean isGuiSupported() {
            return false;
        }

        @Override
        public void showGUI() {
        }
    }

    public static class ProbeDevice extends Probe implements Device {
        public ProbeDevice(long pluginId, ApplicationApi applicationApi, PluginSettings settings) {
            super("device");
        }

        @Override
        public boolean isGuiSupported() {
            return false;
        }

        @Override
        public void showGUI() {
        }
    }
}
