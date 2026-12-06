/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.device.Device;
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
    private static final String DESCRIPTOR = "pluginClass = \"dependencies.APluginDependsOnB\"\ntitle = \"A\"\n";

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

    @Test
    public void rejectsJarWithoutDescriptorEvenIfItContainsAPluginClass() throws Exception {
        File jar = createJar("device/not-a-plugin.jar", PLUGIN_CLASS, null);
        var failure = assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar)));
        assertTrue(failure.getMessage().contains("Missing META-INF/emustudio/plugin.toml"));
    }

    @Test
    public void rejectsRootClassThatDoesNotImplementTheDeclaredType() throws Exception {
        File jar = createJar("compiler/wrong-type.jar", PLUGIN_CLASS, DESCRIPTOR + "type = \"compiler\"");
        var failure = assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar)));
        assertTrue(failure.getMessage().contains("must be a public, concrete implementation"));
    }

    @Test
    public void rejectsInterfacesAndAbstractClassesAsPluginRoots() throws Exception {
        for (Class<?> root : List.of(DeviceInterface.class, AbstractDevice.class)) {
            String className = root.getName();
            File jar = createJar("device/" + root.getSimpleName() + ".jar", className.replace('.', '/') + ".class",
                    "pluginClass = \"" + className + "\"\ntitle = \"Device\"\ntype = \"device\"");
            var failure = assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar)));
            assertTrue(failure.getMessage().contains(className + " must be a public, concrete implementation"));
        }
    }

    @Test
    public void rejectsDeclaredRootClassMissingFromItsJar() throws Exception {
        File jar = createJar("device/wrong-root.jar", "dependencies/hidden/C.class", DESCRIPTOR + "type = \"device\"");
        var failure = assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar)));
        assertTrue(failure.getMessage().contains("does not contain its declared root class"));
    }

    @Test
    public void rejectsDeclarationsThatNameClassesInsteadOfContextInterfaces() throws Exception {
        File jar = createJar("device/wrong-context.jar", PLUGIN_CLASS, DESCRIPTOR + "type = \"device\"\n"
                + "[[provides]]\ninterface = \"java.lang.String\"\nindex = 0");
        var failure = assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar)));
        assertTrue(failure.getMessage().contains("java.lang.String is not a context interface"));
    }

    @Test
    public void testDoesImplement() throws Exception {
        // test for nested interface
        assertFalse(doesImplement(CPUContext.CPUListener.class, Plugin.class));
        assertTrue(doesImplement(loadValidPlugin(), Plugin.class));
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
        File plugin = createPluginJar("device/a.jar", "device:legacy");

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
        File plugin = createPluginJar("device/a.jar", "device:b", "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", null, "memory:c");
        File c = createJar("memory/c.jar", "dependencies/hidden/C.class", null, "device:b");
        createPluginJar("device/unselected.jar");

        PluginLoader.LoadResult result = pluginLoader.loadPlugins(List.of(plugin));
        try (URLClassLoader loader = result.getClassLoader()) {
            assertArrayEquals(new URL[]{plugin.toURI().toURL(), b.toURI().toURL(), c.toURI().toURL()},
                    loader.getURLs());
            assertEquals(Set.of(plugin), result.getPlugins().keySet());
            var loaded = result.getPlugins().get(plugin);
            var pluginClass = loaded.rootClass;
            Plugin instance = pluginClass
                    .getDeclaredConstructor(long.class, ApplicationApi.class, PluginSettings.class)
                    .newInstance(0L, mock(ApplicationApi.class), mock(PluginSettings.class));
            assertEquals("A", loaded.descriptor.title());
            pluginClass.getDeclaredMethod("hi").invoke(instance);
        }
    }

    @Test
    public void testReportsMissingTransitiveArtifactAndRequester() throws Exception {
        File plugin = createPluginJar("device/a.jar", "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", null, "memory:c");

        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains(b + " requires missing artifact " + pluginsRoot.resolve("memory/c.jar")));
    }

    @Test
    public void testRejectsPathInDependencyDeclaration() throws Exception {
        File plugin = createPluginJar("device/a.jar", "device:../memory/c");
        InvalidPluginException failure = assertThrows(InvalidPluginException.class,
                () -> pluginLoader.loadPlugins(List.of(plugin)));
        assertTrue(failure.getMessage().contains("invalid dependency: device:../memory/c"));
    }

    private File createPluginJar(String path, String... dependencies) throws IOException, URISyntaxException {
        return createJar(path, PLUGIN_CLASS, DESCRIPTOR + "type = \"device\"", dependencies);
    }

    private File createJar(String path, String classEntry, String descriptor, String... dependencies)
            throws IOException, URISyntaxException {
        Path jar = pluginsRoot.resolve(path);
        Files.createDirectories(jar.getParent());
        new JarCreator().createJar(jar.toFile(), classEntry, toFile(classEntry), descriptor, dependencies);
        return jar.toFile();
    }

    public interface DeviceInterface extends Device {
    }

    public abstract static class AbstractDevice implements Device {
    }
}
