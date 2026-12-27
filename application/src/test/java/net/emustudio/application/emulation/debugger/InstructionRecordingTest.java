/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.cpu.DecodedInstruction;
import net.emustudio.emulib.plugin.debugger.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class InstructionRecordingTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private static StepView oversizedSummary() {
        return new TestSteps("test", StepView.AccessFormat.BYTE).build("x".repeat(65537), "", OptionalInt.empty());
    }

    /** Records the steps the body runs, as a CPU plugin does. */
    private static List<StepView> record(DebuggingSupport support, Runnable body) throws Exception {
        List<StepView> views = new ArrayList<>();
        Debugging.Observer observer = new Debugging.Observer() {
            @Override public boolean beforeStep() { return false; }

            @Override
            public boolean afterStep(Debugging.Step step) {
                step.capture().ifPresent(views::add);
                return false;
            }
        };
        try (AutoCloseable ignored = support.observe(observer, Debugging.Capture.FULL)) {
            body.run();
        }
        return views;
    }

    private static List<InstructionRecording.Event> read(RecordingFile file) throws IOException {
        List<InstructionRecording.Event> events = new ArrayList<>();
        for (long page = InstructionRecording.FIRST_PAGE; page >= 0; ) {
            InstructionRecording.Page next = file.page(page);
            events.addAll(next.events);
            page = next.next;
        }
        return events;
    }

    private static InstructionRecording.Event instruction(long sequence, int address) {
        return new InstructionRecording.Event(sequence, true,
                new TestSteps("test", StepView.AccessFormat.BYTE).build("NOP", "00", OptionalInt.of(address)));
    }

    @Test
    public void packedFramesRoundTripWithDerivedRegistersAndOrderedAccesses() throws Exception {
        DebuggingSupport support = new DebuggingSupport("8080", StepView.AccessFormat.BYTE, null);
        AtomicInteger b = new AtomicInteger(1);
        support.register("B", 1, b::get);
        support.register("C", 1, () -> 2);
        support.registerPair("BC", "B", "C");
        support.register("SP", 2, () -> 0xFFFF);
        List<StepView> views = record(support, () -> {
            support.begin(0x100);
            b.set(2);
            support.access(0x1234, 0xFF, true);
            support.access(0x1234, 0xFF, false);
            support.describe(DecodedInstruction.of(0x100, 1, "INR B", "04"));
            support.end(true, 0x101);
            b.set(0);
            // Later steps reuse the capture buffer; they must not change the first view.
            for (int i = 0; i < 2000; i++) {
                support.begin(0x100);
                support.access(0, 0, false);
                support.describe(DecodedInstruction.of(0x100, 1, "INR B", "04"));
                support.end(true, 0x101);
            }
        });
        StepView view = views.get(0);
        assertEquals(2001, views.size());
        assertEquals("258", view.rows.get(3).before);
        InstructionRecording.Event first = new InstructionRecording.Event(1, true, view);
        InstructionRecording.Event second = new InstructionRecording.Event(2, false, view);
        Path path = temporary.getRoot().toPath().resolve("packed.emutrace");
        RecordingFile.write(path, "8080", List.of(first, second));
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);
        assertTrue(opened.complete());
        StepView restored = events.get(0).view;
        assertEquals("INR B", restored.summary);
        assertEquals("8080:INR B:04", restored.foldKey);
        assertEquals(view.foldKey, restored.foldKey);
        assertEquals(OptionalInt.of(0x100), restored.programLocation);
        assertEquals("04", restored.rows.get(0).after);
        assertEquals("BC", restored.rows.get(3).label);
        assertEquals("258", restored.rows.get(3).before);
        assertEquals("514", restored.rows.get(3).after);
        assertEquals("65535", restored.rows.get(4).after);
        assertEquals("Write @1234", restored.rows.get(5).label);
        assertEquals("255", restored.rows.get(5).after);
        assertEquals("Read @1234", restored.rows.get(6).label);
        assertEquals("8080/write/4660", restored.rows.get(6).tag);
        assertEquals(1L, InstructionRecording.resolveEvent(events, 2, restored.rows.get(6).tag).orElseThrow());
        assertFalse(events.get(1).completed);
    }

    @Test
    public void packedFramesPreserveWideAddressesSignedWordsAndTapeValues() throws Exception {
        StepView wide = new TestSteps("BrainDuck", StepView.AccessFormat.WIDE_BYTE)
                .access(0x10002, 255, true)
                .build(".", "", OptionalInt.of(0x10000));
        StepView word = new TestSteps("RASP", StepView.AccessFormat.WORD)
                .access(-4, Integer.MIN_VALUE, true)
                .build("STORE", "", OptionalInt.of(0));
        String text = "λ".repeat(9_000);
        StepView tape = new TestSteps("RAM", List.of("input", "storage"))
                .symbol("R0", 25, "25")
                .tape("storage", 2, -12, text, true)
                .tape("input", 2, text, text, false)
                .build("READ", "", OptionalInt.of(1));

        Path path = temporary.getRoot().toPath().resolve("packed-values.emutrace");
        RecordingFile.write(path, "test",
                List.of(new InstructionRecording.Event(1, true, wide), new InstructionRecording.Event(2, true, word),
                        new InstructionRecording.Event(3, true, tape)));
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);
        assertTrue(opened.complete());
        assertEquals("Write @10002", events.get(0).view.rows.get(1).label);
        assertEquals("255", events.get(0).view.rows.get(1).after);
        assertEquals("BrainDuck/write/65538", events.get(0).view.rows.get(1).tag);
        assertEquals("Write @-004", events.get(1).view.rows.get(1).label);
        assertEquals(Integer.toString(Integer.MIN_VALUE), events.get(1).view.rows.get(1).after);
        assertEquals("RASP/write/-4", events.get(1).view.rows.get(1).tag);
        assertEquals(1L, InstructionRecording.resolveEvent(events, 4, "BrainDuck/write/65538").orElseThrow());
        assertEquals(2L, InstructionRecording.resolveEvent(events, 4, "RASP/write/-4").orElseThrow());
        List<StepView.Row> rows = events.get(2).view.rows;
        assertEquals("25", rows.get(1).before);
        assertEquals("25", rows.get(1).after);
        assertTrue(rows.get(1).changed);
        assertEquals("Write storage[2]", rows.get(2).label);
        assertEquals("-12", rows.get(2).before);
        assertEquals(text, rows.get(2).after);
        assertTrue(rows.get(2).changed);
        assertEquals("Read input[2]", rows.get(3).label);
        assertEquals(text, rows.get(3).before);
        assertFalse(rows.get(3).changed);
        assertEquals(3L, InstructionRecording.resolveEvent(events, 4, "RAM/storage/write/2").orElseThrow());
        assertEquals("RAM/input/write/2", rows.get(3).tag);
        assertTrue(InstructionRecording.resolveEvent(events, 4, rows.get(3).tag).isEmpty());
    }

    @Test
    public void otherFormatVersionsAreRejected() throws Exception {
        Path path = temporary.getRoot().toPath().resolve("version-four.emutrace");
        InstructionRecording.Event event = instruction(1, 0x10);
        RecordingFile.write(path, "RAM", List.of(event));
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            file.seek(Integer.BYTES);
            file.writeInt(4);
        }
        IOException failure = assertThrows(IOException.class, () -> new RecordingFile(path));

        assertEquals("Invalid or incomplete recording header", failure.getMessage());
    }

    @Test
    public void pagesPreserveRetainedOrderAfterWrapAndStartingAnotherRecording() throws Exception {
        try (InstructionRecording recording = new InstructionRecording(true, () -> "RAM", () -> 256)) {
            recording.start(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 300, null));
            InstructionRecording.Recording first = recording.recordings().get(0);
            for (int i = 0; i < 400; i++) recording.capture(true, Optional.of(instruction(i + 1, 0).view));

            recording.start(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 1, null));
            assertEquals(2, recording.recordings().size());
            assertSame(first, recording.recordings().get(0));
            InstructionRecording.Page latest = recording.page(first, InstructionRecording.LATEST_PAGE);
            InstructionRecording.Page older = recording.page(first, latest.previous);
            assertEquals(101L, older.events.get(0).sequence);
            assertEquals(250L, older.events.get(older.events.size() - 1).sequence);
            assertEquals(251L, latest.events.get(0).sequence);
            assertEquals(400L, latest.events.get(latest.events.size() - 1).sequence);
            assertEquals(latest.start, older.next);
            assertEquals(-1, older.previous);
            assertEquals(-1, latest.next);
        }
    }

    @Test
    public void continuousRecordingPagesTheFileAndHonorsRangeAndPause() throws Exception {
        Path path = temporary.getRoot().toPath().resolve("continuous.emutrace");
        InstructionRecording recording = new InstructionRecording(true, () -> "RAM", () -> 256);
        InstructionRecording.Recording saved;
        try (recording) {
            recording.prepare(path, new InstructionRecording.AddressRange(10, 20));
            saved = recording.recordings().get(0);
            assertTrue(saved.isPending());
            assertFalse(recording.isRecording());
            assertFalse(Files.exists(path));
            recording.startPrepared(saved);
            assertTrue(recording.isRecording());
            recording.capture(true, Optional.of(instruction(1, 0).view));
            recording.setPaused(true);
            recording.capture(true, Optional.of(instruction(1, 10).view));
            recording.setPaused(false);
            for (int i = 0; i < 251; i++) recording.capture(true, Optional.of(instruction(1, 20).view));
        }
        assertTrue(saved.isComplete());
        InstructionRecording.Page latest = recording.page(saved, InstructionRecording.LATEST_PAGE);
        assertEquals(253L, latest.events.get(0).sequence);
        assertEquals(3L, recording.page(saved, latest.previous).events.get(0).sequence);
        RecordingFile opened = new RecordingFile(path);
        assertEquals(251, read(opened).size());
        assertTrue(opened.complete());
        try (InstructionRecording library = new InstructionRecording(false, () -> "Other CPU", () -> 0)) {
            library.open(path);
            InstructionRecording.Recording reopened = library.recordings().get(0);
            assertTrue(reopened.isComplete());
            assertFalse(library.isRecording());
            InstructionRecording.Page reopenedLatest = library.page(reopened, InstructionRecording.LATEST_PAGE);
            assertEquals(253L, reopenedLatest.events.get(0).sequence);
            assertEquals(3L, library.page(reopened, reopenedLatest.previous).events.get(0).sequence);
            Path copy = path.resolveSibling("copy.emutrace");
            library.save(reopened, copy);
            assertArrayEquals(Files.readAllBytes(path), Files.readAllBytes(copy));
        }
    }

    @Test
    public void queuedFileRejectsOversizedEventAndKeepsReadablePrefix() throws Exception {
        Path path = temporary.getRoot().toPath().resolve("incomplete.emutrace");
        InstructionRecording recording = new InstructionRecording(true, () -> "RAM", () -> 256);
        InstructionRecording.Recording saved;
        try (recording) {
            recording.prepare(path, null);
            saved = recording.recordings().get(0);
            recording.startPrepared(saved);
            recording.capture(true, Optional.empty());
            recording.capture(true, Optional.of(instruction(1, 0x10).view));
            recording.capture(true, Optional.of(oversizedSummary()));
            recording.capture(true, Optional.of(instruction(1, 0x30).view));

            assertFalse(recording.requiresFullCapture());
            assertTrue(saved.error().startsWith("Incomplete recording"));
        }
        assertTrue(saved.isFileFinished());
        assertFalse(saved.isComplete());
        assertEquals(2L, recording.page(saved, 0).events.get(0).sequence);
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);
        assertEquals(1, events.size());
        assertEquals(2L, events.get(0).sequence);
        assertFalse(opened.complete());
    }

    @Test
    public void failedFileStartPreservesActiveMemoryRecording() throws Exception {
        Path existing = temporary.newFile("keep.emutrace").toPath();
        Files.writeString(existing, "keep existing recording");
        try (InstructionRecording recording = new InstructionRecording(true, () -> "RAM", () -> 256)) {
            recording.start(new InstructionRecording.Options(InstructionRecording.Mode.LAST, 2, null));
            InstructionRecording.Recording memory = recording.recordings().get(0);
            recording.capture(true, Optional.of(instruction(1, 0x10).view));
            recording.prepare(existing, null);
            InstructionRecording.Recording file = recording.recordings().get(1);

            assertThrows(IOException.class, () -> recording.startPrepared(file));

            assertTrue(recording.isRecording());
            assertTrue(file.isPending());
            assertEquals("keep existing recording", Files.readString(existing));
            recording.capture(true, Optional.of(instruction(1, 0x20).view));
            assertEquals(2, recording.page(memory, InstructionRecording.LATEST_PAGE).events.size());
        }
    }

    @Test
    public void memoryCaptureRetainsEventsBeyondBinaryEncodingLimits() throws Exception {
        Path dir = temporary.getRoot().toPath();
        StepView oversized = oversizedSummary();
        try (InstructionRecording recording = new InstructionRecording(true, () -> "RAM", () -> 256)) {
            recording.start(new InstructionRecording.Options(InstructionRecording.Mode.FIRST, 2, null));
            recording.capture(true, Optional.of(oversized));
            assertTrue(recording.isRecording());
            recording.capture(true, Optional.of(instruction(1, 0x20).view));

            InstructionRecording.Recording memory = recording.recordings().get(0);
            assertTrue(memory.isComplete());
            assertThrows(IOException.class, () -> recording.save(memory, dir.resolve("oversized.emutrace")));
            List<InstructionRecording.Event> events = recording.page(memory, InstructionRecording.FIRST_PAGE).events;
            assertEquals(2, events.size());
            assertSame(oversized, events.get(0).view);
        }
    }

    @Test
    public void savedStepRetainsSymbolicValuesGroupsChangesNavigationAndFailureState() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("failed-write.emutrace");
        StepView view = new TestSteps("Abstract RAM", List.of("input"))
                .symbol("Mode", "symbolic", "symbolic")
                .tape("input", 3, "hello", "world", true)
                .build("STORE input", "store/input", OptionalInt.of(0x1234));
        InstructionRecording.Event failed = new InstructionRecording.Event(7, false, view);

        RecordingFile.write(recording, "Abstract RAM", List.of(failed));

        RecordingFile opened = new RecordingFile(recording);
        assertTrue(opened.complete());
        List<InstructionRecording.Event> page = read(opened);
        assertEquals(1, page.size());
        InstructionRecording.Event restored = page.get(0);
        assertEquals(7, restored.sequence);
        assertFalse(restored.completed);
        assertEquals("STORE input", restored.view.summary);
        assertEquals("Abstract RAM:STORE input:store/input", restored.view.foldKey);
        assertEquals(0x1234, restored.view.programLocation.getAsInt());
        assertEquals(3, restored.view.rows.size());
        StepView.Row encoding = restored.view.rows.get(0);
        assertEquals("Instruction", encoding.group);
        assertEquals("store/input", encoding.after);
        StepView.Row mode = restored.view.rows.get(1);
        assertEquals("State", mode.group);
        assertEquals("symbolic", mode.after);
        assertFalse(mode.changed);
        assertNull(mode.tag);
        StepView.Row cell = restored.view.rows.get(2);
        assertEquals("Tape", cell.group);
        assertEquals("Write input[3]", cell.label);
        assertEquals("hello", cell.before);
        assertEquals("world", cell.after);
        assertTrue(cell.changed);
        assertTrue(cell.write);
        assertEquals("Abstract RAM/input/write/3", cell.tag);
        assertTrue(restored.view.hasWrite(cell.tag));
    }

    @Test
    public void measuredSizesMatchFileFramesForAsciiUnicodeAndMalformedSurrogates() throws Exception {
        for (String text : List.of("", "ASCII\0", "é", "€", "\uD83D\uDE42", "\uD800", "\uDC00", "A\uD800B")) {
            StepView view = new TestSteps("8080", List.of("tape"))
                    .symbol("Value", "", text)
                    .tape("tape", 0, text, text, true)
                    .build(text, text, OptionalInt.of(0));
            InstructionRecording.Event event = new InstructionRecording.Event(1, true, view);
            int size = RecordingFile.sizeOf(event);
            Path file = temporary.newFolder().toPath().resolve("utf8.emutrace");

            RecordingFile.write(file, "8080", List.of(event));

            // Header: 16 bytes; event framing: 13; completion footer: 17.
            assertEquals(size + 46L, Files.size(file));
            RecordingFile opened = new RecordingFile(file);
            InstructionRecording.Event restored = read(opened).get(0);
            assertEquals(size, RecordingFile.sizeOf(new InstructionRecording.Event(1, true, restored.view)));
            String decoded = new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            assertEquals(decoded, restored.view.summary);
            assertEquals(decoded, restored.view.rows.get(0).after);
            assertEquals(decoded, restored.view.rows.get(1).after);
            assertEquals(decoded, restored.view.rows.get(2).after);
            assertTrue(opened.complete());
        }
    }

    @Test
    public void emptyRecordingBecomesCompleteAfterReadingItsFooter() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("empty.emutrace");
        RecordingFile.write(recording, "RAM", List.of());

        RecordingFile opened = new RecordingFile(recording);
        assertTrue(read(opened).isEmpty());
        assertTrue(opened.complete());
        assertEquals("", opened.error());
    }

    @Test
    public void missingFooterPreservesReadableInstructionsButReportsIncompleteRecording() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("missing-footer.emutrace");
        RecordingFile.write(recording, "RAM",
                List.of(instruction(1, 0x10), instruction(2, 0x20)));
        try (RandomAccessFile file = new RandomAccessFile(recording.toFile(), "rw")) {
            // Remove only the completion marker and its two long counters.
            file.setLength(file.length() - 17);
        }

        RecordingFile opened = new RecordingFile(recording);
        assertEquals(2, read(opened).size());
        assertFalse(opened.complete());
        assertTrue(opened.error().contains("Incomplete recording"));
        assertTrue(opened.error().contains("after 2 instructions"));
    }

    @Test
    public void truncatedLastInstructionDoesNotHideEarlierCompleteInstructions() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("truncated-event.emutrace");
        RecordingFile.write(recording, "RAM",
                List.of(instruction(1, 0x10), instruction(2, 0x20)));
        try (RandomAccessFile file = new RandomAccessFile(recording.toFile(), "rw")) {
            // Remove footer and the final instruction's access-count field.
            file.setLength(file.length() - 21);
        }

        RecordingFile opened = new RecordingFile(recording);
        List<InstructionRecording.Event> readable = read(opened);

        assertEquals(1, readable.size());
        assertEquals(1, readable.get(0).sequence);
        assertFalse(opened.complete());
        assertTrue(opened.error().contains("after 1 instructions"));
    }

    @Test
    public void incorrectFooterCountersAreReportedAsInvalid() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("bad-footer.emutrace");
        RecordingFile.write(recording, "RAM",
                List.of(instruction(1, 0x10)));
        try (RandomAccessFile file = new RandomAccessFile(recording.toFile(), "rw")) {
            file.seek(file.length() - 16);
            file.writeLong(2);
        }

        IOException failure = assertThrows(IOException.class, () -> new RecordingFile(recording));

        assertTrue(failure.getMessage().contains("footer does not match"));
    }

    @Test
    public void truncatedHeaderIsRejectedWhenOpening() throws Exception {
        Path recording = temporary.newFile("bad-header.emutrace").toPath();
        Files.write(recording, new byte[]{0x45, 0x4d});

        IOException failure = assertThrows(IOException.class, () -> new RecordingFile(recording));

        assertEquals("Invalid or incomplete recording header", failure.getMessage());
    }

    @Test
    public void repeatedSequenceFailsWriterAndLeavesReadablePrefixIncomplete() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("duplicate-sequence.emutrace");
        try (RecordingFile.Writer writer = new RecordingFile.Writer(recording, "RAM")) {
            writer.append(instruction(4, 0x10));

            IOException duplicate = assertThrows(IOException.class, () -> writer.append(instruction(4, 0x20)));
            IOException failedWriter = assertThrows(IOException.class, () -> writer.append(instruction(5, 0x30)));

            assertTrue(duplicate.getMessage().contains("sequence is not increasing"));
            assertEquals("Recording is closed or failed", failedWriter.getMessage());
        }
        RecordingFile opened = new RecordingFile(recording);
        assertEquals(1, read(opened).size());
        assertFalse(opened.complete());
    }

    @Test
    public void closingWriterTwiceDoesNotAddAnotherFooterAndPreventsFurtherAppends() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("closed.emutrace");
        RecordingFile.Writer writer = new RecordingFile.Writer(recording, "RAM");
        writer.close();

        writer.close();
        assertThrows(IOException.class, () -> writer.append(instruction(1, 0x10)));

        RecordingFile opened = new RecordingFile(recording);
        assertTrue(read(opened).isEmpty());
        assertTrue(opened.complete());
    }

    @Test
    public void writerNeverOverwritesAnExistingFile() throws Exception {
        Path recording = temporary.newFile("existing.emutrace").toPath();
        Files.writeString(recording, "keep this recording");

        assertThrows(IOException.class, () -> new RecordingFile.Writer(recording, "RAM"));

        assertEquals("keep this recording", Files.readString(recording));
    }

    @Test
    public void outputFailureOnCloseIsPropagatedAndStreamIsClosed() throws Exception {
        FailingOutputStream output = new FailingOutputStream();
        RecordingFile.Writer writer = new RecordingFile.Writer(output, "RAM");
        writer.append(instruction(1, 0x10));
        output.failWrites = true;

        IOException failure = assertThrows(IOException.class, writer::close);

        assertEquals("disk full", failure.getMessage());
        assertTrue(output.closed);
    }

    @Test
    public void abortKeepsCompleteEventsButNeverWritesACompletionFooter() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("capture-failed.emutrace");
        RecordingFile.Writer writer = new RecordingFile.Writer(recording, "RAM");
        writer.append(instruction(1, 0));

        writer.abort();
        writer.close();

        RecordingFile opened = new RecordingFile(recording);
        assertEquals(1, read(opened).size());
        assertFalse(opened.complete());
        assertTrue(opened.error().contains("Incomplete recording"));
    }

    @Test
    public void missingOrOversizedProcessorIsRejectedBeforeCreatingTheFile() {
        Path recording = temporary.getRoot().toPath().resolve("processor.emutrace");

        assertThrows(IllegalArgumentException.class, () -> RecordingFile.write(recording, " ", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> RecordingFile.write(recording, "a".repeat(65536 + 1), List.of()));

        assertFalse(Files.exists(recording));
    }

    @Test
    public void interruptedOpenCanBeRetried() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("interrupted.emutrace");
        RecordingFile.write(recording, "RAM",
                List.of(instruction(1, 0x10)));

        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> new RecordingFile(recording));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        RecordingFile opened = new RecordingFile(recording);
        assertEquals(1, read(opened).size());
        assertTrue(opened.complete());
    }

    @Test
    public void offlineNavigationUsesTheOwningOrdinalAndOpaqueTags() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("navigation.emutrace");
        StepView store = new TestSteps("symbol", List.of("current"))
                .tape("current", 0, "one", "two", true)
                .build("STORE", "same", OptionalInt.empty());
        RecordingFile.write(recording, "Uninstalled symbolic machine", List.of(
                new InstructionRecording.Event(10, true, store),
                new InstructionRecording.Event(11, true, store)));

        RecordingFile opened = new RecordingFile(recording);
        List<InstructionRecording.Event> events = read(opened);
        String tag = events.get(1).view.rows.get(1).tag;
        assertEquals("symbol/current/write/0", tag);
        assertEquals(10, InstructionRecording.resolveEvent(events, 11, tag).getAsLong());
        assertTrue(InstructionRecording.resolveEvent(events, 10, tag).isEmpty());
        assertTrue(InstructionRecording.resolveEvent(events, 11, "other/tag").isEmpty());
        assertTrue(InstructionRecording.resolveEvent(events, 11, "other/current/write/0").isEmpty());
    }

    @Test
    public void oversizedEventFailsBeforeWritingAnUnboundedRecord() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("oversized.emutrace");
        // The packed step fits its own limit; the summary pushes the whole event over the file's limit.
        InstructionRecording.Event event = new InstructionRecording.Event(1, true, largeStep("€".repeat(65536), 42));
        try (RecordingFile.Writer writer = new RecordingFile.Writer(recording, "RAM")) {
            IOException failure = assertThrows(IOException.class, () -> writer.append(event));
            assertTrue(failure.getMessage().contains("byte limit"));
        }
        assertTrue(Files.size(recording) < 1024);
        RecordingFile opened = new RecordingFile(recording);
        assertTrue(read(opened).isEmpty());
        assertFalse(opened.complete());
    }

    /** A step that reads a large value from tape cells; each copy of the value takes 192 KiB. */
    private static StepView largeStep(String summary, int reads) {
        String value = "€".repeat(65536);
        TestSteps steps = new TestSteps("test", List.of("tape"));
        for (int i = 0; i < reads; i++) steps.tape("tape", i, value, value, false);
        return steps.build(summary, "", OptionalInt.empty());
    }

    @Test
    public void oversizedEncodedRecordIsRejectedBeforeAllocatingItsPayload() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("bad-size.emutrace");
        RecordingFile.write(recording, "RAM", List.of(instruction(1, 0)));
        try (RandomAccessFile file = new RandomAccessFile(recording.toFile(), "rw")) {
            file.seek(8);
            file.skipBytes(4 + 3); // Length-prefixed processor text.
            file.skipBytes(1 + 8); // Event marker and sequence.
            file.writeInt(Integer.MAX_VALUE);
        }

        IOException failure = assertThrows(IOException.class, () -> new RecordingFile(recording));
        assertTrue(failure.getMessage().contains("event bytes"));
    }

    @Test
    public void unpackedEventMarkerIsRejected() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("unpacked-event.emutrace");
        RecordingFile.write(recording, "RAM", List.of(instruction(1, 0)));
        try (RandomAccessFile file = new RandomAccessFile(recording.toFile(), "rw")) {
            file.seek(8);
            file.skipBytes(4 + 3); // Length-prefixed processor text.
            file.writeByte(1); // Marker of the former unpacked row events.
        }

        IOException failure = assertThrows(IOException.class, () -> new RecordingFile(recording));
        assertEquals("Invalid or unsupported recording event marker", failure.getMessage());
    }

    @Test
    public void codecRejectsOversizedTextAndInvalidLocationsFromLiveCapture() throws Exception {
        InstructionRecording.Event text = new InstructionRecording.Event(1, true, oversizedSummary());
        DebuggingSupport support = new DebuggingSupport("test", StepView.AccessFormat.BYTE, null);
        StepView negative = record(support, () -> {
            support.begin(-1);
            support.end(false, 0);
        }).get(0);
        assertEquals(OptionalInt.of(-1), negative.programLocation);
        InstructionRecording.Event location = new InstructionRecording.Event(1, true, negative);

        assertThrows(IOException.class, () -> RecordingFile.sizeOf(text));
        assertThrows(IOException.class, () -> RecordingFile.sizeOf(location));
    }

    @Test
    public void pageByteLimitAppliesEvenWhenTheRequestedCountIsLarge() throws Exception {
        Path recording = temporary.getRoot().toPath().resolve("large-pages.emutrace");
        // About 6 MiB per step: two steps fit in a 16 MiB page, three do not.
        StepView view = largeStep("Large step", 32);
        try (RecordingFile.Writer writer = new RecordingFile.Writer(recording, "RAM")) {
            for (int i = 1; i <= 6; i++) writer.append(new InstructionRecording.Event(i, true, view));
        }

        RecordingFile opened = new RecordingFile(recording);
        assertEquals(2, opened.page(InstructionRecording.FIRST_PAGE).events.size());
        InstructionRecording.Page latest = opened.page(InstructionRecording.LATEST_PAGE);
        assertEquals(3, latest.number);
        assertEquals(2, latest.events.size());
        assertEquals(6, latest.events.get(1).sequence);
        assertTrue(opened.complete());
    }

    private static final class FailingOutputStream extends OutputStream {
        private boolean failWrites;
        private boolean closed;

        @Override
        public void write(int value) throws IOException {
            if (failWrites) throw new IOException("disk full");
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
