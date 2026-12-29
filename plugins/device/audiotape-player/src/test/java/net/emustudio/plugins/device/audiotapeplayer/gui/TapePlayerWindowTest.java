/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer.gui;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class TapePlayerWindowTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testRecentDirectoriesAreNewestExistingOnes() throws IOException {
        List<Path> previous = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            previous.add(folder.newFolder("tapes" + i).toPath());
        }
        List<Path> expected = new ArrayList<>(List.of(previous.get(3)));
        expected.addAll(previous.subList(0, 3));
        expected.addAll(previous.subList(4, 10));
        previous.add(1, folder.getRoot().toPath().resolve("missing"));

        assertEquals(expected, TapePlayerWindow.recentDirectories(expected.get(0), previous));
    }
}
