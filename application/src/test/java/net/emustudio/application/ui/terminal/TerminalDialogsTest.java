/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.ui.terminal;

import com.googlecode.lanterna.input.KeyType;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class TerminalDialogsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private VirtualTerminal terminal;
    private TerminalDialogs dialogs;

    @Before
    public void setUp() throws Exception {
        terminal = new VirtualTerminal();
        dialogs = new TerminalDialogs(terminal.display);
    }

    @After
    public void tearDown() {
        terminal.display.stop();
    }

    @Test
    public void testQuestionReturnsChosenButton() throws Exception {
        CompletableFuture<Dialogs.Answer> answer = async(() -> dialogs.ask("Save changes?", "Exit"));
        terminal.awaitText("Save changes?");

        terminal.press(KeyType.ArrowRight);
        terminal.press(KeyType.Enter);

        assertEquals(Dialogs.Answer.NO, answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testEscapeCancelsQuestion() throws Exception {
        CompletableFuture<Dialogs.Answer> answer = async(() -> dialogs.ask("Save changes?", "Exit"));
        terminal.awaitText("Save changes?");

        terminal.press(KeyType.Escape);

        assertEquals(Dialogs.Answer.CANCEL, answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testWrongNumberIsAskedAgain() throws Exception {
        CompletableFuture<Optional<Integer>> number = async(() -> dialogs.readInteger("Start address", "Load", 0));
        terminal.awaitText("Start address");

        terminal.press(KeyType.Backspace);
        terminal.type("zz");
        terminal.press(KeyType.Enter);
        terminal.awaitText("Invalid number: zz");
        terminal.press(KeyType.Enter);
        terminal.press(KeyType.Backspace);
        terminal.press(KeyType.Backspace);
        terminal.type("0x10");
        terminal.press(KeyType.Enter);

        assertEquals(Optional.of(16), number.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testInitialItemIsSelected() throws Exception {
        CompletableFuture<Optional<Integer>> bank = async(() -> dialogs.choose(
                "Which bank?", "Load", List.of(1, 2, 3), 2, item -> "Bank " + item
        ));
        terminal.awaitText("Which bank?");
        terminal.awaitText("Bank 3");

        terminal.press(KeyType.Enter);

        assertEquals(Optional.of(2), bank.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testLastItemOfLongListIsChosen() throws Exception {
        List<Integer> items = IntStream.range(0, 100).boxed().collect(Collectors.toList());
        CompletableFuture<Optional<Integer>> bank = async(() -> dialogs.choose("", "Load", items, 98, item -> "Bank " + item));
        terminal.awaitText("Bank 98");
        terminal.awaitText("Cancel");

        terminal.press(KeyType.ArrowDown);
        terminal.press(KeyType.Enter);

        assertEquals(Optional.of(99), bank.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testEscapeCancelsChoice() throws Exception {
        CompletableFuture<Optional<String>> choice = async(() -> dialogs.choose("Which?", "Load", List.of("a", "b"), "a", Object::toString));
        terminal.awaitText("Which?");

        terminal.press(KeyType.Escape);

        assertEquals(Optional.empty(), choice.get(5, TimeUnit.SECONDS));
    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnknownInitialItemIsRefused() {
        dialogs.choose("Which?", "Load", List.of("a", "b"), "c", Object::toString);
    }

    @Test
    public void testFileOfTypeIsListedAndTypedNameIsOpened() throws Exception {
        Path program = Files.createFile(folder.getRoot().toPath().resolve("prog.asm"));
        Files.createFile(folder.getRoot().toPath().resolve("notes.txt"));
        CompletableFuture<Optional<Path>> file = async(() -> dialogs.openFile(
                "Open source", folder.getRoot().toPath(), List.of(new FileType("Assembler", "asm"))
        ));
        terminal.awaitText("prog.asm");
        assertFalse(terminal.text().contains("notes.txt"));

        terminal.type("prog.asm");
        terminal.press(KeyType.Enter);

        assertEquals(Optional.of(program), file.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testSavedFileGetsExtensionAndOverwriteIsConfirmed() throws Exception {
        Path program = Files.createFile(folder.getRoot().toPath().resolve("prog.asm"));
        CompletableFuture<Optional<Path>> file = async(() -> dialogs.saveFile(
                "Save source", folder.getRoot().toPath(), List.of(new FileType("Assembler", "asm"))
        ));
        terminal.awaitText("prog.asm");

        terminal.type("prog");
        terminal.press(KeyType.Enter);
        terminal.awaitText("already exists. Overwrite");
        terminal.press(KeyType.Enter);

        assertEquals(Optional.of(program), file.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void testDialogAfterDisplayStoppedIsCancelled() {
        terminal.display.stop();

        assertEquals(Dialogs.Answer.CANCEL, dialogs.ask("Anybody here?", "Question"));
    }

    private static <T> CompletableFuture<T> async(Supplier<T> action) {
        return CompletableFuture.supplyAsync(action, runnable -> new Thread(runnable).start());
    }
}
