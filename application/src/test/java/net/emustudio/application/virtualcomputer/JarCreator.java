/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.virtualcomputer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

public class JarCreator {

    public void createJar(File target, String classEntry, File classFile, String... dependencies) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (dependencies.length > 0) {
            manifest.getMainAttributes().putValue("Plugin-Dependencies", String.join(" ", dependencies));
        }
        try (JarOutputStream jar = new JarOutputStream(new FileOutputStream(target), manifest)) {
            jar.putNextEntry(new JarEntry(classEntry));
            Files.copy(classFile.toPath(), jar);
            jar.closeEntry();
        }
    }
}
