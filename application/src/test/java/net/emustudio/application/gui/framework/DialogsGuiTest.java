/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.io.FileType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static net.emustudio.emulib.application.ui.Dialogs.Answer.*;
import static org.junit.Assert.*;

public class DialogsGuiTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final DialogsGui dialogs = new DialogsGui(new EmuStudioGui());

    @Test
    public void messagesReturnOnceClosedAndQuestionsReturnTheClickedAnswer() throws Exception {
        dialogs.setParent(showFrame(onEdt(() -> new JFrame("parent"))));

        closeMessage("Error", () -> dialogs.showError("Broken", "Error"));
        closeMessage("Information", () -> dialogs.showInfo("FYI", "Information"));
        Dialogs.Answer yes = answer("Yes?", "Yes");
        Dialogs.Answer no = answer("No?", "No");
        Dialogs.Answer cancel = answer("Cancel?", "Cancel");

        assertEquals(List.of(YES, NO, CANCEL), List.of(yes, no, cancel));
    }

    @Test
    public void questionShowsOnlyTheRequestedButtonsInOrder() throws Exception {
        FutureTask<Dialogs.Answer> answer = startDialogCall(() -> dialogs.ask("Proceed?", "Custom buttons", NO, YES));
        JDialog dialog = dialogTitled("Custom buttons");
        JOptionPane options = findComponent(dialog, JOptionPane.class, pane -> true);

        String[] labels = onEdt(() -> Arrays.stream(options.getOptions()).map(Object::toString).toArray(String[]::new));
        triggerButton(findButton(dialog, "Yes"));

        assertArrayEquals(new String[]{"No", "Yes"}, labels);
        assertEquals(YES, answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void inputDialogsParseTheTypedValue() throws Exception {
        Optional<String> name = type("Name", "emu", () -> dialogs.readString("Name?", "Name", null));
        Optional<Integer> value = type("Value", "0x10", () -> dialogs.readInteger("Value?", "Value", null));
        Optional<Double> rate = type("Rate", "12.5", () -> dialogs.readDouble("Rate?", "Rate", null));

        assertEquals(Optional.of("emu"), name);
        assertEquals(Optional.of(16), value);
        assertEquals(Optional.of(12.5), rate);
    }

    @Test
    public void saveChooserAppendsMissingExtensionAndCancelledChoosersReturnNothing() throws Exception {
        Path directory = temporaryFolder.newFolder("chooser").toPath();
        List<FileType> text = List.of(new FileType("Text", "txt"));

        Optional<Path> appended = choose("Save", directory.resolve("program"),
                () -> dialogs.chooseFile("Save", "Save", directory, true, text));
        Optional<Path> kept = choose("Save as", directory.resolve("already.txt"),
                () -> dialogs.chooseFile("Save as", "Save", directory, true, text));
        Optional<Path> chosenDirectory = choose("Directory", directory,
                () -> dialogs.chooseDirectory("Directory", "Choose", directory));
        Optional<Path> cancelledFile = choose("Open", null,
                () -> dialogs.chooseFile("Open", "Open", null, false, text));
        Optional<Path> cancelledDirectory = choose("Default directory", null,
                () -> dialogs.chooseDirectory("Default directory", "Choose", null));

        assertEquals(Optional.of(directory.resolve("program.txt")), appended);
        assertEquals(Optional.of(directory.resolve("already.txt")), kept);
        assertEquals(Optional.of(directory), chosenDirectory);
        assertEquals(Optional.empty(), cancelledFile);
        assertEquals(Optional.empty(), cancelledDirectory);
    }

    @Test
    public void consecutiveInputsStayInteractiveInsideModalSettings() throws Exception {
        JFrame frame = showFrame(onEdt(() -> new JFrame("parent")));
        JDialog memory = showDialog(onEdt(() -> new JDialog(frame, "Byte Operating Memory", false)));
        JDialog settings = onEdt(() -> new JDialog(memory, "Memory Settings", true));
        dialogs.setParent(frame);
        runOnEdt(() -> {
            settings.add(new JButton("Add ROM range"));
            settings.pack();
            memory.pack();
            frame.pack();
            frame.setVisible(true);
            memory.setVisible(true);
            SwingUtilities.invokeLater(() -> settings.setVisible(true));
        });
        waitForWindow(JDialog.class, dialog -> dialog == settings);

        Robot robot = new Robot();

        FutureTask<Optional<Integer>> inputTask = startDialogCall(() ->
                dialogs.readInteger("Enter FROM address:", "Add ROM range", 0).flatMap(from ->
                        dialogs.readInteger("Enter TO address:", "Add ROM range", 0)));
        JDialog from = dialogTitled("Add ROM range");

        assertSame(settings, onEdt(from::getOwner));

        click(robot, findButton(from, "OK"));
        JDialog to = waitForWindow(JDialog.class, dialog -> dialog != from && "Add ROM range".equals(dialog.getTitle()));
        JTextField toField = findComponent(to, JTextField.class, field -> true);
        click(robot, toField);

        assertSame(settings, onEdt(to::getOwner));
        assertTrue(onEdt(toField::isFocusOwner));

        press(robot, KeyEvent.VK_END, KeyEvent.VK_7);

        assertEquals("07", onEdt(toField::getText));

        press(robot, KeyEvent.VK_ESCAPE);

        assertEquals(Optional.empty(), inputTask.get(5, TimeUnit.SECONDS));
        assertTrue(onEdt(settings::isShowing));
    }

    private void closeMessage(String title, Runnable show) throws Exception {
        FutureTask<Void> shown = startDialogCall(() -> {
            show.run();
            return null;
        });
        runOnEdt(dialogTitled(title)::dispose);
        shown.get(5, TimeUnit.SECONDS);
    }

    private Dialogs.Answer answer(String title, String button) throws Exception {
        FutureTask<Dialogs.Answer> answer = startDialogCall(() -> dialogs.ask("Proceed?", title));
        triggerButton(findButton(dialogTitled(title), button));
        return answer.get(5, TimeUnit.SECONDS);
    }

    private <T> Optional<T> type(String title, String text, Callable<Optional<T>> read) throws Exception {
        FutureTask<Optional<T>> value = startDialogCall(read);
        JDialog dialog = dialogTitled(title);
        setText(findComponent(dialog, JTextField.class, field -> true), text);
        triggerButton(findButton(dialog, "OK"));
        return value.get(5, TimeUnit.SECONDS);
    }

    private Optional<Path> choose(String title, Path selection, Callable<Optional<Path>> choose) throws Exception {
        FutureTask<Optional<Path>> chosen = startDialogCall(choose);
        JFileChooser chooser = findComponent(dialogTitled(title), JFileChooser.class, component -> true);
        runOnEdt(() -> {
            if (selection == null) {
                chooser.cancelSelection();
            } else {
                chooser.setSelectedFile(selection.toFile());
                chooser.approveSelection();
            }
        });
        return chosen.get(5, TimeUnit.SECONDS);
    }

    private JDialog dialogTitled(String title) {
        return waitForWindow(JDialog.class, dialog -> title.equals(dialog.getTitle()));
    }

    private <T> FutureTask<T> startDialogCall(Callable<T> callable) {
        FutureTask<T> task = new FutureTask<>(callable);
        SwingUtilities.invokeLater(task);
        return task;
    }

    private void click(Robot robot, JComponent component) {
        Point center = onEdt(() -> {
            Point location = component.getLocationOnScreen();
            location.translate(component.getWidth() / 2, component.getHeight() / 2);
            return location;
        });
        robot.mouseMove(center.x, center.y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
    }

    private void press(Robot robot, int... keys) {
        for (int key : keys) {
            robot.keyPress(key);
            robot.keyRelease(key);
        }
        robot.waitForIdle();
    }
}
