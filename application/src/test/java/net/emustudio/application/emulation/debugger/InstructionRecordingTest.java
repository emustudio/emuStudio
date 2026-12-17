/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.plugin.debugger.NavLink;
import net.emustudio.emulib.plugin.debugger.PackedCapture;
import net.emustudio.emulib.plugin.debugger.PackedStep;
import net.emustudio.emulib.plugin.debugger.StepView;
import net.emustudio.emulib.plugin.debugger.ViewRow;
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
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static java.util.Collections.nCopies;
import static net.emustudio.application.emulation.debugger.InstructionRecording.FIRST_PAGE;
import static net.emustudio.application.emulation.debugger.InstructionRecording.LATEST_PAGE;
import static net.emustudio.application.emulation.debugger.InstructionRecording.Mode.FIRST;
import static net.emustudio.application.emulation.debugger.InstructionRecording.Mode.LAST;
import static org.junit.Assert.*;

public class InstructionRecordingTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void packedFramesRoundTripWithDerivedRegistersAndOrderedAccesses() throws Exception {
        PackedCapture capture = new PackedCapture("8080", PackedStep.AccessFormat.BYTE);
        AtomicInteger b = new AtomicInteger(1);
        capture.register("B", 1, b::get);
        capture.register("C", 1, () -> 2);
        capture.registerPair("BC", "B", "C");
        capture.register("SP", 2, () -> 0xFFFF);
        capture.before();
        b.set(2);
        capture.access(0x1234, 0xFF, true);
        capture.access(0x1234, 0xFF, false);
        StepView view = capture.after(0x100, true, "INR B", "04");
        // Later captures reuse the capture buffers.
        capture.clearAccesses();
        capture.access(0, 0, false);
        b.set(0);
        for (int i = 0; i < 2000; i++) {
            capture.before();
            capture.after(0x100, true, "INR B", "04");
        }
        Path path = file("packed.emutrace");

        RecordingFile.write(path, "8080", List.of(
                new InstructionRecording.Event(1, true, view), new InstructionRecording.Event(2, false, view)));
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);

        assertEquals("258", view.rows.get(3).before);
        assertTrue(opened.complete());
        StepView restored = events.get(0).view;
        assertNotNull(restored.packed());
        assertEquals("INR B", restored.summary);
        assertEquals(view.foldKey, restored.foldKey);
        assertEquals(OptionalInt.of(0x100), restored.programLocation);
        assertEquals("258", restored.rows.get(3).before);
        assertEquals("514", restored.rows.get(3).after);
        assertEquals("65535", restored.rows.get(4).after);
        assertEquals("Write @1234", restored.rows.get(5).label);
        assertEquals("255", restored.rows.get(5).after);
        assertEquals("Read @1234", restored.rows.get(6).label);
        assertEquals(OptionalLong.of(1), InstructionRecording.resolveEvent(events, 2, restored.rows.get(6).links.get(0)));
        assertFalse(events.get(1).completed);
    }

    @Test
    public void packedFramesPreserveWideAddressesSignedWordsAndTapeValues() throws Exception {
        PackedCapture bytes = new PackedCapture("BrainDuck", PackedStep.AccessFormat.WIDE_BYTE);
        bytes.before();
        bytes.access(0x10002, 255, true);
        StepView wide = bytes.after(null, 0x10000);
        PackedCapture words = new PackedCapture("RASP", PackedStep.AccessFormat.WORD);
        words.before();
        words.access(-4, Integer.MIN_VALUE, true);
        StepView word = words.after(null, 0);
        PackedCapture tapes = new PackedCapture("RAM", List.of("input", "storage"));
        AtomicReference<Object> symbol = new AtomicReference<>(25);
        tapes.inspect("R0", symbol::get);
        tapes.before();
        symbol.set("25");
        String text = "λ".repeat(9_000);
        tapes.tapeAccess("storage", 2, -12, text, true, true);
        tapes.tapeAccess("input", 2, text, text, false, false);
        StepView tape = tapes.after(null, 1);
        Path path = file("packed-values.emutrace");

        RecordingFile.write(path, "test", List.of(new InstructionRecording.Event(1, true, wide),
                new InstructionRecording.Event(2, true, word), new InstructionRecording.Event(3, true, tape)));
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);

        assertTrue(opened.complete());
        assertEquals("Write @10002", events.get(0).view.rows.get(1).label);
        assertEquals("255", events.get(0).view.rows.get(1).after);
        assertEquals("Write @-004", events.get(1).view.rows.get(1).label);
        assertEquals(Integer.toString(Integer.MIN_VALUE), events.get(1).view.rows.get(1).after);
        assertEquals(OptionalLong.of(1), InstructionRecording.resolveEvent(events, 4, new NavLink("Earlier", "BrainDuck/write/65538")));
        assertEquals(OptionalLong.of(2), InstructionRecording.resolveEvent(events, 4, new NavLink("Earlier", "RASP/write/-4")));
        List<ViewRow> rows = events.get(2).view.rows;
        assertEquals("25", rows.get(1).before);
        assertEquals("25", rows.get(1).after);
        assertTrue(rows.get(1).changed);
        assertEquals("Write storage[2]", rows.get(2).label);
        assertEquals("-12", rows.get(2).before);
        assertEquals(text, rows.get(2).after);
        assertEquals("Read input[2]", rows.get(3).label);
        assertEquals(text, rows.get(3).before);
        assertFalse(rows.get(3).changed);
        assertEquals(OptionalLong.of(3), InstructionRecording.resolveEvent(events, 4, new NavLink("Earlier", "RAM/storage/write/2")));
        assertTrue(InstructionRecording.resolveEvent(events, 4, rows.get(3).links.get(0)).isEmpty());
    }

    @Test
    public void savedStepsKeepTheirPresentationFailureStateAndOfflineNavigation() throws Exception {
        Path path = file("symbolic.emutrace");
        ViewRow write = new ViewRow("Tape", "Current cell", "hello", "world", true,
                List.of("ram/write/cell"), List.of(new NavLink("Find earlier write", "ram/write/cell")));
        ViewRow mode = new ViewRow("Machine", "Mode", "symbolic", "symbolic", false, List.of(), List.of());

        RecordingFile.write(path, "Uninstalled symbolic machine", List.of(
                new InstructionRecording.Event(10, true, new StepView("STORE input", "store/input", OptionalInt.of(0x1234), List.of(write, mode))),
                new InstructionRecording.Event(11, false, new StepView("STORE input", "store/input", OptionalInt.empty(), List.of(write)))));
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);

        assertTrue(opened.complete());
        assertEquals(List.of(
                "10 completed STORE input [store/input] at 4660",
                "11 failed STORE input [store/input] at none"
        ), events.stream().map(InstructionRecordingTest::describe).collect(Collectors.toList()));
        assertEquals(List.of(
                "Tape/Current cell: hello -> world changed, tags [ram/write/cell], links [Find earlier write: ram/write/cell]",
                "Machine/Mode: symbolic -> symbolic, tags [], links []"
        ), events.get(0).view.rows.stream().map(InstructionRecordingTest::describe).collect(Collectors.toList()));
        NavLink earlierWrite = events.get(1).view.rows.get(0).links.get(0);
        assertEquals(OptionalLong.of(10), InstructionRecording.resolveEvent(events, 11, earlierWrite));
        assertTrue(InstructionRecording.resolveEvent(events, 10, earlierWrite).isEmpty());
        assertTrue(InstructionRecording.resolveEvent(events, 11, new NavLink("Missing", "other/tag")).isEmpty());
    }

    @Test
    public void corruptedHeaderFooterAndCountsAreRejectedOnOpen() throws Exception {
        Path otherVersion = recordingOf("version-four.emutrace", instruction(1, 0x10));
        Path truncatedHeader = Files.write(file("bad-header.emutrace"), new byte[] {0x45, 0x4d});
        Path footer = recordingOf("bad-footer.emutrace", instruction(1, 0x10));
        Path rowCount = recordingOf("bad-row-count.emutrace", instruction(1, 0));
        Path eventSize = recordingOf("bad-size.emutrace", instruction(1, 0));

        overwriteInt(otherVersion, Integer.BYTES, 4);
        // Instruction count in the completion footer.
        overwriteLong(footer, Files.size(footer) - 16, 2);
        // Row count of the only event, just before the completion footer.
        overwriteInt(rowCount, Files.size(rowCount) - 17 - 4, 4097);
        // Magic and version, length-prefixed processor "RAM", event marker and sequence.
        overwriteInt(eventSize, 8 + 4 + 3 + 1 + 8, Integer.MAX_VALUE);

        assertEquals("Invalid or incomplete recording header", openFailure(otherVersion));
        assertEquals("Invalid or incomplete recording header", openFailure(truncatedHeader));
        assertTrue(openFailure(footer).contains("footer does not match"));
        assertTrue(openFailure(rowCount).contains("presentation rows"));
        assertTrue(openFailure(eventSize).contains("event bytes"));
    }

    @Test
    public void pagesKeepRetainedOrderAfterWrapAndAfterAnotherRecordingStarts() throws Exception {
        try (InstructionRecording recording = newRecording()) {
            recording.start(options(LAST, 300));
            InstructionRecording.Recording first = recording.recordings().get(0);
            for (int i = 0; i < 400; i++) capture(recording, 0);

            recording.start(options(FIRST, 1));
            InstructionRecording.Page latest = recording.page(first, LATEST_PAGE);
            InstructionRecording.Page older = recording.page(first, latest.previous);

            assertEquals(2, recording.recordings().size());
            assertSame(first, recording.recordings().get(0));
            assertEquals("101..250", sequenceRange(older));
            assertEquals("251..400", sequenceRange(latest));
            assertEquals(latest.start, older.next);
            assertEquals(-1, older.previous);
            assertEquals(-1, latest.next);
        }
    }

    @Test
    public void continuousRecordingPagesTheFileAndHonorsRangeAndPause() throws Exception {
        Path path = file("continuous.emutrace");
        InstructionRecording recording = newRecording();
        InstructionRecording.Recording saved;
        try (recording) {
            recording.prepare(path, new InstructionRecording.AddressRange(10, 20));
            saved = recording.recordings().get(0);

            assertTrue(saved.isPending());
            assertFalse(recording.isRecording());
            assertFalse(Files.exists(path));

            recording.startPrepared(saved);
            capture(recording, 0);
            recording.setPaused(true);
            capture(recording, 10);
            recording.setPaused(false);
            for (int i = 0; i < 251; i++) capture(recording, 20);

            assertTrue(recording.isRecording());
        }
        InstructionRecording.Page latest = recording.page(saved, LATEST_PAGE);
        RecordingFile opened = new RecordingFile(path);

        assertTrue(saved.isComplete());
        assertEquals("253..253", sequenceRange(latest));
        assertEquals("3..252", sequenceRange(recording.page(saved, latest.previous)));
        assertEquals(251, read(opened).size());
        assertTrue(opened.complete());

        // Another CPU opens the saved recording read-only and saves an identical copy.
        try (InstructionRecording library = new InstructionRecording(false, () -> "Other CPU", () -> 0)) {
            library.open(path);
            InstructionRecording.Recording reopened = library.recordings().get(0);
            InstructionRecording.Page reopenedLatest = library.page(reopened, LATEST_PAGE);
            Path copy = file("copy.emutrace");
            library.save(reopened, copy);

            assertTrue(reopened.isComplete());
            assertFalse(library.isRecording());
            assertEquals("253..253", sequenceRange(reopenedLatest));
            assertEquals("3..252", sequenceRange(library.page(reopened, reopenedLatest.previous)));
            assertArrayEquals(Files.readAllBytes(path), Files.readAllBytes(copy));
        }
    }

    @Test
    public void queuedFileRejectsOversizedEventAndKeepsReadablePrefix() throws Exception {
        Path path = file("incomplete.emutrace");
        InstructionRecording recording = newRecording();
        InstructionRecording.Recording saved;
        try (recording) {
            recording.prepare(path, null);
            saved = recording.recordings().get(0);
            recording.startPrepared(saved);

            recording.capture(true, Optional.empty());
            capture(recording, 0x10);
            recording.capture(true, Optional.of(oversizedSummary()));
            capture(recording, 0x30);

            assertFalse(recording.requiresFullCapture());
            assertTrue(saved.error().startsWith("Incomplete recording"));
        }
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);

        assertTrue(saved.isFileFinished());
        assertFalse(saved.isComplete());
        assertEquals(2L, recording.page(saved, 0).events.get(0).sequence);
        assertEquals(List.of(2L), sequences(events));
        assertFalse(opened.complete());
    }

    @Test
    public void failedFileStartKeepsTheExistingFileAndTheActiveMemoryRecording() throws Exception {
        Path existing = temporary.newFile("keep.emutrace").toPath();
        Files.writeString(existing, "keep existing recording");
        try (InstructionRecording recording = newRecording()) {
            recording.start(options(LAST, 2));
            InstructionRecording.Recording memory = recording.recordings().get(0);
            capture(recording, 0x10);
            recording.prepare(existing, null);
            InstructionRecording.Recording file = recording.recordings().get(1);

            assertThrows(IOException.class, () -> recording.startPrepared(file));
            capture(recording, 0x20);

            assertTrue(recording.isRecording());
            assertTrue(file.isPending());
            assertEquals("keep existing recording", Files.readString(existing));
            assertEquals(2, recording.page(memory, LATEST_PAGE).events.size());
        }
    }

    @Test
    public void memoryRecordingRetainsEventsBeyondBinaryEncodingLimitsButCannotSaveThem() throws Exception {
        StepView oversized = oversizedSummary();
        try (InstructionRecording recording = newRecording()) {
            recording.start(options(FIRST, 2));

            recording.capture(true, Optional.of(oversized));
            boolean recordingAfterOversized = recording.isRecording();
            capture(recording, 0x20);
            InstructionRecording.Recording memory = recording.recordings().get(0);

            assertTrue(recordingAfterOversized);
            assertTrue(memory.isComplete());
            assertThrows(IOException.class, () -> recording.save(memory, file("oversized.emutrace")));
            List<InstructionRecording.Event> events = recording.page(memory, FIRST_PAGE).events;
            assertEquals(2, events.size());
            assertSame(oversized, events.get(0).view);
        }
    }

    @Test
    public void measuredSizesMatchFileFramesForAsciiUnicodeAndMalformedSurrogates() throws Exception {
        for (String text : List.of("", "ASCII\0", "é", "€", "\uD83D\uDE42", "\uD800", "\uDC00", "A\uD800B")) {
            ViewRow row = new ViewRow(text, text, text, text, true, List.of(text), List.of(new NavLink(text, text)));
            InstructionRecording.Event event = new InstructionRecording.Event(1, true,
                    new StepView(text, text, OptionalInt.of(0), List.of(row)));
            int size = RecordingFile.sizeOf(event);
            Path file = temporary.newFolder().toPath().resolve("utf8.emutrace");

            RecordingFile.write(file, "8080", List.of(event));
            RecordingFile opened = new RecordingFile(file);
            InstructionRecording.Event restored = read(opened).get(0);

            // Header: 16 bytes; event framing: 13; completion footer: 17.
            assertEquals(size + 46L, Files.size(file));
            assertEquals(size, RecordingFile.sizeOf(new InstructionRecording.Event(1, true, restored.view)));
            assertEquals(new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8), restored.view.summary);
            assertTrue(opened.complete());
        }
    }

    @Test
    public void emptyRecordingIsCompleteAndClosingItsWriterTwiceAddsNoSecondFooter() throws Exception {
        Path path = file("empty.emutrace");
        RecordingFile.Writer writer = new RecordingFile.Writer(path, "RAM");

        writer.close();
        writer.close();
        RecordingFile opened = new RecordingFile(path);
        List<InstructionRecording.Event> events = read(opened);

        assertThrows(IOException.class, () -> writer.append(instruction(1, 0x10)));
        assertTrue(events.isEmpty());
        assertTrue(opened.complete());
        assertEquals("", opened.error());
    }

    @Test
    public void truncatedRecordingKeepsItsCompleteInstructionsAndReportsWhereItEnds() throws Exception {
        // Completion marker and its two long counters.
        RecordingFile withoutFooter = new RecordingFile(twoInstructionsWithout("missing-footer.emutrace", 17));
        // Footer and the final instruction's access-count field.
        RecordingFile withoutLastInstruction = new RecordingFile(twoInstructionsWithout("truncated-event.emutrace", 21));

        List<Long> readableWithoutFooter = sequences(read(withoutFooter));
        List<Long> readableWithoutLastInstruction = sequences(read(withoutLastInstruction));

        assertEquals(List.of(1L, 2L), readableWithoutFooter);
        assertFalse(withoutFooter.complete());
        assertTrue(withoutFooter.error().contains("Incomplete recording"));
        assertTrue(withoutFooter.error().contains("after 2 instructions"));
        assertEquals(List.of(1L), readableWithoutLastInstruction);
        assertFalse(withoutLastInstruction.complete());
        assertTrue(withoutLastInstruction.error().contains("after 1 instructions"));
    }

    @Test
    public void failedOrAbortedWriterKeepsWrittenEventsWithoutACompletionFooter() throws Exception {
        Path duplicated = file("duplicate-sequence.emutrace");
        Path aborted = file("aborted.emutrace");
        IOException duplicate;
        IOException afterFailure;

        try (RecordingFile.Writer writer = new RecordingFile.Writer(duplicated, "RAM")) {
            writer.append(instruction(4, 0x10));
            duplicate = assertThrows(IOException.class, () -> writer.append(instruction(4, 0x20)));
            afterFailure = assertThrows(IOException.class, () -> writer.append(instruction(5, 0x30)));
        }
        RecordingFile.Writer abortedWriter = new RecordingFile.Writer(aborted, "RAM");
        abortedWriter.append(instruction(1, 0));
        abortedWriter.abort();
        abortedWriter.close();
        RecordingFile failedFile = new RecordingFile(duplicated);
        RecordingFile abortedFile = new RecordingFile(aborted);

        assertEquals("Recording sequence is not increasing", duplicate.getMessage());
        assertEquals("Recording is closed or failed", afterFailure.getMessage());
        assertEquals(List.of(4L), sequences(read(failedFile)));
        assertFalse(failedFile.complete());
        assertEquals(List.of(1L), sequences(read(abortedFile)));
        assertFalse(abortedFile.complete());
        assertTrue(abortedFile.error().contains("Incomplete recording"));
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
    public void missingOrOversizedProcessorIsRejectedBeforeCreatingTheFile() {
        Path path = file("processor.emutrace");

        assertThrows(IllegalArgumentException.class, () -> RecordingFile.write(path, " ", List.of()));
        assertThrows(IllegalArgumentException.class, () -> RecordingFile.write(path, "a".repeat(65536 + 1), List.of()));

        assertFalse(Files.exists(path));
    }

    @Test
    public void interruptedOpenCanBeRetried() throws Exception {
        Path path = recordingOf("interrupted.emutrace", instruction(1, 0x10));

        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedIOException.class, () -> new RecordingFile(path));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        RecordingFile opened = new RecordingFile(path);

        assertEquals(1, read(opened).size());
        assertTrue(opened.complete());
    }

    @Test
    public void liveCaptureBeyondEncodingLimitsHasNoRecordSize() {
        ViewRow plain = new ViewRow("State", "Value", "a", "b", true, List.of(), List.of());
        ViewRow tagged = new ViewRow("State", "Value", "a", "b", true, nCopies(257, "tag"), List.of());
        ViewRow linked = new ViewRow("State", "Value", "a", "b", true, List.of(), nCopies(257, new NavLink("Earlier", "tag")));

        assertEquals(List.of(
                "Invalid count of presentation rows",
                "Invalid count of search tags",
                "Invalid count of navigation links",
                "Invalid or oversized recording text",
                "Invalid program location"
        ), List.of(
                sizeFailure(view(OptionalInt.empty(), nCopies(4097, plain))),
                sizeFailure(view(OptionalInt.empty(), List.of(tagged))),
                sizeFailure(view(OptionalInt.empty(), List.of(linked))),
                sizeFailure(oversizedSummary()),
                sizeFailure(view(OptionalInt.of(-1), List.of()))));
    }

    @Test
    public void oversizedEventFailsBeforeWritingAnUnboundedRecord() throws Exception {
        Path path = file("oversized.emutrace");
        ViewRow large = new ViewRow("Details", "Large value", "a".repeat(65536), "b".repeat(65536), true, List.of(), List.of());
        InstructionRecording.Event event = new InstructionRecording.Event(1, true, view(OptionalInt.empty(), nCopies(100, large)));
        IOException failure;

        try (RecordingFile.Writer writer = new RecordingFile.Writer(path, "RAM")) {
            failure = assertThrows(IOException.class, () -> writer.append(event));
        }
        RecordingFile opened = new RecordingFile(path);

        assertTrue(failure.getMessage().contains("byte limit"));
        assertTrue(Files.size(path) < 1024);
        assertTrue(read(opened).isEmpty());
        assertFalse(opened.complete());
    }

    @Test
    public void pageByteLimitAppliesEvenWhenTheRequestedCountIsLarge() throws Exception {
        Path path = file("large-pages.emutrace");
        ViewRow large = new ViewRow("Details", "Value", "a".repeat(65536), "b".repeat(65536), true, List.of(), List.of());
        StepView view = view(OptionalInt.empty(), nCopies(49, large));
        try (RecordingFile.Writer writer = new RecordingFile.Writer(path, "RAM")) {
            for (int i = 1; i <= 6; i++) writer.append(new InstructionRecording.Event(i, true, view));
        }

        RecordingFile opened = new RecordingFile(path);
        InstructionRecording.Page first = opened.page(FIRST_PAGE);
        InstructionRecording.Page latest = opened.page(LATEST_PAGE);

        assertEquals("1..2", sequenceRange(first));
        assertEquals(3, latest.number);
        assertEquals("5..6", sequenceRange(latest));
        assertTrue(opened.complete());
    }

    private Path file(String name) {
        return temporary.getRoot().toPath().resolve(name);
    }

    private Path recordingOf(String name, InstructionRecording.Event event) throws IOException {
        Path path = file(name);
        RecordingFile.write(path, "RAM", List.of(event));
        return path;
    }

    private Path twoInstructionsWithout(String name, long trailingBytes) throws IOException {
        Path path = file(name);
        RecordingFile.write(path, "RAM", List.of(instruction(1, 0x10), instruction(2, 0x20)));
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            file.setLength(file.length() - trailingBytes);
        }
        return path;
    }

    private static void overwriteInt(Path path, long offset, int value) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            file.seek(offset);
            file.writeInt(value);
        }
    }

    private static void overwriteLong(Path path, long offset, long value) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw")) {
            file.seek(offset);
            file.writeLong(value);
        }
    }

    private static String openFailure(Path path) {
        return assertThrows(IOException.class, () -> new RecordingFile(path)).getMessage();
    }

    private static String sizeFailure(StepView view) {
        return assertThrows(IOException.class,
                () -> RecordingFile.sizeOf(new InstructionRecording.Event(1, true, view))).getMessage();
    }

    private static InstructionRecording newRecording() {
        return new InstructionRecording(true, () -> "RAM", () -> 256);
    }

    private static InstructionRecording.Options options(InstructionRecording.Mode mode, int limit) {
        return new InstructionRecording.Options(mode, limit, null);
    }

    private static void capture(InstructionRecording recording, int address) {
        recording.capture(true, Optional.of(instruction(1, address).view));
    }

    private static InstructionRecording.Event instruction(long sequence, int address) {
        return new InstructionRecording.Event(sequence, true, view(OptionalInt.of(address), List.of()));
    }

    private static StepView view(OptionalInt location, List<ViewRow> rows) {
        return new StepView("NOP", "00/NOP", location, rows);
    }

    private static StepView oversizedSummary() {
        return new StepView("x".repeat(65537), "", OptionalInt.empty(), List.of());
    }

    private static List<InstructionRecording.Event> read(RecordingFile file) throws IOException {
        List<InstructionRecording.Event> events = new ArrayList<>();
        for (long page = FIRST_PAGE; page >= 0; ) {
            InstructionRecording.Page next = file.page(page);
            events.addAll(next.events);
            page = next.next;
        }
        return events;
    }

    private static List<Long> sequences(List<InstructionRecording.Event> events) {
        return events.stream().map(event -> event.sequence).collect(Collectors.toList());
    }

    private static String sequenceRange(InstructionRecording.Page page) {
        return page.events.get(0).sequence + ".." + page.events.get(page.events.size() - 1).sequence;
    }

    private static String describe(InstructionRecording.Event event) {
        StepView view = event.view;
        String location = view.programLocation.isPresent() ? Integer.toString(view.programLocation.getAsInt()) : "none";
        return event.sequence + (event.completed ? " completed " : " failed ") + view.summary
                + " [" + view.foldKey + "] at " + location;
    }

    private static String describe(ViewRow row) {
        String links = row.links.stream().map(link -> link.label + ": " + link.tag).collect(Collectors.joining(", "));
        return row.group + "/" + row.label + ": " + row.before + " -> " + row.after + (row.changed ? " changed" : "")
                + ", tags " + row.tags + ", links [" + links + "]";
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
