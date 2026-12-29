/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static net.emustudio.application.virtualcomputer.TestPlugins.*;
import static org.junit.Assert.*;

public class PluginLoaderTest {
    private static final String MEMORY_CLASS = "net.emustudio.plugins.memory.bytemem.MemoryImpl";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static String descriptor(String type, String pluginClass) {
        return "type: " + type + "\npluginClass: " + pluginClass + "\ntitle: Test\nversion: 1.0.0\n";
    }

    private static String loadAndExpectError(List<Path> jars) {
        try (PluginLoader ignored = PluginLoader.load(jars)) {
            fail("Expected InvalidPluginException");
            return null;
        } catch (InvalidPluginException e) {
            return e.getMessage();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void testLoadsPluginsInOrderIntoOneClassLoader() throws Exception {
        try (PluginLoader loader = PluginLoader.load(List.of(jar(COMPILER), jar(CPU), jar(MEMORY), jar(DEVICE)))) {
            List<PluginLoader.LoadedPlugin> plugins = loader.getPlugins();

            assertEquals(
                    List.of("Intel 8080 Assembler", "Intel 8080 CPU", "Byte memory", "MITS 88-SIO"),
                    plugins.stream().map(p -> p.getDescriptor().getTitle()).collect(Collectors.toList())
            );
            assertTrue(Compiler.class.isAssignableFrom(plugins.get(0).getPluginClass()));
            assertTrue(CPU.class.isAssignableFrom(plugins.get(1).getPluginClass()));
            assertTrue(Memory.class.isAssignableFrom(plugins.get(2).getPluginClass()));
            assertTrue(Device.class.isAssignableFrom(plugins.get(3).getPluginClass()));

            // the serial board uses a context interface from the JAR of the CPU
            ClassLoader classLoader = plugins.get(3).getPluginClass().getClassLoader();
            assertSame(classLoader, plugins.get(1).getPluginClass().getClassLoader());
            assertNotSame(Plugin.class.getClassLoader(), classLoader);
        }
    }

    @Test
    public void testMissingDescriptorNamesTheFile() throws Exception {
        Path jar = writeJar(folder.getRoot().toPath().resolve("empty.jar"), null, null);

        String error = loadAndExpectError(List.of(jar));

        assertTrue(error, error.contains("empty.jar"));
    }

    @Test
    public void testInvalidDescriptorNamesTheFile() throws Exception {
        Path jar = writeJar(folder.getRoot().toPath().resolve("invalid.jar"), "type: [", null);

        String error = loadAndExpectError(List.of(jar));

        assertTrue(error, error.contains("invalid.jar"));
    }

    @Test
    public void testMissingPluginClassIsReported() throws Exception {
        Path jar = writeJar(
                folder.getRoot().toPath().resolve("missing.jar"), descriptor("memory", "com.example.Missing"), null
        );

        String error = loadAndExpectError(List.of(jar));

        assertTrue(error, error.contains("missing.jar") && error.contains("com.example.Missing"));
    }

    @Test
    public void testPluginClassMustImplementInterfaceOfItsType() throws Exception {
        Path jar = writeJar(folder.getRoot().toPath().resolve("cpu.jar"), descriptor("cpu", MEMORY_CLASS), null);

        String error = loadAndExpectError(List.of(jar(MEMORY), jar));

        assertTrue(error, error.contains(CPU.class.getName()));
    }

    @Test
    public void testManifestClassPathIsRelativeToTheJar() throws Exception {
        Path root = folder.getRoot().toPath();
        Files.createDirectory(root.resolve("lib"));
        Files.copy(jar(MEMORY), root.resolve("lib").resolve("memory.jar"));
        Path jar = writeJar(root.resolve("plugin.jar"), descriptor("memory", MEMORY_CLASS), "lib/memory.jar");

        try (PluginLoader loader = PluginLoader.load(List.of(jar))) {
            assertEquals(MEMORY_CLASS, loader.getPlugins().get(0).getPluginClass().getName());
        }
    }

    @Test
    public void testPluginsSeeSharedLibrariesButNotTheApplication() throws Exception {
        ClassLoader shared = new SharedLibrariesClassLoader(getClass().getClassLoader());

        assertSame(Plugin.class, shared.loadClass(Plugin.class.getName()));
        assertSame(org.slf4j.Logger.class, shared.loadClass(org.slf4j.Logger.class.getName()));
        assertSame(String.class, shared.loadClass(String.class.getName()));
        assertThrows(ClassNotFoundException.class, () -> shared.loadClass(PluginLoader.class.getName()));
        assertNull(shared.getResource("net/emustudio/application/gui/icons/compiler.svg"));
    }
}
