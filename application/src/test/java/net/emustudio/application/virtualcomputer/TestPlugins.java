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

import com.electronwill.nightconfig.core.Config;
import net.emustudio.application.ApplicationApiImpl;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.settings.SchemaPoint;
import net.emustudio.application.settings.ComputerConfig;
import net.emustudio.application.settings.PluginConfig;
import net.emustudio.application.settings.PluginConnection;
import net.emustudio.application.ui.Display;
import net.emustudio.application.ui.PluginWindows;
import net.emustudio.emulib.application.MachineControl;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.ui.Dialogs;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

/**
 * JARs of the test plugins (see the project test-plugins) and computers made of them.
 */
public final class TestPlugins {
    public static final String COMPILER = "compiler";
    public static final String CPU = "cpu";
    public static final String MEMORY = "memory";
    public static final String DEVICE = "device";

    private TestPlugins() {
    }

    /**
     * @param name one of {@link #COMPILER}, {@link #CPU}, {@link #MEMORY}, {@link #DEVICE}
     * @return path to the JAR, which Gradle gives to tests
     */
    public static Path jar(String name) {
        String path = System.getProperty("testPlugins." + name);
        if (path == null) {
            throw new IllegalStateException("System property testPlugins." + name + " is not set; run the tests with Gradle");
        }
        return Path.of(path);
    }

    /**
     * Writes a JAR without classes.
     *
     * @param jar        file to create
     * @param descriptor content of the plugin descriptor, or null for none
     * @param classPath  manifest Class-Path, or null for none
     * @return the JAR
     */
    public static Path writeJar(Path jar, String descriptor, String classPath) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (classPath != null) {
            manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        }
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file, manifest)) {
            if (descriptor != null) {
                out.putNextEntry(new ZipEntry(PluginDescriptor.RESOURCE));
                out.write(descriptor.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }

    /**
     * Creates a computer configuration with all four test plugins. The CPU and the memory are connected, the terminal is
     * connected to the CPU, and the compiler to the memory.
     *
     * @param directory directory for the configuration file
     * @return configuration
     */
    public static ComputerConfig computer(Path directory) throws IOException {
        ComputerConfig config = ComputerConfig.create("Test computer", directory.resolve("computer.toml"));
        config.setCompiler(plugin("compiler", PluginDescriptor.Type.COMPILER, COMPILER));
        config.setCPU(plugin("cpu", PluginDescriptor.Type.CPU, CPU));
        config.setMemory(plugin("memory", PluginDescriptor.Type.MEMORY, MEMORY));
        config.setDevices(List.of(plugin("terminal", PluginDescriptor.Type.DEVICE, DEVICE)));
        config.setConnections(List.of(
                connection("cpu", "memory"), connection("terminal", "cpu"), connection("compiler", "memory")
        ));
        return config;
    }

    public static PluginConfig plugin(String id, PluginDescriptor.Type type, String jarName) {
        return PluginConfig.create(id, type, id, jar(jarName).toString(), SchemaPoint.of(0, 0), Config.inMemory());
    }

    public static PluginConnection connection(String from, String to) {
        return PluginConnection.create(from, to, true, List.of());
    }

    /**
     * @return factory of services for plugins, as in the GUI mode, with the given machine control
     */
    public static VirtualComputer.ApplicationApiFactory apiFactory(MachineControl machineControl) {
        AnnotationStore annotations = new AnnotationStore();
        return apiFactory(machineControl, annotations, new DebuggingImpl(annotations));
    }

    /**
     * @return factory of services for plugins, as in the GUI mode, with the given machine control, annotations and
     * debugging
     */
    public static VirtualComputer.ApplicationApiFactory apiFactory(MachineControl machineControl,
                                                                   AnnotationStore annotations,
                                                                   DebuggingImpl debugging) {
        Dialogs dialogs = Mockito.mock(Dialogs.class);
        PluginWindows windows = new PluginWindows(Display.NONE);
        return (pluginId, descriptor, contextPool) -> new ApplicationApiImpl(
                RunMode.GUI, contextPool, machineControl, annotations.forPlugin(pluginId), debugging, dialogs, windows,
                null
        );
    }
}
