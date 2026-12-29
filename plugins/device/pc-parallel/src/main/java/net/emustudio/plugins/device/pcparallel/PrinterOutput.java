/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.pcparallel;

import javax.print.*;
import java.awt.*;
import java.awt.print.PageFormat;
import java.awt.print.Printable;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

final class PrinterOutput {
    private static final Path CUPS_LP = Path.of("/usr/bin/lp");
    private static final DocFlavor RAW_BYTES = DocFlavor.BYTE_ARRAY.AUTOSENSE;
    private static final Charset DOS_CHARSET = Charset.forName("IBM437");
    private static final Font PRINT_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 10);

    private PrinterOutput() {
    }

    static PrintService[] rawQueues() {
        if (Files.isExecutable(CUPS_LP)) return PrintServiceLookup.lookupPrintServices(null, null);
        if (isWindows()) return PrintServiceLookup.lookupPrintServices(RAW_BYTES, null);
        return new PrintService[0];
    }

    static void sendRaw(PrintService queue, byte[] bytes) throws IOException, InterruptedException, PrintException {
        if (Files.isExecutable(CUPS_LP)) {
            sendCupsRaw(queue.getName(), bytes);
        } else if (isWindows()) {
            submitRaw(queue, bytes);
        } else {
            throw new PrintException("No raw print transport is available.");
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    private static void sendCupsRaw(String queue, byte[] bytes) throws IOException, InterruptedException {
        // CUPS can infer document formats for octet-stream. Explicit raw mode bypasses filtering.
        Path spool = Files.createTempFile("emustudio-print-", ".raw");
        try {
            Files.write(spool, bytes);
            Path errorLog = Files.createTempFile("emustudio-print-", ".log");
            try {
                Process job = new ProcessBuilder(CUPS_LP.toString(), "-d", queue, "-o", "raw", "--", spool.toString())
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(errorLog.toFile()).start();
                try {
                    if (!job.waitFor(30, TimeUnit.SECONDS)) {
                        throw new IOException("Raw job submission timed out for " + queue + ".");
                    }
                    if (job.exitValue() != 0) {
                        try (var error = Files.newInputStream(errorLog)) {
                            String detail = new String(error.readNBytes(4096), StandardCharsets.UTF_8).strip();
                            throw new IOException(detail.isEmpty() ? "Raw job rejected by " + queue + "." : detail);
                        }
                    }
                } finally {
                    if (job.isAlive()) job.destroyForcibly();
                }
            } finally {
                Files.deleteIfExists(errorLog);
            }
        } finally {
            Files.deleteIfExists(spool);
        }
    }

    static void submitRaw(PrintService queue, byte[] bytes) throws PrintException {
        if (!queue.isDocFlavorSupported(RAW_BYTES)) {
            throw new PrintException("Queue " + queue.getName() + " does not accept raw bytes.");
        }
        queue.createPrintJob().print(new SimpleDoc(bytes, RAW_BYTES, null), null);
    }

    /**
     * Converts printed bytes to text for the screen. A form feed starts a new line, other control codes are left out.
     *
     * @param afterReturn true if the byte before these was CR. Its new line is already shown, so LF does not add another
     */
    static String screenText(byte[] bytes, boolean afterReturn) {
        int start = (afterReturn && bytes.length > 0 && bytes[0] == '\n') ? 1 : 0;
        return new String(bytes, start, bytes.length - start, DOS_CHARSET)
                .replaceAll("\\r\\n?|\\f", "\n")
                .replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "");
    }

    static Printable text(byte[] bytes) {
        String[] sections = new String(bytes, DOS_CHARSET).split("\\f", -1);
        var layouts = new ConcurrentHashMap<Integer, List<List<String>>>();
        return (graphics, format, pageIndex) -> {
            graphics.setFont(PRINT_FONT);
            var metrics = graphics.getFontMetrics();
            int rows = Math.max(1, (int) (format.getImageableHeight() / metrics.getHeight()));
            int columns = Math.max(1, (int) (format.getImageableWidth() / metrics.charWidth('M')));
            int page = pageIndex;
            for (List<String> lines : layouts.computeIfAbsent(columns, width -> wrapSections(sections, width))) {
                int pageCount = (lines.size() - 1) / rows + 1;
                if (page < pageCount) {
                    drawPage(graphics, format, lines, page * rows, rows);
                    return Printable.PAGE_EXISTS;
                }
                page -= pageCount;
            }
            return Printable.NO_SUCH_PAGE;
        };
    }

    private static List<List<String>> wrapSections(String[] sections, int columns) {
        var wrapped = new ArrayList<List<String>>();
        for (int section = 0; section < sections.length; section++) {
            if (section > 0 && section == sections.length - 1 && sections[section].isEmpty()) break;
            wrapped.add(wrappedLines(sections[section], columns));
        }
        return wrapped;
    }

    private static List<String> wrappedLines(String section, int columns) {
        var lines = new ArrayList<String>();
        for (String line : section.split("\\r\\n|\\r|\\n", -1)) {
            var text = new StringBuilder();
            for (int i = 0; i < line.length(); i++) {
                char character = line.charAt(i);
                if (character == '\t') {
                    text.append(" ".repeat(8 - text.length() % 8));
                } else if (!Character.isISOControl(character)) {
                    text.append(character);
                }
            }
            if (text.length() == 0) lines.add("");
            for (int offset = 0; offset < text.length(); offset += columns) {
                lines.add(text.substring(offset, Math.min(offset + columns, text.length())));
            }
        }
        return lines;
    }

    private static void drawPage(Graphics graphics, PageFormat format, List<String> lines, int first, int rows) {
        var metrics = graphics.getFontMetrics();
        int x = (int) format.getImageableX();
        int y = (int) format.getImageableY() + metrics.getAscent();
        for (int line = first; line < Math.min(first + rows, lines.size()); line++) {
            graphics.drawString(lines.get(line), x, y);
            y += metrics.getHeight();
        }
    }
}
