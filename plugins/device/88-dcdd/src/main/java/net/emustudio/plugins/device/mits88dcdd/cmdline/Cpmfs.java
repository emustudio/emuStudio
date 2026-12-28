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
package net.emustudio.plugins.device.mits88dcdd.cmdline;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.DriveIO;
import net.emustudio.emulib.io.cpmfs.entry.CpmFile;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/**
 * Commands which work with files in a CP/M disk image.
 */
@Command(name = "cpmfs", aliases = {"cpm"}, description = "CP/M filesystem commands")
public class Cpmfs {
    private static final String CPM_PREFIX = "cpm://";

    @ParentCommand
    Runner runner;

    @Spec
    CommandSpec spec;

    private interface Operation {
        void run(CpmFileSystem cpmfs) throws IOException;
    }

    @Command(header = "Show file content", name = "cat", description = "Prints the file in CP/M disk image")
    public void cat(@Parameters(paramLabel = "FILE", description = "file name in CP/M disk image")
                    String fileName) throws IOException {
        withFileSystem(cpmfs -> output().println(cpmfs.readFile(cpmFile(fileName))), READ);
    }

    @Command(header = "List files", name = "list", aliases = {"ls"}, description = "Prints all valid files in CP/M disk image")
    public void ls() throws IOException {
        withFileSystem(cpmfs -> {
            PrintWriter out = output();
            out.println(CpmFile.getLongHeader());
            cpmfs.listExistingFiles().forEach(file -> out.println(file.toLongString()));
        }, READ);
    }

    @Command(header = "Show files dates", name = "dates", description = "Prints all valid file names in CP/M disk image with dates")
    public void dates() throws IOException {
        withFileSystem(cpmfs -> {
            PrintWriter out = output();
            out.printf("%12s | %16s | %16s | %16s%n", "File name", "Create", "Modify", "Access");
            out.println("-------------+------------------+------------------+-----------------");
            cpmfs.listNativeDates().forEach(out::println);
        }, READ);
    }

    @Command(header = "Copy files", name = "copy", aliases = {"cp"}, description = "Copy a file between CP/M disk image and host")
    public void copy(@Parameters(paramLabel = "SRC_FILE", index = "0", description = "source file (cpm:// prefix if in CP/M disk image)")
                     String src,
                     @Parameters(paramLabel = "DST_FILE", index = "1", description = "destination file (cpm:// prefix if in CP/M disk image); \".\" keeps the name of the source file")
                     String dst) throws IOException {
        boolean srcInCpm = isInCpm(src);
        boolean dstInCpm = isInCpm(dst) || (dst.equals(".") && !srcInCpm);
        if (srcInCpm == dstInCpm) {
            throw new IllegalArgumentException("Either SRC_FILE or DST_FILE must start with cpm:// (or DST_FILE must be a \".\")");
        }
        String realSrc = cpmFile(src);
        if (srcInCpm) {
            Path realDst = Path.of(dst.equals(".") ? realSrc : dst);
            withFileSystem(cpmfs -> Files.write(realDst, cpmfs.readFileBytes(realSrc)), READ);
        } else {
            byte[] content = Files.readAllBytes(Path.of(realSrc));
            String realDst = dst.equals(".") ? Path.of(realSrc).getFileName().toString() : cpmFile(dst);
            withFileSystem(cpmfs -> cpmfs.writeFileBytes(realDst, content), READ, WRITE);
        }
    }

    @Command(header = "Volume information", name = "info", description = "Prints volume information")
    public void info() throws IOException {
        withFileSystem(cpmfs -> {
            PrintWriter out = output();
            out.println(cpmfs.cpmFormat);
            out.println("Disc label: " + cpmfs.getLabel());
            out.println("Number of files: " + cpmfs.listExistingFiles().count());

            List<String> passwords = cpmfs.listPasswords();
            if (!passwords.isEmpty()) {
                out.println("File passwords:");
                passwords.forEach(out::println);
            }
        }, READ);
    }

    @Command(header = "Remove file", name = "remove", aliases = {"rm"}, description = "Remove file from CP/M disk image")
    public void rm(@Parameters(paramLabel = "FILE", description = "file name in CP/M disk image")
                   String fileName) throws IOException {
        withFileSystem(cpmfs -> {
            String name = cpmFile(fileName);
            if (!cpmfs.exists(name)) {
                throw new IOException("File not found: " + name);
            }
            cpmfs.removeFile(name);
        }, READ, WRITE);
    }

    @Command(header = "Format CP/M disk image", name = "format", description = "Creates an empty CP/M disk image")
    public void format() throws IOException {
        CpmFormat cpmFormat = runner.findFormat();
        if (Files.exists(runner.getImageFile())) {
            throw new IOException("File already exists: " + runner.getImageFile());
        }
        DriveIO.format(runner.getImageFile(), cpmFormat);
        output().println(cpmFormat.geometrySummary());
    }

    private void withFileSystem(Operation operation, OpenOption... options) throws IOException {
        CpmFormat cpmFormat = runner.findFormat();
        try (DriveIO driveIO = new DriveIO(runner.getImageFile(), cpmFormat, options)) {
            operation.run(new CpmFileSystem(driveIO));
        }
        output().flush();
    }

    private PrintWriter output() {
        return spec.commandLine().getOut();
    }

    private static boolean isInCpm(String name) {
        return name.toLowerCase(Locale.ENGLISH).startsWith(CPM_PREFIX);
    }

    private static String cpmFile(String name) {
        return isInCpm(name) ? name.substring(CPM_PREFIX.length()) : name;
    }
}
