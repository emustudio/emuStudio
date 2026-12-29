/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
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
 * JARs of the plugins used by tests (see application/build.gradle) and computers made of them. They are plugins of
 * Altair 8800: the 8080 assembler, the 8080 CPU, the byte memory and the 88-SIO board.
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
     * Creates a computer configuration with all four plugins. The CPU and the memory are connected, the serial board is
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
        config.setDevices(List.of(plugin("sio", PluginDescriptor.Type.DEVICE, DEVICE)));
        config.setConnections(List.of(
                connection("cpu", "memory"), connection("sio", "cpu"), connection("compiler", "memory")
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
        return (pluginId, descriptor, contextPool, windowOptions) -> new ApplicationApiImpl(
                RunMode.GUI, contextPool, machineControl, annotations.forPlugin(pluginId), debugging, dialogs, windows,
                null
        );
    }
}
