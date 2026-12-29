/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.recording;

import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.debugging.DebuggingImpl;
import net.emustudio.application.emulation.EmulationController;
import net.emustudio.application.emulation.StepObservers;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.application.RunMode;
import net.emustudio.emulib.plugin.cpu.CPU;
import net.emustudio.emulib.plugin.cpu.CPUContext;
import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static net.emustudio.application.virtualcomputer.TestPlugins.apiFactory;
import static net.emustudio.application.virtualcomputer.TestPlugins.computer;
import static org.junit.Assert.*;

public class RecordingsTest {
    private static final byte HALT = 0x76; // hlt
    private static final byte LOAD = 0x3E; // mvi a, n
    private static final byte STORE = 0x32; // sta nn
    private static final byte LOAD_FROM = 0x3A; // lda nn
    private static final byte JUMP = (byte) 0xC3; // jmp nn

    private static final RecordingHeader TEST_HEADER = new RecordingHeader("Test computer", 16, List.of());

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final EmulationController controller = new EmulationController();
    private final AnnotationStore annotations = new AnnotationStore();
    private final DebuggingImpl debugging = new DebuggingImpl(annotations);
    private VirtualComputer computer;
    private MemoryContext<Byte> memory;
    private Recordings recordings;

    @After
    public void tearDown() {
        if (recordings != null) {
            recordings.close();
        }
        controller.close();
        if (computer != null) {
            computer.close();
        }
    }

    @Test
    public void testInstructionIsRecordedAsItWasBeforeItChangedItself() throws Exception {
        startComputer(UnaryOperator.identity(), LOAD, HALT, STORE, (byte) 2, (byte) 0, JUMP, (byte) 2, (byte) 0);
        Recording recording = recordings.start(RecordingOptions.last(RecordingOptions.DEFAULT_COUNT));

        run();

        List<Step> steps = recording.getPage(0).getSteps();
        assertEquals(4, steps.size());
        assertEquals("mvi a, 76h", steps.get(0).getInstruction());
        assertEquals(Set.of("a", "psw"), changes(recording, steps.get(0).getChanges()).keySet());
        assertEquals(HALT, (long) changes(recording, steps.get(0).getChanges()).get("a"));
        assertEquals("sta 2h", steps.get(1).getInstruction());
        assertEquals(List.of(Step.Access.cell(2, Value.number(HALT, 8))), steps.get(1).getWrites());
        assertEquals(2, steps.get(2).getNextAddress());
        assertEquals("hlt", steps.get(3).getInstruction());
        assertEquals(CPU.RunState.STATE_STOPPED_NORMAL, steps.get(3).getState());
        assertFalse(steps.get(3).isDiscontinuous());
        assertEquals(OptionalLong.of(1), recording.findPreviousWrite(2, 4));
        assertEquals(OptionalLong.empty(), recording.findPreviousWrite(1, 4));
    }

    @Test
    public void testReadsOfDataAreRecordedWithoutReadsOfInstructions() throws Exception {
        startComputer(UnaryOperator.identity(), LOAD_FROM, (byte) 4, (byte) 0, HALT, (byte) 0x55);
        Recording recording = recordings.start(RecordingOptions.last(100));

        run();

        List<Step> steps = recording.getPage(0).getSteps();
        assertEquals(List.of(Step.Access.cell(4, Value.number(0x55, 8))), steps.get(0).getReads());
        assertEquals(List.of(), steps.get(1).getReads());
    }

    @Test
    public void testOnlyLastInstructionsAreKept() throws Exception {
        startComputer(UnaryOperator.identity(), loads(1000));
        Recording recording = recordings.start(RecordingOptions.last(300));

        run();

        assertEquals(1001, recording.getEndIndex());
        assertEquals(701, recording.getFirstIndex());
        assertEquals(300, recording.getStepCount());
        List<Step> steps = allSteps(recording);
        assertEquals(300, steps.size());
        for (int i = 0; i < steps.size(); i++) {
            assertEquals(701 + i, steps.get(i).getIndex());
        }
        Page first = recording.getPage(0);
        assertEquals(701, first.getFirstIndex());
        assertEquals(700 & 0xFF, first.getStateBefore(0)[registerA(recording)]);
        assertEquals("hlt", steps.get(299).getInstruction());
    }

    @Test
    public void testRecordingOfFirstInstructionsEndsItself() throws Exception {
        startComputer(UnaryOperator.identity(), loads(1000));
        Recording recording = recordings.start(RecordingOptions.first(260));

        run();
        recording.whenStopped().get(5, TimeUnit.SECONDS);

        assertFalse(recording.isLive());
        assertTrue(recordings.getActive().isEmpty());
        assertEquals(0, recording.getFirstIndex());
        assertEquals(260, recording.getEndIndex());
        assertEquals(2, recording.getPageCount());
        assertEquals(259 * 2, allSteps(recording).get(259).getAddress());
    }

    @Test
    public void testOnlyInstructionsInRangeAreRecordedAndSkippedChangesAreGap() throws Exception {
        startComputer(UnaryOperator.identity(),
                LOAD, (byte) 0x11, JUMP, (byte) 8, (byte) 0, HALT, HALT, HALT, LOAD, (byte) 0x77, JUMP, (byte) 5, (byte) 0);
        Recording recording = recordings.start(RecordingOptions.last(100).withRange(0, 5));

        run();

        Page page = recording.getPage(0);
        List<Step> steps = page.getSteps();
        assertEquals(3, steps.size());
        assertEquals(0, steps.get(0).getAddress());
        assertEquals(2, steps.get(1).getAddress());
        Step halt = steps.get(2);
        assertEquals(5, halt.getAddress());
        assertTrue(halt.isDiscontinuous());
        assertEquals(0x77, (long) changes(recording, halt.getGap()).get("a"));
        assertEquals(0x77, page.getStateBefore(2)[registerA(recording)]);
        assertEquals(0x11, page.getStateAfter(1)[registerA(recording)]);
    }

    @Test
    public void testMemoryChangesOfOtherThreadsAreNotRecorded() throws Exception {
        startComputer(UnaryOperator.identity(), LOAD, (byte) 1, LOAD, (byte) 2, HALT);
        Recording recording = recordings.start(RecordingOptions.last(100));

        get(controller.step());
        memory.write(100, (byte) 5);
        get(controller.step());

        assertEquals(2, recording.getStepCount());
        for (Step step : recording.getPage(0).getSteps()) {
            assertTrue(step.getWrites().isEmpty());
        }
    }

    @Test
    public void testStoppedRecordingDoesNotGrow() throws Exception {
        startComputer(UnaryOperator.identity(), loads(10));
        Recording recording = recordings.start(RecordingOptions.last(100));
        get(controller.step());
        get(recordings.stop());

        run();

        assertEquals(1, recording.getEndIndex());
    }

    @Test
    public void testInstructionExecutedWhileRecorderStopsIsNotRecorded() throws Exception {
        startComputer(UnaryOperator.identity(), loads(1));
        CPU cpu = computer.getCPU().orElseThrow();
        Recording recording = Recording.live("Test", new RecordingHeader("Test computer", 16, List.of()),
                new MemoryPageStore(), "all", Long.MAX_VALUE, Long.MAX_VALUE);
        Recorder recorder = new Recorder(new StepObservers(cpu), computer.findContext(cpu, CPUContext.class).orElseThrow(),
                memory, List.of(), recording, RecordingOptions.last(100), () -> {
        });
        recorder.start();

        recorder.beforeStep(0);
        recorder.stop();
        recorder.afterStep(2, 1, CPU.RunState.STATE_STOPPED_BREAK);

        assertEquals(0, recording.getEndIndex());
    }

    @Test
    public void testSavedRecordingIsTheSameWhenOpened() throws Exception {
        startComputer(UnaryOperator.identity(), loads(1000));
        Recording recording = recordings.start(RecordingOptions.last(300));
        run();
        get(recordings.stop());
        Path file = folder.getRoot().toPath().resolve("saved.emutrace");

        recording.save(file);
        Recording opened = recordings.open(file);

        assertEquals("saved", opened.getName());
        assertEquals(recording.getHeader(), opened.getHeader());
        assertEquals(allSteps(recording), allSteps(opened));
        assertEquals(701, opened.getFirstIndex());
        assertArrayEquals(recording.getPage(0).getStateBefore(0), opened.getPage(0).getStateBefore(0));
        assertTrue(opened.getWarning().isEmpty());
    }

    @Test
    public void testFileOfOpenRecordingIsNotReplaced() throws Exception {
        startComputer(UnaryOperator.identity(), loads(10));
        Path file = folder.getRoot().toPath().resolve("used.emutrace");
        Recording inFile = recordings.start(RecordingOptions.toFile(file));
        run();
        get(recordings.stop());
        Recording inMemory = recordings.start(RecordingOptions.last(10));
        get(recordings.stop());
        byte[] content = Files.readAllBytes(file);

        assertThrows(IOException.class, () -> recordings.start(RecordingOptions.toFile(file)));
        assertThrows(IOException.class, () -> recordings.save(inMemory, file.getParent().resolve("./used.emutrace")));
        assertArrayEquals(content, Files.readAllBytes(file));
        assertEquals(11, allSteps(inFile).size());

        recordings.remove(inFile);
        recordings.save(inMemory, file);
    }

    @Test
    public void testFileWhichIsCutOffIsOpenedUpToItsLastCompletePage() throws Exception {
        startComputer(UnaryOperator.identity(), loads(600));
        Path file = folder.getRoot().toPath().resolve("cut.emutrace");
        recordings.start(RecordingOptions.toFile(file));
        run();
        get(recordings.stop());
        long size = Files.size(file);
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.truncate(size - 10);
        }

        Recording opened = recordings.open(file);

        assertEquals("The file is cut off; it shows the first 500 instructions.", opened.getWarning().orElseThrow());
        assertEquals(500, opened.getStepCount());
        assertEquals(2, opened.getPageCount());
        assertEquals(499 * 2, allSteps(opened).get(499).getAddress());
    }

    @Test
    public void testNoInstructionIsLostWhenDiskIsSlow() throws Exception {
        UnaryOperator<OutputStream> slowDisk = out -> new FilterOutputStream(out) {
            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
                out.write(b, off, len);
            }
        };
        startComputer(slowDisk, loads(5000));
        Path file = folder.getRoot().toPath().resolve("slow.emutrace");
        Recording recording = recordings.start(RecordingOptions.toFile(file));

        run();
        get(recordings.stop());

        assertTrue(recording.getFailure().isEmpty());
        Recording opened = recordings.open(file);
        assertTrue(opened.getWarning().isEmpty());
        assertEquals(5001, opened.getStepCount());
        List<Step> steps = allSteps(opened);
        for (int i = 0; i < 5000; i++) {
            assertEquals(i * 2, steps.get(i).getAddress());
        }
    }

    @Test
    public void testInstructionsStayReadableAfterDiskFailed() throws Exception {
        for (int count : new int[]{3, Recording.PAGE_SIZE}) {
            CountDownLatch full = new CountDownLatch(0);
            PageStore store = storeOnFullDisk("failed" + count, full);
            Recording recording = Recording.live("full", TEST_HEADER, store, "all", Long.MAX_VALUE, Long.MAX_VALUE);
            addSteps(recording, Recording.PAGE_SIZE);
            assertThrows(ExecutionException.class, () -> get(store.finish()));

            addSteps(recording, count);

            assertFailedWithSteps(Recording.PAGE_SIZE + count, recording);
        }
    }

    @Test
    public void testInstructionsAreNotDuplicatedWhenDiskFailsWhileRecordingWaits() throws Exception {
        CountDownLatch full = new CountDownLatch(1);
        Recording recording = Recording.live("full", TEST_HEADER, storeOnFullDisk("waiting", full), "all",
                Long.MAX_VALUE, Long.MAX_VALUE);
        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(full::countDown);

        addSteps(recording, 10 * Recording.PAGE_SIZE); // one page is written, 8 are queued, the last one waits

        assertFailedWithSteps(10 * Recording.PAGE_SIZE, recording);
    }

    private static void assertFailedWithSteps(int count, Recording recording) throws IOException {
        assertThrows(ExecutionException.class, () -> get(recording.stop()));
        assertTrue(recording.getFailure().orElseThrow().contains("The disk is full"));
        assertEquals(count, recording.getStepCount());
        assertEquals(LongStream.range(0, count).boxed().collect(Collectors.toList()),
                allSteps(recording).stream().map(Step::getIndex).collect(Collectors.toList()));
    }

    private static void addSteps(Recording recording, int count) {
        for (int i = 0; i < count; i++) {
            recording.add(new Step(recording.getEndIndex(), 0, "nop", null, 0, 4, CPU.RunState.STATE_STOPPED_BREAK, false,
                    Step.RegisterChanges.NONE, Step.RegisterChanges.NONE, List.of(), List.of(), List.of(), List.of()),
                    new long[0]);
        }
    }

    /**
     * @param full when it is counted down, waiting writes of pages fail
     */
    private PageStore storeOnFullDisk(String name, CountDownLatch full) throws IOException {
        AtomicBoolean headerWritten = new AtomicBoolean();
        PageStore store = FilePageStore.create(folder.getRoot().toPath().resolve(name + ".emutrace"), TEST_HEADER,
                out -> new FilterOutputStream(out) {
                    @Override
                    public void write(byte[] b, int off, int len) throws IOException {
                        if (headerWritten.get()) {
                            try {
                                full.await();
                            } catch (InterruptedException e) {
                                throw new IOException(e);
                            }
                            throw new IOException("The disk is full");
                        }
                        out.write(b, off, len);
                    }
                });
        headerWritten.set(true);
        return store;
    }

    @Test
    public void testRecordingOfDevelopmentVersionIsRefused() throws Exception {
        startComputer(UnaryOperator.identity(), HALT);
        Path file = folder.getRoot().toPath().resolve("develop.emutrace");
        Files.write(file, ByteBuffer.allocate(16).putInt(0x454D5554).putInt(5).array());

        try {
            recordings.open(file);
            fail("The file was opened");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("development version of emuStudio"));
        }
    }

    @SuppressWarnings("unchecked")
    private void startComputer(UnaryOperator<OutputStream> fileWrapper, byte... program) throws Exception {
        computer = VirtualComputer.create(
                computer(folder.getRoot().toPath()), apiFactory(controller, annotations, debugging), RunMode.GUI
        );
        computer.initialize();
        CPU cpu = computer.getCPU().orElseThrow();
        CPUContext cpuContext = computer.findContext(cpu, CPUContext.class).orElseThrow();
        memory = computer.findContext(computer.getMemory().orElseThrow(), MemoryContext.class).orElseThrow();
        Byte[] cells = new Byte[program.length];
        for (int i = 0; i < program.length; i++) {
            cells[i] = program[i];
        }
        memory.write(0, cells);
        controller.attach(cpu, computer.getMemory().orElseThrow(), computer.getDevices());
        get(controller.reset());
        recordings = new Recordings("Test computer", cpu, new StepObservers(cpu), cpuContext, memory,
                debugging.getPluginSymbols(), fileWrapper);
    }

    /**
     * @return program which loads 0, 1, 2, ... to the register, then halts
     */
    private static byte[] loads(int count) {
        byte[] program = new byte[count * 2 + 1];
        for (int i = 0; i < count; i++) {
            program[2 * i] = LOAD;
            program[2 * i + 1] = (byte) i;
        }
        program[count * 2] = HALT;
        return program;
    }

    private void run() throws Exception {
        get(controller.start());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (controller.getRunState() != CPU.RunState.STATE_STOPPED_NORMAL) {
            if (System.nanoTime() > deadline) {
                fail("The program did not end; the state is " + controller.getRunState());
            }
            Thread.sleep(1);
        }
    }

    private static List<String> registerNames(Recording recording) {
        return recording.getHeader().getRegisters().stream()
                .map(RecordingHeader.Register::getName).collect(Collectors.toList());
    }

    private static int registerA(Recording recording) {
        return registerNames(recording).indexOf("a");
    }

    private static Map<String, Long> changes(Recording recording, Step.RegisterChanges changes) {
        List<String> names = registerNames(recording);
        Map<String, Long> values = new HashMap<>();
        for (int i = 0; i < changes.size(); i++) {
            values.put(names.get(changes.register(i)), changes.value(i));
        }
        return values;
    }

    private static List<Step> allSteps(Recording recording) throws IOException {
        List<Step> steps = new ArrayList<>();
        for (int i = 0; i < recording.getPageCount(); i++) {
            steps.addAll(recording.getPage(i).getSteps());
        }
        return steps;
    }

    private static void get(Future<?> future) throws Exception {
        future.get(20, TimeUnit.SECONDS);
    }
}
