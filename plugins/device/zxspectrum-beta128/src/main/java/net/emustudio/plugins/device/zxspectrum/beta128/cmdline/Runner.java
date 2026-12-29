/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.zxspectrum.beta128.cmdline;

import net.emustudio.emulib.plugin.PluginDescriptor;
import net.emustudio.plugins.device.zxspectrum.beta128.DeviceImpl;
import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdDirectory;
import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdFile;
import net.emustudio.plugins.device.zxspectrum.beta128.disk.TrdImage;
import picocli.CommandLine;
import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;

@Command(name = "zxspectrum-beta128", mixinStandardHelpOptions = true, scope = CommandLine.ScopeType.INHERIT,
        versionProvider = Runner.VersionProvider.class,
        description = "Creates and manages TR-DOS disk images (.trd) for Beta 128.")
public class Runner implements Runnable {
    @Spec
    private CommandSpec spec;

    @Option(names = {"-i", "--image"}, required = true, paramLabel = "TRD", description = "TRD disk image")
    private Path image;

    public static void main(String[] args) {
        System.exit(createCommandLine().execute(args));
    }

    static CommandLine createCommandLine() {
        return new CommandLine(new Runner()).setExecutionExceptionHandler((error, command, parsed) -> {
            command.getErr().println(command.getColorScheme().errorText(
                    error.getMessage() == null ? error.toString() : error.getMessage()));
            return command.getCommandSpec().exitCodeOnExecutionException();
        });
    }

    @Override
    public void run() {
        throw new CommandLine.ParameterException(spec.commandLine(), "Choose a TRD subcommand.");
    }

    @Command(name = "create", description = "Create an empty TRD image.")
    public void create(
            @Option(names = "--cylinders", defaultValue = "80", description = "Cylinder count (40 or 80)") int cylinders,
            @Option(names = "--sides", defaultValue = "2", description = "Number of sides (1 or 2)") int sides,
            @Option(names = "--label", defaultValue = "EMU", description = "Disk label (up to 8 characters)") String label)
            throws IOException {
        TrdImage.create(image, cylinders, sides, label);
    }

    @Command(name = "info", description = "Show disk label, geometry and free space.")
    public void info() throws IOException {
        try (TrdImage disk = TrdImage.open(image, false)) {
            TrdDirectory directory = new TrdDirectory(disk);
            out().printf("Disk label: %s%nCylinders: %d%nSides: %d%nFiles: %d%nFree sectors: %d%n",
                    directory.label(), disk.geometry().cylinders, disk.geometry().sides,
                    directory.files().size(), directory.freeSectors());
        }
    }

    @Command(name = "list", aliases = "ls", description = "List live TR-DOS files and their metadata.")
    public void list() throws IOException {
        try (TrdImage disk = TrdImage.open(image, false)) {
            out().printf("%-8s %s %6s %6s %7s%n", "Name", "Type", "Start", "Length", "Sectors");
            for (TrdDirectory.Entry entry : new TrdDirectory(disk).files()) {
                out().printf("%-8s %4s %6d %6d %7d%n", entry.name, entry.type, entry.start, entry.length, entry.sectors);
            }
        }
    }

    @Command(name = "copy-in", description = "Import a Hobeta file, or raw bytes as a CODE file.")
    public void copyIn(
            @Parameters(paramLabel = "SOURCE", description = "Host file") Path source,
            @ArgGroup(exclusive = false) RawImport raw) throws IOException {
        TrdFile file = raw == null ? TrdFile.readHobeta(source) : TrdFile.readCode(source, raw.name, raw.loadAddress);
        try (TrdImage disk = TrdImage.open(image, true)) {
            new TrdDirectory(disk).add(file);
        }
    }

    @Command(name = "copy-out", description = "Export a TR-DOS file in Hobeta format.")
    public void copyOut(
            @Parameters(index = "0", paramLabel = "NAME", description = "Guest filename without its type") String name,
            @Parameters(index = "1", paramLabel = "DESTINATION", description = "Host Hobeta file") Path destination,
            @Option(names = "--type", description = "TR-DOS file type, e.g. C") Character type) throws IOException {
        try (TrdImage disk = TrdImage.open(image, false)) {
            new TrdDirectory(disk).read(name, type).writeHobeta(destination);
        }
    }

    @Command(name = "remove", aliases = "rm", description = "Mark a TR-DOS file deleted.")
    public void remove(
            @Parameters(paramLabel = "NAME", description = "Guest filename without its type") String name,
            @Option(names = "--type", description = "TR-DOS file type, e.g. C") Character type) throws IOException {
        try (TrdImage disk = TrdImage.open(image, true)) {
            new TrdDirectory(disk).remove(name, type);
        }
    }

    private PrintWriter out() {
        return spec.commandLine().getOut();
    }

    static final class RawImport {
        @Option(names = "--name", required = true, description = "Guest filename for a raw CODE file")
        private String name;
        @Option(names = "--load-address", required = true, converter = LoadAddress.class,
                description = "Load address for a raw CODE file (decimal or 0x hexadecimal)")
        private int loadAddress;
    }

    public static final class LoadAddress implements CommandLine.ITypeConverter<Integer> {
        @Override
        public Integer convert(String value) {
            if (value.startsWith("0x") || value.startsWith("0X")) {
                return Integer.parseInt(value.substring(2), 16);
            }
            return Integer.parseInt(value);
        }
    }

    public static final class VersionProvider implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            return new String[]{PluginDescriptor.forClass(DeviceImpl.class).getVersion()};
        }
    }
}
