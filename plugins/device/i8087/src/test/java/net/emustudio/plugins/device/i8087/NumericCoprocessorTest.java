/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.i8087;

import net.emustudio.emulib.plugin.memory.MemoryContext;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.*;

public class NumericCoprocessorTest {
    private static final int INPUT = 0x100, OUTPUT = 0x200;
    private final NumericCoprocessor chip = new NumericCoprocessor(true);
    private final ByteBuffer ram = ByteBuffer.allocate(1 << 20).order(ByteOrder.LITTLE_ENDIAN);
    private final MemoryContext<Byte> memory = createMemory();

    @Test
    public void detectsResetControlThenAddsAndPopsThroughMemory() {
        memoryInstruction(0xd9, 0x3e, OUTPUT); // FNSTCW
        assertEquals(0x03ff, ram.getShort(OUTPUT));
        ram.putFloat(INPUT, 2.5f);
        memoryInstruction(0xd9, 0x06, INPUT); // FLD m32real
        registers(0xd9, 0xe8); // FLD1
        registers(0xde, 0xc1); // FADDP ST(1), ST
        memoryInstruction(0xdd, 0x1e, OUTPUT); // FSTP m64real
        assertEquals(3.5, ram.getDouble(OUTPUT), 0);
        memoryInstruction(0xdd, 0x3e, OUTPUT); // FNSTSW
        assertEquals(0, ram.getShort(OUTPUT));
    }

    @Test
    public void integerRoundingFollowsAllFourModesAndPreservesExtendedPrecision() {
        int[] positive = {2, 2, 3, 2};
        int[] negative = {-2, -3, -2, -2};
        for (int mode = 0; mode < 4; mode++) {
            ram.putShort(INPUT, (short) (0x03ff | mode << 10));
            memoryInstruction(0xd9, 0x2e, INPUT); // FLDCW
            ram.putDouble(INPUT, 2.5);
            memoryInstruction(0xdd, 0x06, INPUT);
            memoryInstruction(0xdf, 0x1e, OUTPUT);
            assertEquals(positive[mode], ram.getShort(OUTPUT));
            ram.putDouble(INPUT, -2.5);
            memoryInstruction(0xdd, 0x06, INPUT);
            memoryInstruction(0xdf, 0x1e, OUTPUT);
            assertEquals(negative[mode], ram.getShort(OUTPUT));
        }

        ram.putLong(INPUT, Long.MAX_VALUE);
        memoryInstruction(0xdf, 0x2e, INPUT); // FILD m64int
        registers(0xd9, 0xe8);
        registers(0xde, 0xe9); // FSUBP ST(1), ST
        memoryInstruction(0xdf, 0x3e, OUTPUT);
        assertEquals(Long.MAX_VALUE - 1, ram.getLong(OUTPUT));
    }

    @Test
    public void saveRestorePreservesTheOriginalPhysicalPointersAndRegisterImage() {
        ram.putLong(INPUT, 0x8000000000000001L);
        ram.putShort(INPUT + 8, (short) 0x3fff);
        memoryInstruction(0xdb, 0x2e, INPUT); // FLD m80real
        memoryInstruction(0xdd, 0x36, OUTPUT); // FNSAVE
        assertEquals(0x3fff, ram.getShort(OUTPUT + 4) & 0xffff); // Only physical register 7 was in use.
        assertEquals(0x0123, ram.getShort(OUTPUT + 6) & 0xffff);
        assertEquals(0xa32e, ram.getShort(OUTPUT + 8) & 0xffff);
        assertEquals(INPUT, ram.getShort(OUTPUT + 10) & 0xffff);
        assertEquals(0x8000000000000001L, ram.getLong(OUTPUT + 14));
        memoryInstruction(0xdd, 0x26, OUTPUT); // FRSTOR
        memoryInstruction(0xdb, 0x3e, OUTPUT); // FSTP m80real
        assertEquals(0x8000000000000001L, ram.getLong(OUTPUT));
        assertEquals(0x3fff, ram.getShort(OUTPUT + 8));
    }

    @Test
    public void packedDecimalAndMemoryBusWrapOnBothBusWidths() {
        for (boolean wideBus : new boolean[]{false, true}) {
            chip.reset();
            ram.put(0xffffd, (byte) 0x78).put(0xffffe, (byte) 0x56).put(0xfffff, (byte) 0x34)
                    .put(0, (byte) 0x12).put(6, (byte) 0x80);
            chip.escape(0xdf, 0x26, 0xa0123, 0xffffd, 0x5678); // FBLD m80bcd
            drain(wideBus);
            memoryInstruction(0xdf, 0x36, OUTPUT); // FBSTP m80bcd
            assertEquals(0x12345678, ram.getInt(OUTPUT));
            assertEquals(0x80, ram.get(OUTPUT + 9) & 0xff);
        }
    }

    @Test
    public void unmaskedExceptionHoldsBusyAndClearReleasesIt() {
        ram.putShort(INPUT, (short) 0x03fb); // Unmask divide-by-zero, keep IEM set.
        memoryInstruction(0xd9, 0x2e, INPUT);
        registers(0xd9, 0xe8);
        registers(0xd9, 0xee);
        chip.escape(0xd8, 0xf9, 0xa0123, -1, 0); // FDIVR ST, ST(1)
        chip.advance(1000);
        assertFalse(chip.interruptRequested());
        assertTrue(chip.testWhileWaiting());
        assertTrue(chip.interruptRequested());
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(0x8084, ram.getShort(OUTPUT) & 0x8084);

        registers(0xdb, 0xe2); // FNCLEX
        assertFalse(chip.interruptRequested());
        assertFalse(chip.testWhileWaiting());
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(0, ram.getShort(OUTPUT) & 0x8084);
    }

    @Test
    public void maskedDivideByZeroStoresInfinityAndSetsStatus() {
        registers(0xd9, 0xe8);
        registers(0xd9, 0xee);
        registers(0xd8, 0xf9);
        assertFalse(chip.testWhileWaiting());
        memoryInstruction(0xdd, 0x1e, OUTPUT);
        assertEquals(0x7ff0000000000000L, ram.getLong(OUTPUT));
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(4, ram.getShort(OUTPUT) & 0x8084);
    }

    @Test
    public void unmaskedPrecisionStillStoresTheRoundedResult() {
        ram.putShort(INPUT, (short) 0x035f);
        memoryInstruction(0xd9, 0x2e, INPUT);
        ram.putFloat(INPUT, 2.5f);
        memoryInstruction(0xd9, 0x06, INPUT);
        memoryInstruction(0xdf, 0x1e, OUTPUT);
        assertEquals(2, ram.getShort(OUTPUT));
        assertTrue(chip.interruptRequested());
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(0x80a0, ram.getShort(OUTPUT) & 0xb8a0);
    }

    @Test
    public void denormalShortRealLoadsAsAn8087Unnormal() {
        ram.putInt(INPUT, 1);
        memoryInstruction(0xd9, 0x06, INPUT);
        registers(0xd9, 0xe5); // FXAM
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(2, ram.getShort(OUTPUT) & 0x4702);
        memoryInstruction(0xdb, 0x3e, OUTPUT);
        assertEquals(1L << 40, ram.getLong(OUTPUT));
        assertEquals(0x3f81, ram.getShort(OUTPUT + 8)); // -126 with the temporary-real bias.
    }

    @Test
    public void shortArithmeticPrecisionRoundsBeforeTheResultIsStored() {
        ram.putShort(INPUT, (short) 0x00ff); // 24-bit precision.
        memoryInstruction(0xd9, 0x2e, INPUT);
        ram.putInt(INPUT, 16777216);
        memoryInstruction(0xdb, 0x06, INPUT);
        registers(0xd9, 0xe8);
        registers(0xde, 0xc1);
        memoryInstruction(0xdb, 0x1e, OUTPUT);
        assertEquals(16777216, ram.getInt(OUTPUT));
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(32, ram.getShort(OUTPUT) & 63);
    }

    @Test
    public void choppingAnOverflowReturnsInfinityOnThe8087() {
        ram.putShort(INPUT, (short) 0x0fff);
        memoryInstruction(0xd9, 0x2e, INPUT);
        ram.putDouble(INPUT, 1e100);
        memoryInstruction(0xdd, 0x06, INPUT);
        memoryInstruction(0xd9, 0x1e, OUTPUT);
        assertEquals(0x7f800000, ram.getInt(OUTPUT));
        memoryInstruction(0xdd, 0x3e, OUTPUT);
        assertEquals(0x28, ram.getShort(OUTPUT) & 63);
    }

    @Test
    public void squareRootLogarithmAndPartialRemainderUseTheNumericStack() {
        ram.putFloat(INPUT, 9.0f);
        memoryInstruction(0xd9, 0x06, INPUT);
        registers(0xd9, 0xfa); // FSQRT
        memoryInstruction(0xd9, 0x1e, OUTPUT);
        assertEquals(3.0f, ram.getFloat(OUTPUT), 0);

        registers(0xd9, 0xe8);
        ram.putFloat(INPUT, 8.0f);
        memoryInstruction(0xd9, 0x06, INPUT);
        registers(0xd9, 0xf1); // FYL2X
        ram.putFloat(INPUT, 23.0f);
        memoryInstruction(0xd9, 0x06, INPUT);
        registers(0xd9, 0xf8); // FPREM
        memoryInstruction(0xd9, 0x1e, OUTPUT);
        assertEquals(2.0f, ram.getFloat(OUTPUT), 0);
    }

    private void registers(int opcode, int modRm) {
        chip.escape(opcode, modRm, 0xa0123, -1, 0);
        drain(false);
    }

    private void memoryInstruction(int opcode, int modRm, int address) {
        chip.escape(opcode, modRm, 0xa0123, address, ram.getShort(address) & 0xffff);
        drain(false);
    }

    private void drain(boolean wideBus) {
        chip.advance(1000);
        while (chip.isBusRequested()) {
            chip.grantBusCycle(memory, wideBus);
            chip.advance(1000);
        }
    }

    @SuppressWarnings("unchecked")
    private MemoryContext<Byte> createMemory() {
        MemoryContext<Byte> context = mock(MemoryContext.class);
        expect(context.read(anyInt())).andStubAnswer(() -> ram.get((int) getCurrentArgument(0)));
        context.write(anyInt(), anyObject(Byte.class));
        expectLastCall().andStubAnswer(() -> {
            ram.put((int) getCurrentArgument(0), (byte) getCurrentArgument(1));
            return null;
        });
        replay(context);
        return context;
    }
}
