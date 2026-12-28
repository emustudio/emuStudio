/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import java.io.IOException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;

/**
 * Parent of the plugin class loader. Plugins see the Java platform, and from emuStudio only the libraries which are
 * shared with plugins. Other classes of emuStudio are hidden, so a plugin can bundle its own versions of them.
 */
class SharedLibrariesClassLoader extends ClassLoader {
    static final List<String> SHARED_PACKAGES = List.of(
            "net.emustudio.emulib.",
            "org.snakeyaml.engine.",
            "org.jcodec.",
            "org.slf4j.",
            "org.antlr.v4.runtime."
    );

    static {
        registerAsParallelCapable();
    }

    private final ClassLoader application;

    SharedLibrariesClassLoader(ClassLoader application) {
        super("emuStudio-shared", ClassLoader.getPlatformClassLoader());
        this.application = Objects.requireNonNull(application);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (isShared(name)) {
            return application.loadClass(name);
        }
        throw new ClassNotFoundException(name);
    }

    @Override
    protected URL findResource(String name) {
        return isSharedResource(name) ? application.getResource(name) : null;
    }

    @Override
    protected Enumeration<URL> findResources(String name) throws IOException {
        return isSharedResource(name) ? application.getResources(name) : Collections.emptyEnumeration();
    }

    static boolean isShared(String className) {
        return SHARED_PACKAGES.stream().anyMatch(className::startsWith);
    }

    private static boolean isSharedResource(String name) {
        return isShared(name.replace('/', '.'));
    }
}
