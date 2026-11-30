/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.cpu.AbstractCPU;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static net.emustudio.application.internal.Reflection.doesImplement;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

public class PluginLoaderTest {
    private static final String PLUGIN_CLASS = "dependencies/APluginDependsOnB.class";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private PluginLoader pluginLoader;
    private Path pluginsRoot;

    @Before
    public void setUp() throws IOException {
        pluginLoader = new PluginLoader();
        pluginsRoot = temporaryFolder.newFolder("installed-plugins").toPath();
        ConfigFiles.setBasePaths(temporaryFolder.getRoot().toPath(), pluginsRoot);
    }

    @After
    public void restoreDefaultPaths() {
        Path currentDirectory = Path.of(System.getProperty("user.dir"));
        ConfigFiles.setBasePaths(currentDirectory, currentDirectory);
    }

    private File toFile(String filename) throws URISyntaxException {
        return new File(getClass().getClassLoader().getResource(filename).toURI());
    }

    @SuppressWarnings("unchecked")
    private Class<Plugin> loadValidPlugin() throws Exception {
        return (Class<Plugin>) Class.forName("dependencies.APluginDependsOnB");
    }

    @Test(expected = InvalidPluginException.class)
    public void testLoadNotAPlugin() throws Exception {
        File jar = createJar("device/not-a-plugin.jar", "dependencies/hidden/C.class");
        pluginLoader.loadPlugins(List.of(jar));
    }

    @Test
    public void testDoesImplement() throws Exception {
        // test for nested interface
        assertFalse(doesImplement(CPUContext.CPUListener.class, Plugin.class));
        assertTrue(doesImplement(loadValidPlugin(), Plugin.class));
    }

    @Test
    public void testCorrectLoadablePlugin() throws Exception {
        assertTrue(PluginLoader.isLoadablePlugin(loadValidPlugin()));
    }

    @Test
    public void testLoadablePluginOnNotAPluginClassReturnsFalse() {
        assertFalse(PluginLoader.isLoadablePlugin(CPUContext.CPUListener.class));
    }

    @Test
    public void testLoadablePluginOnInterfaceReturnsFalse() {
        assertFalse(PluginLoader.isLoadablePlugin(CPU.class));
    }

    @Test
    public void testLoadablePluginOnPluginClassWithoutAnnotation() {
        assertFalse(PluginLoader.isLoadablePlugin(AbstractCPU.class));
    }

    @Test(expected = NullPointerException.class)
    public void testLoadPluginNullFileNameThrows() throws Exception {
        pluginLoader.loadPlugins(null);
    }

    @Test
    public void testRejectsEmptyManifestClassPath() throws Exception {
        File plugin = toFile("not-a-plugin.jar");
        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains(plugin + " declares Class-Path"));
    }

    @Test
    public void testRejectsManifestClassPathInDependency() throws Exception {
        Path dependency = pluginsRoot.resolve("device/legacy.jar");
        Files.createDirectories(dependency.getParent());
        Files.copy(toFile("plugin-invalid.jar").toPath(), dependency);
        File plugin = createJar("compiler/a.jar", PLUGIN_CLASS, "device:legacy");

        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains(dependency + " declares Class-Path"));
    }

    @Test
    public void testRejectsJarIndex() throws Exception {
        File plugin = temporaryFolder.newFile("indexed.jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(plugin.toPath()))) {
            jar.putNextEntry(new JarEntry("META-INF/INDEX.LIST"));
            jar.closeEntry();
        }

        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains(plugin + " declares a JAR index"));
    }

    @Test
    public void testResolvesTransitiveDependenciesOnce() throws Exception {
        File plugin = createJar("compiler/a.jar", PLUGIN_CLASS, "device:b", "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", "memory:c");
        File c = createJar("memory/c.jar", "dependencies/hidden/C.class", "device:b");
        createJar("device/unselected.jar", PLUGIN_CLASS);

        PluginLoader.LoadResult result = pluginLoader.loadPlugins(List.of(plugin));
        try (URLClassLoader loader = result.getClassLoader()) {
            assertArrayEquals(new URL[]{plugin.toURI().toURL(), b.toURI().toURL(), c.toURI().toURL()},
                    loader.getURLs());
            assertEquals(Set.of(plugin), result.getPluginClasses().keySet());
            Class<Plugin> pluginClass = result.getPluginClasses().get(plugin);
            Plugin instance = pluginClass
                    .getDeclaredConstructor(long.class, ApplicationApi.class, PluginSettings.class)
                    .newInstance(0L, mock(ApplicationApi.class), mock(PluginSettings.class));
            pluginClass.getDeclaredMethod("hi").invoke(instance);
        }
    }

    @Test
    public void testReportsMissingTransitiveArtifactAndRequester() throws Exception {
        File plugin = createJar("compiler/a.jar", PLUGIN_CLASS, "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", "memory:c");

        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains(b + " requires missing artifact " + pluginsRoot.resolve("memory/c.jar")));
    }

    @Test
    public void testRejectsPathInDependencyDeclaration() throws Exception {
        File plugin = createJar("compiler/a.jar", PLUGIN_CLASS, "device:../memory/c");
        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains("invalid dependency: device:../memory/c"));
    }

    private File createJar(String path, String classEntry, String... dependencies) throws IOException, URISyntaxException {
        Path jar = pluginsRoot.resolve(path);
        Files.createDirectories(jar.getParent());
        new JarCreator().createJar(jar.toFile(), classEntry, toFile(classEntry), dependencies);
        return jar.toFile();
    }
}
