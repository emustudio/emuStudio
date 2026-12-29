/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging.listing;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static net.emustudio.application.debugging.listing.MockHelper.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CallFlowTest {

    @Test(expected = NullPointerException.class)
    public void testCreateInstanceNullDisassemblerThrows() {
        new CallFlow(null);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testTraverseWithFromHigherThanUntilToThrows() {
        CallFlow callFlow = makeCallFlow(0, 6);
        callFlow.traverseUpTo(6, 0, i -> {
        });
    }

    @Test
    public void testTraverseToHigherLocationThanMemorySizeDoesNotThrow() {
        List<Integer> locations = new ArrayList<>();

        CallFlow callFlow = makeCallFlow(0);
        callFlow.traverseUpTo(0, 1000, locations::add);

        for (int i = 0; i < 10; i++) {
            assertEquals(i, locations.get(i).intValue());
        }
    }

    @Test
    public void testFlushCache() {
        CallFlow callFlow = makeCallFlow(0, 1, 2, 3, 4, 5);

        List<Integer> locations = callFlow.getLocations(0, 5);
        assertEquals(Arrays.asList(0, 1, 2, 3, 4, 5), locations);

        callFlow.flushCache(0, 5);

        locations = callFlow.getLocations(0, 5);
        assertEquals(Collections.singletonList(5), locations);
    }

    @Test
    public void getDefaultLongestInstructionSizeIsOne() {
        assertEquals(1, makeCallFlow().getLongestInstructionSize());
    }

    @Test
    public void testKnownFromButEmptyUntilTo() {
        CallFlow callFlow = makeCallFlow(0);
        List<Integer> locations = callFlow.getLocations(0, 9);

        assertEquals(Arrays.asList(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), locations);
    }

    @Test
    public void testEmptyFromButKnownTo() {
        CallFlow callFlow = makeCallFlow(9);
        List<Integer> locations = callFlow.getLocations(0, 9);

        assertEquals(Collections.singletonList(9), locations);
    }

    @Test
    public void testPreviousFromEmptyUntilTo() {
        CallFlow callFlow = makeCallFlow(0);
        List<Integer> locations = callFlow.getLocations(5, 9);

        assertEquals(Arrays.asList(5, 6, 7, 8, 9), locations);
    }

    @Test
    public void testHigherFromEmptyUntilTo() {
        CallFlow callFlow = makeCallFlow(3);
        List<Integer> locations = callFlow.getLocations(0, 5);

        assertEquals(Arrays.asList(3, 4, 5), locations);
    }

    @Test
    public void testKnownFromPreviousUntilTo() {
        CallFlow callFlow = makeCallFlow(3, 5);
        List<Integer> locations = callFlow.getLocations(3, 9);

        assertEquals(Arrays.asList(3, 4, 5, 6, 7, 8, 9), locations);
    }

    @Test
    public void testEmptyFromPreviousUntilTo() {
        CallFlow callFlow = makeCallFlow(5);
        List<Integer> locations = callFlow.getLocations(3, 9);

        assertEquals(Arrays.asList(5, 6, 7, 8, 9), locations);
    }

    @Test
    public void testKnownFromUnfitTo() {
        CallFlow callFlow = makeCallFlowStep(0, 2);
        List<Integer> locations = callFlow.getLocations(0, 3);

        assertEquals(Arrays.asList(0, 2), locations);
    }

    @Test
    public void testUnfitBeforeKnownFromKnownTo() {
        CallFlow callFlow = makeCallFlowStep(2, 6);
        List<Integer> locations = callFlow.getLocations(1, 6);

        assertEquals(Arrays.asList(2, 4, 6), locations);
    }

    @Test
    public void testUnfitAfterKnownFromKnownTo() {
        CallFlow callFlow = makeCallFlowStep(2, 6);
        List<Integer> locations = callFlow.getLocations(3, 6);

        assertEquals(Arrays.asList(2, 4, 6), locations);
    }

    @Test
    public void testUnfitPreviousKnownFromUnfitPreviousKnownTo() {
        CallFlow callFlow = makeCallFlowStep(2, 6);
        List<Integer> locations = callFlow.getLocations(1, 5);

        assertEquals(Arrays.asList(2, 4), locations);
    }

    @Test
    public void testUnfitAfterKnownFromUnfitPreviousKnownTo() {
        CallFlow callFlow = makeCallFlowStep(0, 6);
        List<Integer> locations = callFlow.getLocations(1, 5);

        assertEquals(Arrays.asList(0, 2, 4), locations);
    }

    @Test
    public void testUnfitPreviousKnownFromUnfitAfterKnownTo() {
        CallFlow callFlow = makeCallFlowStep(2, 6);
        List<Integer> locations = callFlow.getLocations(1, 7);

        assertEquals(Arrays.asList(2, 4, 6), locations);
    }

    @Test
    public void testUnfitAfterKnownFromUnfitAfterKnownTo() {
        CallFlow callFlow = makeCallFlowStep(0, 6);
        List<Integer> locations = callFlow.getLocations(1, 7);

        assertEquals(Arrays.asList(0, 2, 4, 6), locations);
    }

    @Test
    public void testUnfitEmptyKnownUnfitEmptyTo() {
        CallFlow callFlow = makeCallFlowStep();
        List<Integer> locations = callFlow.getLocations(0, 5);

        assertEquals(Arrays.asList(0, 2, 4), locations);
    }

    @Test
    public void testSelfModificationKnownFromKnownUntilTo() {
        DecoderStub disasm = makeDisassembler();
        CallFlow callFlow = makeCallFlow(disasm, 2, 4);
        modify(callFlow, disasm, 2, 6);

        List<Integer> locations = callFlow.getLocations(2, 8);

        assertEquals(Arrays.asList(2, 6, 7, 8), locations);
    }

    @Test
    public void testSelfModificationPreviousKnownFromPreviousKnownUntilTo() {
        DecoderStub disasm = makeDisassembler();
        CallFlow callFlow = makeCallFlow(disasm, 2, 4);
        modify(callFlow, disasm, 2, 6);

        List<Integer> locations = callFlow.getLocations(3, 8);

        assertEquals(Arrays.asList(2, 6, 7, 8), locations);
    }

    @Test
    public void testSelfModificationAfterKnownFromPreviousKnownUntilTo() {
        DecoderStub disasm = makeDisassembler();
        CallFlow callFlow = makeCallFlow(disasm, 2, 4);
        modify(callFlow, disasm, 2, 6);

        List<Integer> locations = callFlow.getLocations(1, 8);

        assertEquals(Arrays.asList(2, 6, 7, 8), locations);
    }

    @Test
    public void testSelfModificationKnownFromEmptyUntilTo() {
        DecoderStub disasm = makeDisassembler();
        CallFlow callFlow = makeCallFlow(disasm, 2);
        modify(callFlow, disasm, 2, 6);

        List<Integer> locations = callFlow.getLocations(2, 8);

        assertEquals(Arrays.asList(2, 6, 7, 8), locations);
    }

    @Test
    public void testSelfModificationKnownFromKnownUntilToLonger() {
        DecoderStub disasm = makeDisassembler();
        CallFlow callFlow = makeCallFlow(disasm, 2, 4, 5, 8);
        modify(callFlow, disasm, 2, 6);

        List<Integer> locations = callFlow.getLocations(2, 8);

        assertEquals(Arrays.asList(2, 6, 7, 8), locations);
    }

    @Test
    public void testInvalidLocationBetweenFromAndTo() {
        DecoderStub disasm = makeDisassembler();
        disasm.set(1, 10);
        CallFlow callFlow = makeCallFlow(disasm, 0, 6);

        List<Integer> locations = callFlow.getLocations(0, 8);

        assertEquals(Arrays.asList(0, 1), locations);
    }

    @Test
    public void testNegativeFrom() {
        CallFlow callFlow = makeCallFlow(0);

        List<Integer> locations = callFlow.getLocations(-10, 0);

        assertEquals(Collections.singletonList(0), locations);
    }

    @Test
    public void testNegativeFromAndNegativeTo() {
        CallFlow callFlow = makeCallFlow(0);

        List<Integer> locations = callFlow.getLocations(-10, -5);

        assertEquals(Collections.emptyList(), locations);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testFromIsHigherThanToBothNegative() {
        CallFlow callFlow = makeCallFlow(0);

        callFlow.getLocations(-5, -10);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testFromIsHigherThanTo() {
        CallFlow callFlow = makeCallFlow(0);

        callFlow.getLocations(10, 5);
    }

    @Test
    public void testTraverseBackReturnsPrecedingInstructions() {
        CallFlow callFlow = makeCallFlow(0, 1, 2, 3, 4, 5);
        List<Integer> locations = new ArrayList<>();

        callFlow.traverseBackForInstructionCount(5, 2, locations::add);

        assertEquals(Arrays.asList(4, 3), locations);
    }

    @Test
    public void testFarInstructionsAreSearchedOnlyOnce() {
        int size = 0x10000;
        int[] decoded = {0};
        DecoderStub decoder = makeTwoByteInstructions(size);
        CallFlow callFlow = makeCallFlow(address -> {
            decoded[0]++;
            return decoder.decode(address);
        }, 0, 0xFF00);

        for (int i = 0; i < 100; i++) {
            assertEquals(Arrays.asList(0xFEFC, 0xFEFE, 0xFF00), callFlow.getLocations(0xFEFD, 0xFF00));
        }

        assertTrue("Decoded " + decoded[0] + " instructions", decoded[0] < size);
    }

    @Test
    public void testFarInstructionsMoveAfterMemoryChange() {
        DecoderStub decoder = makeTwoByteInstructions(1000);
        CallFlow callFlow = makeCallFlow(decoder, 0);
        assertEquals(Arrays.asList(900, 902), callFlow.getLocations(900, 902));

        shiftInstructions(decoder, 500);
        callFlow.flushCache(500, 501);

        assertEquals(Arrays.asList(899, 901), callFlow.getLocations(900, 902));
    }

    @Test
    public void testFarInstructionsMoveAfterUnnoticedMemoryChange() {
        DecoderStub decoder = makeTwoByteInstructions(1000);
        CallFlow callFlow = makeCallFlow(decoder, 0);
        callFlow.getLocations(900, 902);

        shiftInstructions(decoder, 500);
        callFlow.forgetWaypoints();

        assertEquals(Arrays.asList(899, 901), callFlow.getLocations(900, 902));
    }

    @Test
    public void testFarInstructionsFollowNewKnownLocation() {
        DecoderStub decoder = makeTwoByteInstructions(1000);
        CallFlow callFlow = makeCallFlow(decoder, 0);
        callFlow.getLocations(900, 902);

        callFlow.updateCache(501);

        assertEquals(Arrays.asList(899, 901), callFlow.getLocations(900, 902));
    }

    private static DecoderStub makeTwoByteInstructions(int size) {
        DecoderStub decoder = new DecoderStub(size);
        for (int i = 0; i < size; i++) {
            decoder.set(i, i + 2);
        }
        return decoder;
    }

    private static void shiftInstructions(DecoderStub decoder, int location) {
        decoder.set(location, location + 1);
    }
}
