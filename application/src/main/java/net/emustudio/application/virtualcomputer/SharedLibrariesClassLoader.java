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
