/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.settings.PluginSettings;
import net.emustudio.emulib.plugin.Context;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginContext;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;
import javax.annotation.concurrent.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.*;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads plugin classes and their dependencies from plugin JARs.
 */
@NotThreadSafe
public class PluginLoader {
    private final static Logger LOGGER = LoggerFactory.getLogger(PluginLoader.class);
    private static final String PLUGIN_DEPENDENCIES = "Plugin-Dependencies";
    private static final Pattern PLUGIN_DEPENDENCY = Pattern.compile("([a-z]+):([\\w][\\w.-]*)");
    private static final Map<PLUGIN_TYPE, Class<? extends Plugin>> INTERFACES = Map.of(
            PLUGIN_TYPE.COMPILER, Compiler.class,
            PLUGIN_TYPE.CPU, CPU.class,
            PLUGIN_TYPE.MEMORY, Memory.class,
            PLUGIN_TYPE.DEVICE, Device.class
    );

    /**
     * Check if provided class meets plugin requirements.
     *
     * @param pluginClass the main class of the plugin
     * @return true if the class meets plugin requirements; false otherwise
     */
    static boolean isLoadablePlugin(Class<?> pluginClass) {
        Objects.requireNonNull(pluginClass);

        return !Modifier.isAbstract(pluginClass.getModifiers()) && Plugin.class.isAssignableFrom(pluginClass);
    }

    static Class<? extends Plugin> pluginInterface(PLUGIN_TYPE type) {
        return INTERFACES.get(type);
    }

    static Constructor<? extends Plugin> pluginConstructor(Class<? extends Plugin> pluginClass)
            throws NoSuchMethodException {
        return pluginClass.getConstructor(long.class, ApplicationApi.class, PluginSettings.class);
    }

    /**
     * Loads plugin classes from the selected plugin JARs in a dedicated class loader.
     *
     * @param pluginFiles plugin JARs
     * @return loaded plugin classes with shared class loader ownership
     * @throws IOException if a plugin JAR cannot be read
     * @throws InvalidPluginException if a plugin or its dependencies cannot be loaded
     */
    public LoadResult loadPlugins(List<File> pluginFiles) throws IOException, InvalidPluginException {
        Objects.requireNonNull(pluginFiles);

        Deque<Path> pending = new ArrayDeque<>();
        pluginFiles.forEach(file -> pending.add(file.toPath().toAbsolutePath().normalize()));
        Set<Path> classpath = new LinkedHashSet<>();
        while (!pending.isEmpty()) {
            Path plugin = pending.remove();
            if (classpath.add(plugin)) {
                pending.addAll(findDependencies(plugin));
            }
        }

        List<URL> urls = new ArrayList<>();
        for (Path plugin : classpath) {
            urls.add(plugin.toUri().toURL());
        }
        LOGGER.debug("Loading plugins from {}", classpath);
        URLClassLoader pluginsClassLoader = new URLClassLoader(urls.toArray(new URL[0]));

        try {
            Map<File, Class<Plugin>> pluginClasses = new LinkedHashMap<>();
            Map<File, PluginDescriptor> descriptors = new LinkedHashMap<>();
            for (File pluginFile : pluginFiles) {
                if (!pluginClasses.containsKey(pluginFile)) {
                    try (JarFile jar = new JarFile(pluginFile)) {
                        PluginDescriptor descriptor = PluginDescriptor.read(jar);
                        pluginClasses.put(pluginFile, findMainClass(pluginsClassLoader, jar, descriptor));
                        validateContexts(pluginsClassLoader, jar, descriptor);
                        descriptors.put(pluginFile, descriptor);
                    } catch (IOException invalidDescriptor) {
                        throw new InvalidPluginException(pluginFile.getName() + ": " + invalidDescriptor.getMessage(),
                                invalidDescriptor);
                    }
                }
            }
            return new LoadResult(pluginsClassLoader, pluginClasses, descriptors);
        } catch (InvalidPluginException | RuntimeException | Error failure) {
            try {
                pluginsClassLoader.close();
            } catch (IOException closeError) {
                failure.addSuppressed(closeError);
            }
            throw failure;
        }
    }

    private List<Path> findDependencies(Path plugin) throws IOException, InvalidPluginException {
        try (JarFile jar = new JarFile(plugin.toFile())) {
            // Java 11 can also extend a JAR's classpath through its index.
            if (jar.getJarEntry("META-INF/INDEX.LIST") != null) {
                throw new InvalidPluginException("Plugin " + plugin + " declares a JAR index. Remove META-INF/INDEX.LIST.");
            }
            Manifest manifest = jar.getManifest();
            if (manifest == null) {
                return Collections.emptyList();
            }
            Attributes attributes = manifest.getMainAttributes();
            if (attributes.containsKey(Attributes.Name.CLASS_PATH)) {
                throw new InvalidPluginException("Plugin " + plugin + " declares Class-Path. Use " + PLUGIN_DEPENDENCIES + ".");
            }
            String declared = attributes.getValue(PLUGIN_DEPENDENCIES);
            if (declared == null || declared.isBlank()) {
                return Collections.emptyList();
            }

            List<Path> dependencies = new ArrayList<>();
            for (String declaration : declared.strip().split("\\s+")) {
                Path dependency = resolveDependency(plugin, declaration);
                if (!Files.isRegularFile(dependency)) {
                    throw new InvalidPluginException("Plugin " + plugin + " requires missing artifact " + dependency);
                }
                dependencies.add(dependency);
            }
            return dependencies;
        }
    }

    private Path resolveDependency(Path plugin, String declaration) throws InvalidPluginException {
        Matcher matcher = PLUGIN_DEPENDENCY.matcher(declaration);
        if (!matcher.matches()) {
            throw new InvalidPluginException("Plugin " + plugin + " declares an invalid dependency: " + declaration);
        }
        PLUGIN_TYPE type;
        try {
            type = PLUGIN_TYPE.valueOf(matcher.group(1).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalidType) {
            throw new InvalidPluginException("Plugin " + plugin + " declares an unknown dependency type: " + declaration);
        }
        return ConfigFiles.getAbsolutePluginPath(matcher.group(2) + ".jar", type).normalize();
    }

    @SuppressWarnings("unchecked")
    private Class<Plugin> findMainClass(URLClassLoader classLoader, JarFile jar, PluginDescriptor descriptor)
            throws InvalidPluginException, IOException {
        String className = descriptor.pluginClass();
        if (jar.getJarEntry(className.replace('.', '/') + ".class") == null) {
            throw new InvalidPluginException(jar.getName() + " does not contain its declared root class " + className);
        }
        try {
            Class<?> pluginClass = classLoader.loadClass(className);
            URL expectedJar = Path.of(jar.getName()).toAbsolutePath().normalize().toUri().toURL();
            CodeSource source = pluginClass.getProtectionDomain().getCodeSource();
            if (source == null || (!expectedJar.equals(source.getLocation()) && !isExplodedClassPath(source.getLocation()))) {
                throw new InvalidPluginException(jar.getName() + ": " + className + " is shadowed by another JAR");
            }
            Class<? extends Plugin> expected = pluginInterface(descriptor.type());
            if (!Modifier.isPublic(pluginClass.getModifiers()) || !isLoadablePlugin(pluginClass)
                    || !expected.isAssignableFrom(pluginClass)) {
                throw new InvalidPluginException(jar.getName() + ": " + className
                        + " must be a public, concrete implementation of " + expected.getName());
            }
            Class<Plugin> root = (Class<Plugin>) pluginClass;
            pluginConstructor(root);
            return root;
        } catch (NoSuchMethodException failure) {
            throw new InvalidPluginException(jar.getName() + ": " + className
                    + " needs a public constructor (long, ApplicationApi, PluginSettings)", failure);
        } catch (ClassNotFoundException | LinkageError failure) {
            throw new InvalidPluginException(jar.getName() + ": Could not load " + className, failure);
        }
    }

    private static void validateContexts(ClassLoader loader, JarFile jar, PluginDescriptor descriptor)
            throws InvalidPluginException {
        List<PluginContext> contexts = new ArrayList<>(descriptor.provides().orElse(List.of()));
        contexts.addAll(descriptor.requires().orElse(List.of()));
        for (PluginContext context : contexts) {
            try {
                Class<?> type = loader.loadClass(context.interfaceName());
                if (!type.isInterface() || !Context.class.isAssignableFrom(type)) {
                    throw new InvalidPluginException(jar.getName() + ": " + context.interfaceName()
                            + " is not a context interface");
                }
                for (String dataType : List.of(context.cellType(), context.readType(), context.writeType())) {
                    if (!dataType.isEmpty()) {
                        loader.loadClass(dataType);
                    }
                }
            } catch (ClassNotFoundException | LinkageError failure) {
                throw new InvalidPluginException(jar.getName() + ": Cannot resolve a type in the declaration for "
                        + context.interfaceName() + " (" + failure.getMessage() + ")", failure);
            }
        }
    }

    private static boolean isExplodedClassPath(URL location) {
        // Gradle development and tests can supply the plugin's whole package on the parent classpath.
        try {
            return "file".equals(location.getProtocol()) && Files.isDirectory(Path.of(location.toURI()));
        } catch (java.net.URISyntaxException invalid) {
            return false;
        }
    }

    public static final class LoadResult {
        private final URLClassLoader classLoader;
        private final Map<File, Class<Plugin>> pluginClasses;
        private final Map<File, PluginDescriptor> descriptors;

        private LoadResult(URLClassLoader classLoader, Map<File, Class<Plugin>> pluginClasses,
                           Map<File, PluginDescriptor> descriptors) {
            this.classLoader = Objects.requireNonNull(classLoader);
            this.pluginClasses = Collections.unmodifiableMap(new LinkedHashMap<>(pluginClasses));
            this.descriptors = Map.copyOf(descriptors);
        }

        public URLClassLoader getClassLoader() {
            return classLoader;
        }

        public Map<File, Class<Plugin>> getPluginClasses() {
            return pluginClasses;
        }

        public Map<File, PluginDescriptor> getDescriptors() {
            return descriptors;
        }
    }
}
