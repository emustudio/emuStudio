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
package net.emustudio.plugins.device.mits88dcdd;

import net.emustudio.emulib.io.cpmfs.CpmFileSystem;
import net.emustudio.emulib.io.cpmfs.CpmFormat;
import net.emustudio.emulib.io.cpmfs.entry.CpmFile;
import net.emustudio.emulib.plugin.compiler.ByteCode;
import net.emustudio.emulib.plugin.compiler.CompiledProgram;
import net.emustudio.emulib.plugin.compiler.ProgramLoader;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.plugins.device.mits88dcdd.drive.DiskController;
import net.emustudio.plugins.device.mits88dcdd.drive.Drive;
import net.jcip.annotations.ThreadSafe;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Saves a compiled program as a CP/M command (.COM file) to a mounted disk image.
 * <p>
 * A CP/M command is loaded at address 0100h, so the program must start there. Gaps between the blocks of the program
 * are filled with zeros.
 */
@ThreadSafe
public class CpmProgramLoader implements ProgramLoader<ByteCode> {
    static final int TPA_START = 0x100;
    static final String TITLE = "Load to CP/M disk";
    private static final Pattern INVALID_NAME_CHARS = Pattern.compile("[^A-Z0-9$#&@!%'(){}^~`_-]");

    private final DiskController controller;
    private final DcddSettings settings;
    private final CpmFormatCatalog catalog;
    private final Dialogs dialogs;

    public CpmProgramLoader(DiskController controller, DcddSettings settings, CpmFormatCatalog catalog, Dialogs dialogs) {
        this.controller = Objects.requireNonNull(controller);
        this.settings = Objects.requireNonNull(settings);
        this.catalog = Objects.requireNonNull(catalog);
        this.dialogs = Objects.requireNonNull(dialogs);
    }

    @Override
    public boolean canLoad(CompiledProgram<ByteCode> program) {
        Object payload = program.getPayload();
        return (payload instanceof ByteCode) && toComFile((ByteCode) payload).isPresent() && !getWritableDrives().isEmpty();
    }

    @Override
    public void load(CompiledProgram<ByteCode> program) throws IOException {
        byte[] content = toComFile(program.getPayload()).orElseThrow(() -> new IOException(
                "A CP/M command must start at address 0100h and end before 10000h"));

        Optional<Drive> chosenDrive = chooseDrive();
        if (chosenDrive.isEmpty()) {
            return;
        }
        Drive drive = chosenDrive.get();
        Optional<String> answer = dialogs.readString("Name of the file on drive " + drive.getLetter() + ":", TITLE,
                suggestFileName(program.getOutputFile()));
        if (answer.isEmpty() || answer.get().isBlank()) {
            return;
        }
        String fileName = answer.get().strip().toUpperCase(Locale.ENGLISH);
        try {
            CpmFile.checkFileName(fileName);
        } catch (IllegalArgumentException e) {
            throw new IOException(e.getMessage(), e);
        }
        CpmFormat format = catalog.find(settings.getCpmFormat(drive.getIndex()), drive.getSectorSize(), drive.getSectorsPerTrack())
                .orElseThrow(() -> new IOException("No CP/M format is known for drive " + drive.getLetter()
                        + "; select one in the 88-DCDD window"));

        boolean replace = drive.accessCpm(format, false, io -> existsInUserZero(new CpmFileSystem(io), fileName));
        if (replace) {
            Dialogs.Answer replaceAnswer = dialogs.ask("File " + fileName + " exists on drive " + drive.getLetter()
                    + ". Do you want to replace it?", TITLE);
            if (replaceAnswer != Dialogs.Answer.YES) {
                return;
            }
        }
        drive.accessCpm(format, true, io -> {
            CpmFileSystem fileSystem = new CpmFileSystem(io);
            fileSystem.validateDirectory();
            if (replace && existsInUserZero(fileSystem, fileName)) {
                fileSystem.removeFile(0, fileName);
            }
            fileSystem.writeUserZeroFile(fileName, content);
            return null;
        });
        dialogs.showInfo("The program is saved as " + drive.getLetter() + ":" + fileName + ".\n"
                + "Press Ctrl+C in CP/M to log in the changed disk before you write to it.", TITLE);
    }

    /**
     * Converts a program to the content of a .COM file.
     *
     * @param program compiled program
     * @return file content; empty if the program does not start at 0100h or does not fit into 64 KB
     */
    static Optional<byte[]> toComFile(ByteCode program) {
        int start = Integer.MAX_VALUE;
        int end = -1;
        for (ByteCode.Block block : program.getBlocks()) {
            start = Math.min(start, block.getAddress());
            end = Math.max(end, block.getAddress() + block.getData().length);
        }
        if (start != TPA_START || end > 0x10000) {
            return Optional.empty();
        }
        byte[] content = new byte[end - start];
        for (ByteCode.Block block : program.getBlocks()) {
            System.arraycopy(block.getData(), 0, content, block.getAddress() - start, block.getData().length);
        }
        return Optional.of(content);
    }

    private static String suggestFileName(Path outputFile) {
        String name = "";
        if (outputFile != null && outputFile.getFileName() != null) {
            name = outputFile.getFileName().toString();
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                name = name.substring(0, dot);
            }
            name = INVALID_NAME_CHARS.matcher(name.toUpperCase(Locale.ENGLISH)).replaceAll("");
        }
        if (name.isEmpty()) {
            name = "PROGRAM";
        }
        if (name.length() > 8) {
            name = name.substring(0, 8);
        }
        return name + ".COM";
    }

    private Optional<Drive> chooseDrive() throws IOException {
        List<Drive> drives = getWritableDrives();
        if (drives.isEmpty()) {
            throw new IOException("No drive has a writable disk");
        }
        if (drives.size() == 1) {
            return Optional.of(drives.get(0));
        }
        return dialogs.choose("Drive:", TITLE, drives, drives.get(0), drive -> drive.getLetter() + ": "
                + drive.getImage().map(image -> image.getFileName().toString()).orElse(""));
    }

    private List<Drive> getWritableDrives() {
        return controller.getDrives().stream()
                .filter(drive -> drive.isMounted() && !drive.isReadOnly())
                .collect(Collectors.toList());
    }

    private static boolean existsInUserZero(CpmFileSystem fileSystem, String fileName) {
        return fileSystem.listExistingFiles()
                .anyMatch(file -> file.status == 0 && file.getFileName().equalsIgnoreCase(fileName));
    }
}
