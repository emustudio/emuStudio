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

import net.emustudio.emulib.plugin.Plugin;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.device.Device;
import net.emustudio.emulib.plugin.memory.Memory;

import java.io.Closeable;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads plugin classes of one computer.
 * <p>
 * Each plugin JAR has a descriptor {@value PluginDescriptor#RESOURCE}, which names the plugin class. All JARs of the
 * computer share one class loader, so plugins can use classes of each other. Its parent offers only the libraries shared
 * with plugins, see {@link SharedLibrariesClassLoader}. The manifest {@code Class-Path} of each JAR is relative to it.
 */
public class PluginLoader implements Closeable {
    private static final Map<PluginDescriptor.Type, Class<? extends Plugin>> PLUGIN_INTERFACES = Map.of(
            PluginDescriptor.Type.COMPILER, Compiler.class,
            PluginDescriptor.Type.CPU, CPU.class,
            PluginDescriptor.Type.MEMORY, Memory.class,
            PluginDescriptor.Type.DEVICE, Device.class
    );

    private final URLClassLoader classLoader;
    private final List<LoadedPlugin> plugins;

    private PluginLoader(URLClassLoader classLoader, List<LoadedPlugin> plugins) {
        this.classLoader = classLoader;
        this.plugins = List.copyOf(plugins);
    }

    /**
     * Reads descriptors of the JARs and loads their plugin classes.
     *
     * @param jars plugin JARs; the same JAR can be given more times
     * @return loader with the plugins in the order of the JARs. It must be closed after the plugins are destroyed.
     * @throws InvalidPluginException if a JAR has no valid descriptor, or its plugin class cannot be loaded
     */
    public static PluginLoader load(List<Path> jars) throws InvalidPluginException {
        return load(jars, PluginLoader.class.getClassLoader());
    }

    static PluginLoader load(List<Path> jars, ClassLoader application) throws InvalidPluginException {
        List<PluginDescriptor> descriptors = new ArrayList<>();
        URL[] urls = new URL[jars.size()];
        for (int i = 0; i < jars.size(); i++) {
            Path jar = jars.get(i).toAbsolutePath().normalize();
            descriptors.add(readDescriptor(jar));
            try {
                urls[i] = jar.toUri().toURL();
            } catch (MalformedURLException e) {
                throw new InvalidPluginException("Invalid plugin file " + jar, e);
            }
        }

        URLClassLoader classLoader = new URLClassLoader(
                "emuStudio-plugins", urls, new SharedLibrariesClassLoader(application)
        );
        try {
            List<LoadedPlugin> plugins = new ArrayList<>();
            for (int i = 0; i < jars.size(); i++) {
                Path jar = jars.get(i);
                PluginDescriptor descriptor = descriptors.get(i);
                plugins.add(new LoadedPlugin(jar, descriptor, loadPluginClass(jar, descriptor, classLoader)));
            }
            return new PluginLoader(classLoader, plugins);
        } catch (InvalidPluginException | RuntimeException e) {
            closeQuietly(classLoader, e);
            throw e;
        }
    }

    /**
     * Creates a loader of plugins whose classes are loaded already.
     *
     * @param plugins plugins
     * @return loader which closes nothing
     */
    static PluginLoader of(List<LoadedPlugin> plugins) {
        return new PluginLoader(new URLClassLoader(new URL[0]), plugins);
    }

    /**
     * Reads the descriptor of a plugin JAR, without loading any class.
     *
     * @param jar plugin JAR
     * @return descriptor
     * @throws InvalidPluginException if the descriptor is missing or invalid; the message names the file and the reason
     */
    public static PluginDescriptor readDescriptor(Path jar) throws InvalidPluginException {
        try {
            return PluginDescriptor.fromJar(jar);
        } catch (IllegalArgumentException e) {
            throw new InvalidPluginException(e.getMessage(), e);
        }
    }

    public List<LoadedPlugin> getPlugins() {
        return plugins;
    }

    @Override
    public void close() throws IOException {
        classLoader.close();
    }

    private static Class<? extends Plugin> loadPluginClass(Path jar, PluginDescriptor descriptor,
                                                           ClassLoader classLoader) throws InvalidPluginException {
        String className = descriptor.getPluginClass();
        Class<?> pluginClass;
        try {
            pluginClass = Class.forName(className, false, classLoader);
        } catch (ClassNotFoundException | LinkageError e) {
            throw new InvalidPluginException("Plugin " + jar + ": cannot load plugin class " + className + ": " + e, e);
        }
        Class<? extends Plugin> pluginInterface = PLUGIN_INTERFACES.get(descriptor.getType());
        if (!pluginInterface.isAssignableFrom(pluginClass)) {
            throw new InvalidPluginException(
                    "Plugin " + jar + ": plugin class " + className + " does not implement " + pluginInterface.getName()
            );
        }
        return pluginClass.asSubclass(Plugin.class);
    }

    private static void closeQuietly(URLClassLoader classLoader, Exception cause) {
        try {
            classLoader.close();
        } catch (IOException e) {
            cause.addSuppressed(e);
        }
    }

    public static final class LoadedPlugin {
        private final Path jar;
        private final PluginDescriptor descriptor;
        private final Class<? extends Plugin> pluginClass;

        LoadedPlugin(Path jar, PluginDescriptor descriptor, Class<? extends Plugin> pluginClass) {
            this.jar = Objects.requireNonNull(jar);
            this.descriptor = Objects.requireNonNull(descriptor);
            this.pluginClass = Objects.requireNonNull(pluginClass);
        }

        public Path getJar() {
            return jar;
        }

        public PluginDescriptor getDescriptor() {
            return descriptor;
        }

        public Class<? extends Plugin> getPluginClass() {
            return pluginClass;
        }
    }
}
