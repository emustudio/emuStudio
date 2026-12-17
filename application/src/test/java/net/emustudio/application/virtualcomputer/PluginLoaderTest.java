/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import dependencies.APluginDependsOnB;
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
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static net.emustudio.application.internal.Reflection.doesImplement;
import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class PluginLoaderTest {
    private static final String PLUGIN_CLASS = "dependencies/APluginDependsOnB.class";
    private static final String DESCRIPTOR = "pluginClass = \"dependencies.APluginDependsOnB\"\ntitle = \"A\"\n";
    private static final String DEVICE_DESCRIPTOR = DESCRIPTOR + "type = \"device\"";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final PluginLoader pluginLoader = new PluginLoader();
    private Path pluginsRoot;

    @Before
    public void setUp() throws Exception {
        pluginsRoot = temporaryFolder.newFolder("installed-plugins").toPath();
        ConfigFiles.setBasePaths(temporaryFolder.getRoot().toPath(), pluginsRoot);
    }

    @After
    public void restoreDefaultPaths() {
        Path currentDirectory = Path.of(System.getProperty("user.dir"));
        ConfigFiles.setBasePaths(currentDirectory, currentDirectory);
    }

    @Test
    public void loadsTheSelectedPluginWithTransitiveDependenciesOnce() throws Exception {
        File plugin = createJar("device/a.jar", PLUGIN_CLASS, DEVICE_DESCRIPTOR, "device:b", "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", null, "memory:c");
        File c = createJar("memory/c.jar", "dependencies/hidden/C.class", null, "device:b");
        createJar("device/unselected.jar", PLUGIN_CLASS, DEVICE_DESCRIPTOR);

        PluginLoader.LoadResult result = pluginLoader.loadPlugins(List.of(plugin));

        try (URLClassLoader loader = result.getClassLoader()) {
            assertArrayEquals(new URL[]{plugin.toURI().toURL(), b.toURI().toURL(), c.toURI().toURL()},
                    loader.getURLs());
            assertEquals(Set.of(plugin), result.getPlugins().keySet());
            PluginLoader.LoadedPlugin loaded = result.getPlugins().get(plugin);
            assertEquals("A", loaded.descriptor.title());
            // Calling into the dependency proves that the root class sees classes from b.jar and c.jar.
            Plugin instance = loaded.rootClass
                    .getDeclaredConstructor(long.class, ApplicationApi.class, PluginSettings.class)
                    .newInstance(0L, mock(ApplicationApi.class), mock(PluginSettings.class));
            loaded.rootClass.getDeclaredMethod("hi").invoke(instance);
        }
    }

    @Test
    public void reportsTheMissingTransitiveArtifactAndItsRequester() throws Exception {
        File plugin = createJar("device/a.jar", PLUGIN_CLASS, DEVICE_DESCRIPTOR, "device:b");
        File b = createJar("device/b.jar", "dependencies/hidden/BdependsOnC.class", null, "memory:c");

        String failure = loadFailure(plugin);

        assertTrue(failure, failure.contains(b + " requires missing artifact " + pluginsRoot.resolve("memory/c.jar")));
    }

    @Test
    public void rejectsPathsInDependencyDeclarations() throws Exception {
        File plugin = createJar("device/a.jar", PLUGIN_CLASS, DEVICE_DESCRIPTOR, "device:../memory/c");

        String failure = loadFailure(plugin);

        assertTrue(failure, failure.contains("invalid dependency: device:../memory/c"));
    }

    @Test
    public void rejectsClasspathExtensionsOutsidePluginDependencies() throws Exception {
        File emptyClassPath = writeJar(pluginsRoot.resolve("device/empty-class-path.jar"), "", null);
        Path legacyDependency = writeJar(pluginsRoot.resolve("device/legacy.jar"), "lib/old.jar", null).toPath();
        File pluginWithLegacyDependency = createJar("device/a.jar", PLUGIN_CLASS, DEVICE_DESCRIPTOR, "device:legacy");
        File indexed = writeJar(pluginsRoot.resolve("device/indexed.jar"), null, "META-INF/INDEX.LIST");

        String emptyClassPathFailure = loadFailure(emptyClassPath);
        String dependencyFailure = loadFailure(pluginWithLegacyDependency);
        String indexFailure = loadFailure(indexed);

        assertTrue(emptyClassPathFailure, emptyClassPathFailure.contains(emptyClassPath + " declares Class-Path"));
        assertTrue(dependencyFailure, dependencyFailure.contains(legacyDependency + " declares Class-Path"));
        assertTrue(indexFailure, indexFailure.contains(indexed + " declares a JAR index"));
    }

    @Test
    public void rejectsJarWithoutDescriptorEvenIfItContainsAPluginClass() throws Exception {
        File jar = createJar("device/not-a-plugin.jar", PLUGIN_CLASS, null);

        String failure = loadFailure(jar);

        assertTrue(failure, failure.contains("Missing META-INF/emustudio/plugin.toml"));
    }

    @Test
    public void rejectsRootClassesThatAreNotConcreteImplementationsOfTheDeclaredType() throws Exception {
        File compilerJar = createJar("compiler/wrong-type.jar", PLUGIN_CLASS, DESCRIPTOR + "type = \"compiler\"");
        File interfaceJar = createDeviceJar(DeviceInterface.class);
        File abstractJar = createDeviceJar(AbstractDevice.class);

        String wrongType = loadFailure(compilerJar);
        String interfaceRoot = loadFailure(interfaceJar);
        String abstractRoot = loadFailure(abstractJar);

        assertTrue(wrongType, wrongType.contains("must be a public, concrete implementation"));
        assertTrue(interfaceRoot, interfaceRoot.contains(
                DeviceInterface.class.getName() + " must be a public, concrete implementation"));
        assertTrue(abstractRoot, abstractRoot.contains(
                AbstractDevice.class.getName() + " must be a public, concrete implementation"));
    }

    @Test
    public void rejectsDeclaredRootClassMissingFromItsJar() throws Exception {
        File jar = createJar("device/wrong-root.jar", "dependencies/hidden/C.class", DEVICE_DESCRIPTOR);

        String failure = loadFailure(jar);

        assertTrue(failure, failure.contains("does not contain its declared root class"));
    }

    @Test
    public void rejectsDeclarationsThatNameClassesInsteadOfContextInterfaces() throws Exception {
        File jar = createJar("device/wrong-context.jar", PLUGIN_CLASS,
                DEVICE_DESCRIPTOR + "\n[[provides]]\ninterface = \"java.lang.String\"");

        String failure = loadFailure(jar);

        assertTrue(failure, failure.contains("java.lang.String is not a context interface"));
    }

    @Test
    public void doesImplementFindsOnlyClassesImplementingTheInterface() {
        assertTrue(doesImplement(APluginDependsOnB.class, Plugin.class));
        assertFalse(doesImplement(CPUContext.CPUListener.class, Plugin.class));
    }

    private String loadFailure(File jar) {
        return assertThrows(InvalidPluginException.class, () -> pluginLoader.loadPlugins(List.of(jar))).getMessage();
    }

    private File createDeviceJar(Class<?> root) throws Exception {
        String className = root.getName();
        return createJar("device/" + root.getSimpleName() + ".jar", className.replace('.', '/') + ".class",
                "pluginClass = \"" + className + "\"\ntitle = \"Device\"\ntype = \"device\"");
    }

    private File createJar(String path, String classEntry, String descriptor, String... dependencies) throws Exception {
        Path jar = pluginsRoot.resolve(path);
        Files.createDirectories(jar.getParent());
        File classFile = new File(getClass().getClassLoader().getResource(classEntry).toURI());
        new JarCreator().createJar(jar.toFile(), classEntry, classFile, descriptor, dependencies);
        return jar.toFile();
    }

    /** Writes a JAR whose manifest optionally declares Class-Path, with one optional empty entry. */
    private static File writeJar(Path target, String classPath, String entry) throws Exception {
        Files.createDirectories(target.getParent());
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (classPath != null) {
            manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        }
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(target), manifest)) {
            if (entry != null) {
                jar.putNextEntry(new JarEntry(entry));
                jar.closeEntry();
            }
        }
        return target.toFile();
    }

    public interface DeviceInterface extends Device {
    }

    public abstract static class AbstractDevice implements Device {
    }
}
