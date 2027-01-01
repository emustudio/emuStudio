/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.asm.visitors;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.IncludeResolver;
import net.emustudio.plugins.compiler.asm.ast.Node;
import net.emustudio.plugins.compiler.asm.ast.data.DataIncbin;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

public final class AssemblyInput {
    private final IncludeResolver includes;

    AssemblyInput(IncludeResolver includes) {
        this.includes = includes;
    }

    public static Path resolveSourcePath(Path sourceFile, String filename) {
        Path target = Path.of(filename);
        if (target.isAbsolute()) {
            return target;
        }
        String relative = filename.replace('\\', File.separatorChar).replace('/', File.separatorChar);
        return sourceFile.toAbsolutePath().resolveSibling(relative).normalize();
    }

    /**
     * @param angle true if the name is in angle brackets; then the search folders go before the folder of the source file
     * @return the found file; if there is none, the file beside the source file, so that reading it reports the error
     */
    Path resolve(Path sourcePath, String filename, boolean angle) {
        Optional<Path> found = angle
                ? includes.findInSearchFolders(filename).or(() -> includes.find(sourcePath, filename))
                : includes.find(sourcePath, filename);
        return found.orElseGet(() -> resolveSourcePath(sourcePath, filename));
    }

    byte[] readBinary(Path sourcePath, DataIncbin node, int offset, Integer length, Set<Path> inputFiles) {
        try {
            Path path = resolve(sourcePath, node.filename, node.angle);
            byte[] data = readSlice(node, offset, length, path);
            inputFiles.add(path);
            return data;
        } catch (ArithmeticException e) {
            throw new CompileException("Invalid binary slice: " + node.filename, node.position, e);
        } catch (IOException | InvalidPathException e) {
            throw readFailure(node, node.filename, e);
        }
    }

    static CompileException readFailure(Node node, String filename, Exception cause) {
        String reason = cause instanceof NoSuchFileException ? "it does not exist" : cause.getMessage();
        return new CompileException("Could not read file: " + filename + " (" + reason + ")", node.position, cause);
    }

    private byte[] readSlice(DataIncbin node, int offset, Integer length, Path path) throws IOException {
        try (SeekableByteChannel input = Files.newByteChannel(path)) {
            long fileSize = input.size();
            long first = offset < 0 ? fileSize + offset : offset;
            long last = length == null || length == Integer.MAX_VALUE ? fileSize
                    : (length < 0 ? fileSize + length : Math.addExact(first, length));
            if (first < 0 || last < first || last > fileSize) {
                throw new CompileException("Invalid binary slice: " + node.filename, node.position);
            }
            long size = last - first;
            if (size > 0x10000L) {
                throw new CompileException("Emission exceeds address 0xFFFF", node.position);
            }
            ByteBuffer bytes = ByteBuffer.allocate((int) size);
            input.position(first);
            while (bytes.hasRemaining()) {
                if (input.read(bytes) < 0) {
                    throw new IOException("unexpected end of file");
                }
            }
            return bytes.array();
        }
    }
}
