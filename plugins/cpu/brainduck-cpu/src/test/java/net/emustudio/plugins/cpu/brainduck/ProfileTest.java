/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.cpu.brainduck;

import org.junit.Test;

import static net.emustudio.plugins.cpu.brainduck.CpuFixture.program;
import static org.junit.Assert.*;

public class ProfileTest {

    private static Profile profile(String source, int... breakpoints) {
        byte[] code = program(source);
        boolean[] marks = new boolean[code.length];
        for (int breakpoint : breakpoints) {
            marks[breakpoint] = true;
        }
        return Profile.build(code, marks);
    }

    @Test
    public void testBracketsJumpAfterTheirPair() {
        Profile profile = profile("+[[-]>]");

        assertEquals(7, profile.jump(1));
        assertEquals(2, profile.jump(6));
        assertEquals(5, profile.jump(2));
        assertEquals(3, profile.jump(4));
        assertEquals(Profile.NO_MATCH, profile.jump(0));
    }

    @Test
    public void testUnmatchedBrackets() {
        Profile profile = profile("[+]]");

        assertEquals(Profile.NO_MATCH, profile.jump(3));
        assertEquals(Profile.NO_MATCH, profile("[+").jump(0));
    }

    @Test
    public void testLoopLevels() {
        Profile profile = profile("+[>[-]<]");

        assertEquals(0, profile.level(0));
        assertEquals(0, profile.level(1));
        assertEquals(1, profile.level(2));
        assertEquals(1, profile.level(3));
        assertEquals(2, profile.level(4));
        assertEquals(1, profile.level(5));
        assertEquals(0, profile.level(7));
    }

    @Test
    public void testRepeatedInstructions() {
        Profile profile = profile("+++>>.-");

        assertEquals(Profile.REPEAT, profile.kind(0));
        assertEquals(3, profile.count(0));
        assertEquals(2, profile.count(1));
        assertEquals(Profile.NONE, profile.kind(2));
        assertEquals(2, profile.count(3));
        assertEquals(Profile.NONE, profile.kind(5));
    }

    @Test
    public void testBreakpointSplitsRepeatedInstructions() {
        Profile profile = profile("++++", 2);

        assertEquals(2, profile.count(0));
        assertEquals(2, profile.count(2));
    }

    @Test
    public void testInputIsNotRepeated() {
        assertEquals(Profile.NONE, profile(",,,").kind(0));
    }

    @Test
    public void testCopyLoop() {
        Profile profile = profile("[>++>-<<-]");

        assertEquals(Profile.COPY, profile.kind(0));
        Profile.Loop loop = profile.loop(0);
        assertEquals(0, loop.minOffset);
        assertEquals(2, loop.maxOffset);
        assertEquals(2, loop.targets());
        assertEquals(1, loop.offset(0));
        assertEquals(2, loop.factor(0));
        assertEquals(2, loop.offset(1));
        assertEquals(-1, loop.factor(1));
        assertEquals(1 + 3 * 9, loop.cycles(3));
    }

    @Test
    public void testClearLoopIsCopyWithoutTargets() {
        Profile profile = profile("[-]");

        assertEquals(Profile.COPY, profile.kind(0));
        assertEquals(0, profile.loop(0).targets());
    }

    @Test
    public void testLoopWhichDoesNotDecrementTheCellOnceIsNotCopy() {
        assertEquals(Profile.NONE, profile("[--]").kind(0));
        assertEquals(Profile.NONE, profile("[+]").kind(0));
        assertEquals(Profile.NONE, profile("[>-]").kind(0));
        assertEquals(Profile.NONE, profile("[-.]").kind(0));
        assertEquals(Profile.NONE, profile("[-[-]]").kind(0));
    }

    @Test
    public void testScanLoop() {
        Profile profile = profile("[<<]");

        assertEquals(Profile.SCAN, profile.kind(0));
        assertEquals(-2, profile.loop(0).step);
        assertEquals(-2, profile.loop(0).minOffset);
        assertEquals(Profile.NONE, profile("[<>]").kind(0));
    }

    @Test
    public void testBreakpointInLoopPreventsOptimization() {
        assertEquals(Profile.NONE, profile("[-]", 1).kind(0));
        assertEquals(Profile.NONE, profile("[-]", 2).kind(0));
        assertEquals(Profile.COPY, profile("[-]", 0).kind(0));
    }
}
