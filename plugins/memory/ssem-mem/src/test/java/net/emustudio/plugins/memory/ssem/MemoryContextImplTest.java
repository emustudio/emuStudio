/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.memory.ssem;

import net.emustudio.emulib.plugin.memory.MemoryListener;
import org.junit.Test;

import static org.easymock.EasyMock.*;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class MemoryContextImplTest {
    private final MemoryContextImpl context = new MemoryContextImpl();

    @Test
    public void testReadWithoutWriteReturnsZero() {
        assertEquals(0L, (long) context.read(10));
    }

    @Test
    public void testWriteReallyWritesCorrectValueAtCorrectLocation() {
        context.write(10, (byte) 134);
        assertEquals((byte) 134, (byte) context.read(10));
        assertEquals((byte) 134, (byte) context.peek(10));
    }

    @Test
    public void testWriteManyThenReadMany() {
        context.write(126, new Byte[]{1, 2});
        assertArrayEquals(new Byte[]{0, 1, 2}, context.read(125, 3));
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testReadAtInvalidLocationThrows() {
        context.read(-1);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testPeekAfterTheEndThrows() {
        context.peek(MemoryContextImpl.NUMBER_OF_CELLS);
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testReadManyOverTheEndThrows() {
        context.read(126, 3);
    }

    @Test
    public void testWriteManyOverTheEndThrowsAndWritesNothing() {
        try {
            context.write(126, new Byte[]{1, 2, 3});
        } catch (IndexOutOfBoundsException e) {
            assertEquals(0, (byte) context.peek(126));
            return;
        }
        throw new AssertionError("Expected IndexOutOfBoundsException");
    }

    @Test
    public void testAfterReadNoObserversAreNotified() {
        MemoryListener listener = createMock(MemoryListener.class);
        replay(listener);

        context.addMemoryListener(listener);
        context.read(10);
        context.read(10, 4);
        context.peek(10);
        context.peekWord(2);

        verify(listener);
    }

    @Test
    public void testAfterWriteObserversAreNotified() {
        MemoryListener listener = createMock(MemoryListener.class);
        listener.memoryChanged(10, 10);
        listener.memoryChanged(20, 23);
        expectLastCall().times(2);
        replay(listener);

        context.addMemoryListener(listener);
        context.write(10, (byte) 134);
        context.write(20, new Byte[]{1, 2, 3, 4});
        context.writeWord(5, 7);

        verify(listener);
    }

    @Test
    public void testAfterClearObserversAreNotifiedAboutAllCells() {
        context.write(5, (byte) 1);
        MemoryListener listener = createMock(MemoryListener.class);
        listener.memoryChanged(0, MemoryContextImpl.NUMBER_OF_CELLS - 1);
        expectLastCall().once();
        replay(listener);

        context.addMemoryListener(listener);
        context.clear();

        verify(listener);
        assertEquals(0, (byte) context.peek(5));
    }

    @Test
    public void testWordBitZeroIsTheFirstBitOfTheLine() {
        // STO 22 as compiled by as-ssem
        context.write(4, new Byte[]{0x68, 0x06, 0, 0});

        int word = context.peekWord(1);
        assertEquals(22, word & 0x1F);
        assertEquals(3, (word >>> 13) & 7);
    }

    @Test
    public void testWriteWordIsReadBack() {
        context.writeWord(31, 0x80000001);

        assertEquals(0x80000001, context.peekWord(31));
        assertArrayEquals(new Byte[]{(byte) 0x80, 0, 0, 1}, context.read(124, 4));
    }

    @Test(expected = IndexOutOfBoundsException.class)
    public void testWordOfInvalidLineThrows() {
        context.peekWord(32);
    }
}
