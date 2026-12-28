/*
 * This file is part of emuStudio.
 *
 * Copyright (C) 2006-2023  Peter Jakubčo
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package net.emustudio.plugins.device.abstracttape;

import net.emustudio.plugins.device.abstracttape.api.TapeSymbol;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AbstractTapeContextImplTest {
    private final AbstractTapeContextImpl tape = new AbstractTapeContextImpl("Tape");

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void testReadAndWriteUseTheHead() {
        tape.write(0, TapeSymbol.fromInt(1));
        tape.moveRight();
        tape.write(100, TapeSymbol.fromString("a"));

        assertEquals(TapeSymbol.fromString("a"), tape.read(0));
        assertEquals(Optional.of(TapeSymbol.fromInt(1)), tape.getSymbolAt(0));
        tape.moveRight();
        assertEquals(TapeSymbol.EMPTY, tape.read(0));
        assertEquals(2, tape.getSize());
    }

    @Test
    public void testWritingAnEmptySymbolEmptiesTheCell() {
        tape.write(0, TapeSymbol.fromInt(1));
        tape.write(0, TapeSymbol.EMPTY);
        assertTrue(tape.isEmpty());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testWriteRejectsTypesWhichAreNotAccepted() {
        tape.setAcceptTypes(TapeSymbol.Type.NUMBER);
        tape.write(0, TapeSymbol.fromString("a"));
    }

    @Test
    public void testMoveLeftOfBoundedTapeStopsAtZero() {
        tape.setLeftBounded(true);
        tape.write(0, TapeSymbol.fromInt(1));
        assertFalse(tape.moveLeft());
        assertEquals(0, tape.getHeadPosition());
        assertEquals(TapeSymbol.fromInt(1), tape.read(0));
    }

    @Test
    public void testMoveLeftOfUnboundedTapeAddsCellZero() {
        tape.write(0, TapeSymbol.fromInt(1));
        assertTrue(tape.moveLeft());
        assertEquals(0, tape.getHeadPosition());
        assertEquals(TapeSymbol.EMPTY, tape.read(0));
        assertEquals(Optional.of(TapeSymbol.fromInt(1)), tape.getSymbolAt(1));
    }

    @Test
    public void testInsertAndDeleteMoveTheNextSymbolsAndTheHead() {
        tape.append(TapeSymbol.fromInt(1));
        tape.append(TapeSymbol.fromInt(3));
        tape.moveRight();

        tape.insertAt(1, TapeSymbol.fromInt(2));
        assertEquals(List.of("1", "2", "3"), tape.toLines());
        assertEquals(2, tape.getHeadPosition());

        tape.deleteAt(0);
        assertEquals(List.of("2", "3"), tape.toLines());
        assertEquals(1, tape.getHeadPosition());
        assertEquals(TapeSymbol.fromInt(3), tape.read(0));
    }

    @Test
    public void testResetClearsOrRewinds() {
        tape.append(TapeSymbol.fromInt(1));
        tape.moveRight();

        tape.setClearAtReset(false);
        tape.reset();
        assertEquals(0, tape.getHeadPosition());
        assertFalse(tape.isEmpty());

        tape.moveRight();
        tape.setClearAtReset(true);
        tape.reset();
        assertEquals(0, tape.getHeadPosition());
        assertTrue(tape.isEmpty());
    }

    @Test
    public void testChangesAreReported() {
        AtomicInteger changes = new AtomicInteger();
        tape.addChangeListener(changes::incrementAndGet);
        tape.write(0, TapeSymbol.fromInt(1));
        tape.moveRight();
        tape.setTitle("Input");
        assertEquals(3, changes.get());
    }

    @Test
    public void testSaveAndLoadKeepEmptyCellsAndTypes() throws IOException {
        tape.setSymbolAt(0, TapeSymbol.fromInt(5));
        tape.setSymbolAt(2, TapeSymbol.fromString("7"));
        tape.setSymbolAt(3, TapeSymbol.fromString("x"));
        Path file = folder.getRoot().toPath().resolve("tape.txt");
        tape.save(file);
        assertEquals(List.of("5", "", "'7'", "x"), Files.readAllLines(file, StandardCharsets.UTF_8));

        AbstractTapeContextImpl loaded = new AbstractTapeContextImpl("Loaded");
        loaded.moveRight();
        loaded.load(file);
        assertEquals(tape.toLines(), loaded.toLines());
        assertEquals(0, loaded.getHeadPosition());
        assertEquals(Optional.empty(), loaded.getSymbolAt(1));
    }

    @Test
    public void testLoadRejectsSymbolsWhichAreNotAccepted() throws IOException {
        Path file = folder.getRoot().toPath().resolve("tape.txt");
        Files.write(file, List.of("1", "abc"), StandardCharsets.UTF_8);
        tape.setAcceptTypes(TapeSymbol.Type.NUMBER);
        tape.append(TapeSymbol.fromInt(9));
        try {
            tape.load(file);
            fail("The string should be rejected");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("line 2"));
        }
        assertEquals(List.of("9"), tape.toLines());
    }
}
