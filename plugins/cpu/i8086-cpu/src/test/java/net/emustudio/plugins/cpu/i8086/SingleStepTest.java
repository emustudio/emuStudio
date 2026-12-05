/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.i8086;

import net.emustudio.emulib.plugin.memory.AbstractMemoryContext;
import net.emustudio.plugins.cpu.i8086.api.Context8086;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.Assert.*;

/** Replays the upstream 16-bit MOO instruction corpora, including clocks for verified instruction schedules. */
@RunWith(Parameterized.class)
public class SingleStepTest {
    private static final String[] REGISTERS = {"AX", "BX", "CX", "DX", "CS", "SS", "DS", "ES",
            "SP", "BP", "SI", "DI", "IP", "FLAGS"};
    private static final int CS = 4, SS = 5, SP = 8, IP = 12, FLAGS = 13;
    private static final int ALL_FLAGS = 0xffff;
    private static final int CAPTURE_CLOCK_BYTES = 15;
    private static final Set<String> DIVIDE = Set.of("D4", "F6.6", "F6.7", "F7.6", "F7.7");
    private static final Set<String> TIMED_CONTROL_TRANSFERS = Set.of(
            "9A", "C0", "C1", "C2", "C3", "C8", "C9", "CA", "CB", "CC", "CD", "CE", "CF",
            "E0", "E1", "E2", "E3", "E8", "E9", "EA", "EB", "FF.2", "FF.3");
    private static final Set<String> TIMED_ALU = Set.of(
            "00", "01", "02", "03", "04", "05", "08", "09", "0A", "0B", "0C", "0D",
            "10", "11", "12", "13", "14", "15", "18", "19", "1A", "1B", "1C", "1D",
            "20", "21", "22", "23", "24", "25", "28", "29", "2A", "2B", "2C", "2D",
            "30", "31", "32", "33", "34", "35", "38", "39", "3A", "3B", "3C", "3D",
            "84", "85", "A8", "A9");
    private static final Set<String> TIMED_STACK = Set.of("06", "07", "0E", "16", "17", "1E", "1F", "9C", "9D");
    private static final Set<String> TIMED_PORT_IO = Set.of("E4", "E5", "E6", "E7", "EC", "ED", "EE", "EF");
    private static final Set<String> TIMED_STRINGS = Set.of("A4", "A5", "A6", "A7", "AA", "AB", "AC", "AD", "AE", "AF");
    private static final Set<String> TIMED_REGISTER_OPERATIONS = Set.of("37", "3F", "99", "9F");
    private static final Set<String> TIMED_MEMORY_OPERATIONS = Set.of("86", "87", "88", "89", "8D", "D7");
    private static final Set<String> TRACED_DATA_TRANSFERS = Set.of("86", "87", "88", "89", "CC", "CD", "CE", "D7");
    private static final Set<String> TIMED_MULTIPLY_DIVIDE = Set.of(
            "D4", "D5", "F6.4", "F6.5", "F6.6", "F6.7", "F7.4", "F7.5", "F7.6", "F7.7");
    private static final Set<String> TIMED_8086 = Set.of("27", "48", "90");
    private static final Set<String> TIMED_8088 = Set.of("27", "40", "48", "8A", "8B", "90", "A0", "A1", "A2", "A3");

    private enum ClockCheck { ALL, MEMORY_ONLY, NONE }

    private final String model;
    private final String opcode;
    private final Path file;
    private final Set<String> revocations;

    public SingleStepTest(String model, String opcode, Path file, Set<String> revocations) {
        this.model = model;
        this.opcode = opcode;
        this.file = file;
        this.revocations = revocations;
    }

    @Parameterized.Parameters(name = "{0}/{1}")
    public static List<Object[]> captures() throws IOException {
        List<Object[]> cases = new ArrayList<>();
        for (String model : List.of("8086", "8088")) {
            Path directory = Path.of(System.getProperty("singleStep." + model + ".dir"));
            List<Path> files;
            try (Stream<Path> entries = Files.list(directory)) {
                files = entries.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().matches("[0-9A-Fa-f]{2}(\\.[0-7])?\\.MOO\\.gz"))
                        .sorted().collect(Collectors.toList());
            }
            assertFalse("No matching MOO files in " + directory, files.isEmpty());
            Set<String> revocations = model.equals("8086") ? revocations(directory.resolve("revocation_list.txt")) : Set.of();
            for (Path file : files) {
                cases.add(new Object[]{model, opcode(file), file, revocations});
            }
        }
        return cases;
    }

    @Test
    public void replayHardwareCaptures() throws IOException {
        boolean narrowBus = model.equals("8088");
        ClockCheck clockCheck = clockCheck(narrowBus);
        int[] fileMasks = new int[REGISTERS.length];
        Arrays.fill(fileMasks, ALL_FLAGS);
        if (narrowBus) {
            fileMasks[FLAGS] = Integer.getInteger("singleStep.8088.mask." + opcode, ALL_FLAGS);
        }

        String firstFailure = null;
        int declaredCount;
        int caseCount = 0;
        try (DataInputStream input = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            assertEquals(file.toString(), "MOO ", new String(input.readNBytes(4), US_ASCII));
            ByteBuffer header = readPayload(input);
            assertEquals("MOO major version in " + file, 1, header.getInt() & 0xff);
            declaredCount = header.getInt();
            assertEquals("CPU tag in " + file, narrowBus ? "88  " : "8086", ascii(header, 4));

            for (byte[] tag; (tag = input.readNBytes(4)).length != 0; ) {
                ByteBuffer payload = readPayload(input);
                switch (new String(tag, US_ASCII)) {
                    case "RMSK":
                        readRegisters(payload, fileMasks);
                        break;
                    case "TEST":
                        caseCount++;
                        int index = payload.getInt();
                        Map<String, ByteBuffer> parts = chunks(payload);
                        if (!narrowBus && revocations.contains(hex(parts.get("HASH")))) break;
                        try {
                            replayCase(parts, fileMasks, narrowBus, opcode, clockCheck);
                        } catch (AssertionError | RuntimeException mismatch) {
                            if (firstFailure == null) {
                                String name = ascii(parts.get("NAME"), parts.get("NAME").getInt());
                                firstFailure = model + "/" + file.getFileName() + "#" + index + " " + name
                                        + " [" + hex(parts.get("HASH")) + "]: " + mismatch;
                            }
                        }
                        break;
                    default:
                        break;
                }
            }
        }
        assertEquals("Case count in " + file, declaredCount, caseCount);
        if (firstFailure != null) fail(firstFailure);
    }

    private ClockCheck clockCheck(boolean narrowBus) {
        if (Boolean.getBoolean("singleStep.strictTiming") || TIMED_REGISTER_OPERATIONS.contains(opcode)
                || TIMED_MEMORY_OPERATIONS.contains(opcode)
                || opcode.charAt(0) == 'B' || opcode.matches("(?:8[023]|D[0-3])\\.[0-7]")
                || TIMED_MULTIPLY_DIVIDE.contains(opcode) || TIMED_ALU.contains(opcode) || TIMED_CONTROL_TRANSFERS.contains(opcode)
                || TIMED_STACK.contains(opcode) || TIMED_PORT_IO.contains(opcode) || TIMED_STRINGS.contains(opcode)
                || opcode.charAt(0) == '5' || opcode.charAt(0) == '6' || opcode.charAt(0) == '7' || (narrowBus
                ? TIMED_8088.contains(opcode)
                : TIMED_8086.contains(opcode))) {
            return ClockCheck.ALL;
        }
        return opcode.equals("8A") || opcode.equals("8B") ? ClockCheck.MEMORY_ONLY : ClockCheck.NONE;
    }

    private static void replayCase(Map<String, ByteBuffer> parts, int[] fileMasks, boolean narrowBus, String opcode,
                                   ClockCheck clockCheck) {
        Map<String, ByteBuffer> initial = chunks(parts.get("INIT"));
        Map<String, ByteBuffer> result = chunks(parts.get("FINA"));
        int[] start = new int[REGISTERS.length];
        readRegisters(initial.get("REGS"), start);
        int[] expected = start.clone();
        readRegisters(result.get("REGS"), expected);
        int[] masks = fileMasks.clone();
        if (result.containsKey("RMSK")) {
            int[] caseMasks = new int[REGISTERS.length];
            Arrays.fill(caseMasks, ALL_FLAGS);
            readRegisters(result.get("RMSK"), caseMasks);
            for (int i = 0; i < masks.length; i++) masks[i] &= caseMasks[i];
        }
        // The 8088 opcode-wide metadata cannot express OF being undefined only for counts above one.
        if (narrowBus && (opcode.startsWith("D2.") || opcode.startsWith("D3.")) && (start[2] & 0xff) > 1) {
            masks[FLAGS] &= ~0x800;
        }

        Map<Integer, Byte> initialRam = readRam(initial.get("RAM "));
        Map<Integer, Byte> expectedRam = new HashMap<>(initialRam);
        expectedRam.putAll(readRam(result.get("RAM ")));
        Memory memory = new Memory(initialRam);
        EmulatorEngine cpu = new EmulatorEngine(narrowBus, memory, new Context8086.Bus() {});
        if (TRACED_DATA_TRANSFERS.contains(opcode)) {
            memory.trace = cpu;
            memory.accesses = new ArrayList<>();
        }
        cpu.reset();
        cpu.general[0] = start[0];
        cpu.general[1] = start[2];
        cpu.general[2] = start[3];
        cpu.general[3] = start[1];
        System.arraycopy(start, SP, cpu.general, 4, 4);
        cpu.segments[0] = start[7];
        cpu.segments[1] = start[CS];
        cpu.segments[2] = start[SS];
        cpu.segments[3] = start[6];
        cpu.flags = start[FLAGS];
        cpu.goTo(physical(start[CS], start[IP]));

        if (clockCheck != ClockCheck.NONE) {
            ByteBuffer queue = initial.get("QUEU");
            if (queue != null) {
                byte[] prefetched = new byte[queue.getInt()];
                queue.get(prefetched);
                cpu.restorePrefetch(prefetched);
            }
        }

        // Some captures run multiple instructions. A REP instruction counts once, even though dispatch yields per iteration.
        ByteBuffer bytes = parts.get("BYTS");
        int length = bytes.getInt();
        assertTrue("Empty instruction encoding", length > 0);
        assertEquals("Instruction encoding size", length, bytes.remaining());
        int elapsed = 0;
        int startClock = 0;
        for (int executed = 0; executed < length; executed += cpu.instruction.length) {
            assertFalse("CPU halted before the end of the capture", cpu.halted);
            cpu.dispatch();
            if (executed == 0) startClock = cpu.firstInstructionByteClock();
            elapsed += cpu.elapsed();
            while (cpu.isRepeating()) {
                cpu.dispatch();
                elapsed += cpu.elapsed();
            }
            if (executed + cpu.instruction.length > length) {
                fail("Instruction length " + (executed + cpu.instruction.length) + " exceeds capture length " + length);
            }
        }
        if (memory.trace != null) {
            checkDataTransfers(parts.get("CYCL"), narrowBus, memory.accesses, startClock);
            memory.trace = null;
        }
        if (clockCheck == ClockCheck.ALL || clockCheck == ClockCheck.MEMORY_ONLY && cpu.instruction.mode != 3) {
            // Hardware captures run from consuming the first instruction byte to the start of the next instruction.
            int clocks = elapsed + cpu.clocksUntilNextInstructionByte() - startClock;
            ByteBuffer capture = parts.get("CYCL");
            assertEquals("Clocks between instruction boundaries", capture.getInt(0) - firstCapturedOpcode(capture), clocks);
        }

        int[] actual = {cpu.general[0], cpu.general[3], cpu.general[1], cpu.general[2],
                cpu.segments[1], cpu.segments[2], cpu.segments[3], cpu.segments[0],
                cpu.general[4], cpu.general[5], cpu.general[6], cpu.general[7], cpu.ip, cpu.flags};
        for (int i = 0; i < REGISTERS.length; i++) {
            compare(REGISTERS[i], expected[i], actual[i], masks[i]);
        }

        Map<Integer, Integer> ramMasks = new HashMap<>();
        if (parts.containsKey("EXCP")) {
            ByteBuffer exception = parts.get("EXCP");
            exception.get();
            maskStackFlags(ramMasks, exception.getInt(), expected[SS], masks[FLAGS]);
        } else if (narrowBus && DIVIDE.contains(opcode) && expected[CS] == 0 && expected[IP] == 0x400
                && expected[SP] == ((start[SP] - 6) & 0xffff)) {
            // MOO 1.0 does not record EXCP. The 8088 corpus installs INT 0 at 0000:0400.
            maskStackFlags(ramMasks, physical(start[SS], (start[SP] - 2) & 0xffff), start[SS], masks[FLAGS]);
        }
        for (Map.Entry<Integer, Byte> cell : expectedRam.entrySet()) {
            int address = cell.getKey();
            int mask = ramMasks.getOrDefault(address, 0xff);
            int value = Byte.toUnsignedInt(cell.getValue());
            int observed = Byte.toUnsignedInt(memory.read(address));
            if (((value ^ observed) & mask) != 0) compare(String.format("RAM[%05X]", address), value, observed, mask);
        }
        for (int address : memory.data.keySet()) {
            if (!expectedRam.containsKey(address)) fail(String.format("Unexpected write to RAM[%05X]", address));
        }
    }

    private static int firstCapturedOpcode(ByteBuffer capture) {
        int count = capture.getInt(0);
        for (int clock = 0; clock < count; clock++) {
            if (capture.get(4 + clock * CAPTURE_CLOCK_BYTES + 13) == 1) return clock;
        }
        throw new AssertionError("Capture is missing its first instruction byte");
    }

    private static void checkDataTransfers(ByteBuffer capture, boolean narrowBus, List<MemoryAccess> accesses, int startClock) {
        ByteBuffer clocks = capture.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int count = clocks.getInt();
        int firstOpcode = firstCapturedOpcode(capture);
        // The pinned 8086 captures use different bus status values from the 8088 captures.
        int memoryReadStatus = narrowBus ? 3 : 5;
        int memoryWriteStatus = memoryReadStatus + 1;
        int address = 0;
        int transferStatus = -1;
        for (int clock = 0; clock < count; clock++) {
            int row = clocks.position() + clock * CAPTURE_CLOCK_BYTES;
            int phase = clocks.get(row + 12);
            if (phase == 1) {
                transferStatus = clocks.get(row + 11);
                address = clocks.getInt(row + 1);
            } else if (phase == 3 || phase == 5) {
                if (transferStatus != memoryReadStatus && transferStatus != memoryWriteStatus) continue;
                // T3 and any wait states precede the clock that samples data.
                int nextPhase = clock + 1 < count ? clocks.get(row + CAPTURE_CLOCK_BYTES + 12) : 4;
                if (nextPhase == 5) continue;
                int sampleClock = startClock + clock - firstOpcode + 1;
                boolean written = transferStatus == memoryWriteStatus;
                int transferAddress = address;
                assertTrue(String.format("Expected %s of %05X on clock %d", written ? "write" : "read",
                                transferAddress, sampleClock - startClock), accesses.stream().anyMatch(
                        access -> access.matches(transferAddress, sampleClock, written)));
            }
        }
    }

    private static final class MemoryAccess {
        private final int address, clock;
        private final boolean write;

        MemoryAccess(int address, int clock, boolean write) {
            this.address = address;
            this.clock = clock;
            this.write = write;
        }

        boolean matches(int address, int clock, boolean write) {
            return this.address == address && this.clock == clock && this.write == write;
        }
    }

    private static void compare(String name, int expected, int actual, int mask) {
        if (((expected ^ actual) & mask) != 0) {
            fail(String.format("%s expected %04X, got %04X (mask %04X)", name, expected, actual, mask));
        }
    }

    private static void maskStackFlags(Map<Integer, Integer> masks, int address, int segment, int flagMask) {
        int offset = (address - (segment << 4)) & 0xffff;
        masks.put(address, flagMask & 0xff);
        masks.put(physical(segment, (offset + 1) & 0xffff), flagMask >>> 8);
    }

    private static int physical(int segment, int offset) {
        return ((segment << 4) + offset) & EmulatorEngine.ADDRESS_MASK;
    }

    private static String opcode(Path file) {
        return file.getFileName().toString().split("\\.MOO", 2)[0].toUpperCase(Locale.ROOT);
    }

    private static Set<String> revocations(Path path) throws IOException {
        return Files.readAllLines(path).stream().map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("#")).collect(Collectors.toSet());
    }

    private static ByteBuffer readPayload(DataInputStream input) throws IOException {
        int size = Integer.reverseBytes(input.readInt());
        byte[] bytes = input.readNBytes(size);
        if (bytes.length != size) throw new EOFException("Truncated MOO chunk");
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static Map<String, ByteBuffer> chunks(ByteBuffer input) {
        Map<String, ByteBuffer> result = new HashMap<>();
        while (input.hasRemaining()) {
            String tag = ascii(input, 4);
            int size = input.getInt();
            ByteBuffer payload = input.slice().order(ByteOrder.LITTLE_ENDIAN);
            payload.limit(size);
            result.put(tag, payload);
            input.position(input.position() + size);
        }
        return result;
    }

    private static void readRegisters(ByteBuffer input, int[] registers) {
        int bits = Short.toUnsignedInt(input.getShort());
        for (int i = 0; i < registers.length; i++) {
            if ((bits & (1 << i)) != 0) registers[i] = Short.toUnsignedInt(input.getShort());
        }
    }

    private static Map<Integer, Byte> readRam(ByteBuffer input) {
        int count = input.getInt();
        Map<Integer, Byte> data = new HashMap<>();
        for (int i = 0; i < count; i++) data.put(input.getInt(), input.get());
        return data;
    }

    private static String ascii(ByteBuffer input, int length) {
        byte[] bytes = new byte[length];
        input.get(bytes);
        return new String(bytes, US_ASCII);
    }

    private static String hex(ByteBuffer input) {
        StringBuilder text = new StringBuilder();
        while (input.hasRemaining()) {
            int value = Byte.toUnsignedInt(input.get());
            text.append(Character.forDigit(value >>> 4, 16)).append(Character.forDigit(value & 15, 16));
        }
        input.rewind();
        return text.toString();
    }

    private static final class Memory extends AbstractMemoryContext<Byte> {
        @Override
        public String getName() {
            return "Test memory";
        }

        private final Map<Integer, Byte> data;
        private EmulatorEngine trace;
        private List<MemoryAccess> accesses;

        Memory(Map<Integer, Byte> data) { this.data = data; }

        @Override
        public Byte read(int address) {
            record(address, false);
            return data.getOrDefault(address, (byte) 0);
        }
        @Override public Byte[] read(int address, int count) {
            Byte[] result = new Byte[count];
            for (int i = 0; i < count; i++) result[i] = read(address + i);
            return result;
        }
        @Override
        public void write(int address, Byte value) {
            record(address, true);
            data.put(address, value);
        }

        private void record(int address, boolean write) {
            if (trace == null) return;
            accesses.add(new MemoryAccess(address, trace.elapsed(), write));
        }
        @Override public void write(int address, Byte[] values, int count) {
            for (int i = 0; i < count; i++) write(address + i, values[i]);
        }
        @Override public Class<Byte> getCellTypeClass() { return Byte.class; }
        @Override public int getSize() { return 1 << 20; }
        @Override public void clear() { data.clear(); }
    }
}
