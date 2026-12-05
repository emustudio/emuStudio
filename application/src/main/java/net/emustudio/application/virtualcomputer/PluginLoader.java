/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.emulib.Unchecked;
import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.annotations.PLUGIN_TYPE;
import net.emustudio.emulib.plugin.annotations.PluginRoot;
import javax.annotation.concurrent.NotThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.emustudio.application.internal.Reflection.doesImplement;

/**
 * This class provides methods for dynamic loading of emuStudio plugins (which in turn are JAR files.)
 */
@NotThreadSafe
public class PluginLoader {
    private final static Logger LOGGER = LoggerFactory.getLogger(PluginLoader.class);
    private static final String PLUGIN_DEPENDENCIES = "Plugin-Dependencies";
    private static final Pattern PLUGIN_DEPENDENCY = Pattern.compile("([a-z]+):([\\w][\\w.-]*)");

    /**
     * Check if provided class meets plugin requirements.
     *
     * @param pluginClass the main class of the plugin
     * @return true if the class meets plugin requirements; false otherwise
     */
    static boolean isLoadablePlugin(Class<?> pluginClass) {
        Objects.requireNonNull(pluginClass);

        return !pluginClass.isInterface() &&
                pluginClass.isAnnotationPresent(PluginRoot.class) &&
                doesImplement(pluginClass, Plugin.class);
    }

    /**
     * Loads emuStudio plugins.
     * <p>
     * This method is called by emuStudio.
     * <p>
     * The plugins are loaded into separate class loader.
     *
     * @param pluginFiles plugin files.
     * @return loaded plugins with shared class loader ownership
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
            for (File pluginFile : pluginFiles) {
                pluginClasses.put(pluginFile, findMainClass(pluginsClassLoader, findClassesInJAR(pluginFile)));
            }
            return new LoadResult(pluginsClassLoader, pluginClasses);
        } catch (Exception e) {
            try {
                pluginsClassLoader.close();
            } catch (IOException closeError) {
                e.addSuppressed(closeError);
            }
            // Those can be "sneaky" thrown
            //noinspection ConstantValue
            if ((e instanceof InvalidPluginException) || (e instanceof IOException)) {
                throw e;
            }
            throw new IOException(e);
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

    private List<String> findClassesInJAR(File file) {
        List<String> classes = new ArrayList<>();

        try (JarInputStream jis = new JarInputStream(new FileInputStream(file))) {
            JarEntry jarEntry;
            while ((jarEntry = jis.getNextJarEntry()) != null) {
                if (jarEntry.isDirectory()) {
                    continue;
                }
                String jarEntryName = jarEntry.getName();
                if (!jarEntryName.toLowerCase().endsWith(".class")) {
                    continue;
                }
                String className = getValidClassName(jarEntryName);
                classes.add(className);
            }
        } catch (IOException e) {
            Unchecked.sneakyThrow(e);
        }

        return classes;
    }

    @SuppressWarnings("unchecked")
    private Class<Plugin> findMainClass(ClassLoader classLoader, List<String> classes) {
        for (String className : classes) {
            try {
                Class<?> definedClass = classLoader.loadClass(className);

                if (definedClass != null && isLoadablePlugin(definedClass)) {
                    return (Class<Plugin>) definedClass;
                }
            } catch (ClassNotFoundException | NoClassDefFoundError e) {
                Unchecked.sneakyThrow(new InvalidPluginException("Could not find loaded class: " + className, e));
            }
        }
        Unchecked.sneakyThrow(new InvalidPluginException("Could not find plugin main class"));
        return null; // never goes here
    }

    /**
     * Transform a relative file name into valid Java class name.
     * <p>
     * For example, if the class file name is "somepackage/nextpackage/SomeClass.class", the method
     * will transform it to the format "somepackage.nextpackage.SomeClass".
     * <p>
     * It doesnt't work for absolute file names.
     * <p>
     * It doesn't hurt if the class name is already in valid Java format.
     *
     * @param classFileName File name defining class
     * @return valid Java class name
     */
    private String getValidClassName(String classFileName) {
        if (classFileName.toLowerCase().endsWith(".class")) {
            classFileName = classFileName.substring(0, classFileName.length() - 6);
        }
        classFileName = classFileName.replace("\\\\", "/").replace('/', '.');
        return classFileName.replace(File.separatorChar, '.');
    }

    public static final class LoadResult {
        private final URLClassLoader classLoader;
        private final Map<File, Class<Plugin>> pluginClasses;

        private LoadResult(URLClassLoader classLoader, Map<File, Class<Plugin>> pluginClasses) {
            this.classLoader = Objects.requireNonNull(classLoader);
            this.pluginClasses = Collections.unmodifiableMap(new LinkedHashMap<>(pluginClasses));
        }

        public URLClassLoader getClassLoader() {
            return classLoader;
        }

        public Map<File, Class<Plugin>> getPluginClasses() {
            return pluginClasses;
        }
    }
}
