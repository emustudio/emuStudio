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

import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.plugins.device.mits88dcdd.DeviceImpl;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Command line tool for CP/M disk images, started by the script {@code bin/88-dcdd}.
 */
@Command(
        name = "88-dcdd",
        mixinStandardHelpOptions = true,
        versionProvider = Runner.VersionProvider.class,
        description = "88-DCDD Altair floppy disk drive",
        scope = CommandLine.ScopeType.INHERIT,
        subcommands = {Cpmfs.class}
)
public class Runner implements Runnable {
    static final Path CATALOG = Path.of("examples", "altair8800", "cpm-formats.yaml");

    @CommandLine.ArgGroup(multiplicity = "1")
    Exclusive exclusive;

    @Option(names = {"-F", "--format-file"}, description = "file with CP/M disk formats (YAML); default: "
            + "examples/altair8800/cpm-formats.yaml in the working directory or in emuStudio", paramLabel = "FILE")
    Path formatFile;

    @Spec
    CommandSpec spec;

    public static void main(String[] args) {
        System.exit(createCommandLine().execute(args));
    }

    static CommandLine createCommandLine() {
        CommandLine cmdline = new CommandLine(new Runner());
        cmdline.registerConverter(Path.class, Path::of);
        cmdline.setExecutionExceptionHandler((ex, commandLine, parseResult) -> {
            commandLine.getErr().println(commandLine.getColorScheme().errorText(
                    ex.getMessage() == null ? ex.toString() : ex.getMessage()));
            return commandLine.getCommandSpec().exitCodeOnExecutionException();
        });
        return cmdline;
    }

    @Override
    public void run() {
        if (exclusive.listFormats) {
            loadFormats().forEach(format -> spec.commandLine().getOut().println(format.id));
        } else {
            spec.commandLine().usage(spec.commandLine().getOut());
        }
    }

    List<CpmFormat> loadFormats() {
        return CpmFormat.load(formatFile == null ? defaultFormatFile() : formatFile);
    }

    CpmFormat findFormat() {
        String formatId = getImageOptions().formatId;
        return loadFormats().stream()
                .filter(format -> format.id.equals(formatId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown CP/M disk format: " + formatId));
    }

    Path getImageFile() {
        return getImageOptions().imageFile;
    }

    private ImageOptions getImageOptions() {
        if (exclusive.imageOptions == null) {
            throw new CommandLine.ParameterException(spec.commandLine(), "Missing options: --format and --image");
        }
        return exclusive.imageOptions;
    }

    private static Path defaultFormatFile() {
        Path inWorkingDirectory = Path.of(System.getProperty("user.dir")).resolve(CATALOG);
        if (Files.exists(inWorkingDirectory)) {
            return inWorkingDirectory;
        }
        try {
            // The JAR is in <emuStudio>/device
            Path jar = Path.of(Runner.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path emuStudio = jar.toAbsolutePath().getParent().getParent();
            if (emuStudio != null && Files.exists(emuStudio.resolve(CATALOG))) {
                return emuStudio.resolve(CATALOG);
            }
        } catch (URISyntaxException | RuntimeException e) {
            // the code source is not a file
        }
        return inWorkingDirectory;
    }

    public static class VersionProvider implements IVersionProvider {

        @Override
        public String[] getVersion() {
            return new String[]{PluginDescriptor.forClass(DeviceImpl.class).getVersion()};
        }
    }

    static class Exclusive {
        @CommandLine.ArgGroup(exclusive = false, multiplicity = "1")
        ImageOptions imageOptions;

        @Option(names = {"-l", "--list-formats"}, description = "lists available disk format IDs")
        boolean listFormats;
    }

    static class ImageOptions {
        @Option(names = {"-f", "--format"}, description = "disk format ID", required = true, paramLabel = "FORMAT")
        String formatId;

        @Option(names = {"-i", "--image"}, description = "disk image file", required = true, paramLabel = "FILE")
        Path imageFile;
    }
}
