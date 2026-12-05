/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.framework;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.ui.Dialogs;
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
import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class DialogsGuiTest extends AbstractSwingTest {
    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void messageAndConfirmationDialogsReturnExpectedAnswers() throws Exception {
        DialogsGui dialogs = new DialogsGui(new EmuStudioGui());
        dialogs.setParent(showFrame(onEdt(() -> new JFrame("parent"))));

        FutureTask<Void> errorTask = startDialogCall(() -> {
            dialogs.showError("Broken", "Error");
            return null;
        });
        closeDialog(waitForWindow(JDialog.class, dialog -> "Error".equals(dialog.getTitle())));
        errorTask.get(5, TimeUnit.SECONDS);

        FutureTask<Void> infoTask = startDialogCall(() -> {
            dialogs.showInfo("FYI", "Information");
            return null;
        });
        closeDialog(waitForWindow(JDialog.class, dialog -> "Information".equals(dialog.getTitle())));
        infoTask.get(5, TimeUnit.SECONDS);

        FutureTask<Dialogs.Answer> yesTask = startDialogCall(() -> dialogs.ask("Proceed?", "Confirm"));
        triggerButton(findButton(waitForWindow(JDialog.class, dialog -> "Confirm".equals(dialog.getTitle())), "Yes"));
        assertEquals(Dialogs.Answer.YES, yesTask.get(5, TimeUnit.SECONDS));

        FutureTask<Dialogs.Answer> noTask = startDialogCall(() -> dialogs.ask("Proceed?", "Confirmation"));
        JDialog question = waitForWindow(JDialog.class, dialog -> "Confirmation".equals(dialog.getTitle()));
        triggerButton(findButton(question, "No"));
        assertEquals(Dialogs.Answer.NO, noTask.get(5, TimeUnit.SECONDS));

        FutureTask<Dialogs.Answer> cancelTask = startDialogCall(() -> dialogs.ask("Proceed?", "Cancel"));
        triggerButton(findButton(waitForWindow(JDialog.class, dialog -> "Cancel".equals(dialog.getTitle())), "Cancel"));
        assertEquals(Dialogs.Answer.CANCEL, cancelTask.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void questionUsesOnlyTheRequestedButtonsInOrder() throws Exception {
        DialogsGui dialogs = new DialogsGui(new EmuStudioGui());
        FutureTask<Dialogs.Answer> answer = startDialogCall(() -> dialogs.ask("Proceed?", "Custom buttons",
                Dialogs.Answer.NO, Dialogs.Answer.YES));
        JDialog dialog = waitForWindow(JDialog.class, window -> "Custom buttons".equals(window.getTitle()));
        JOptionPane options = findComponent(dialog, JOptionPane.class, pane -> true);

        String[] labels = onEdt(() -> Arrays.stream(options.getOptions()).map(Object::toString).toArray(String[]::new));
        assertArrayEquals(new String[]{"No", "Yes"}, labels);
        triggerButton(findButton(dialog, "Yes"));
        assertEquals(Dialogs.Answer.YES, answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void modelessQuestionUsesTheSharedOwnerAndReportsCancellation() throws Exception {
        DialogsGui dialogs = new DialogsGui(new EmuStudioGui());
        CompletableFuture<Dialogs.Answer> answer = new CompletableFuture<>();
        JDialog dialog = showDialog(onEdt(() -> dialogs.ask(null, "Proceed?", "Confirm", JOptionPane.PLAIN_MESSAGE,
                answer::complete, Dialogs.Answer.OK, Dialogs.Answer.CANCEL).orElseThrow()));

        assertSame(onEdt(JOptionPane::getRootFrame), onEdt(dialog::getOwner));
        assertFalse(onEdt(dialog::isModal));
        assertTrue(onEdt(dialog::isVisible));
        closeDialog(dialog);
        assertEquals(Dialogs.Answer.CANCEL, answer.get(5, TimeUnit.SECONDS));
    }

    @Test
    public void inputAndChooserDialogsReturnParsedValuesAndSelections() throws Exception {
        DialogsGui dialogs = new DialogsGui(new EmuStudioGui());
        Path baseDirectory = temporaryFolder.newFolder("chooser").toPath();
        FileType filter = new FileType("Text", "txt");

        FutureTask<Optional<String>> stringTask = startDialogCall(() -> dialogs.readString("Name?", "Name", null));
        JDialog stringDialog = waitForWindow(JDialog.class, dialog -> "Name".equals(dialog.getTitle()));
        setText(findComponent(stringDialog, JTextField.class, field -> true), "emu");
        triggerButton(findButton(stringDialog, "OK"));
        assertEquals(Optional.of("emu"), stringTask.get(5, TimeUnit.SECONDS));

        FutureTask<Optional<Integer>> integerTask = startDialogCall(() -> dialogs.readInteger("Value?", "Value", null));
        JDialog integerDialog = waitForWindow(JDialog.class, dialog -> "Value".equals(dialog.getTitle()));
        setText(findComponent(integerDialog, JTextField.class, field -> true), "0x10");
        triggerButton(findButton(integerDialog, "OK"));
        assertEquals(Optional.of(16), integerTask.get(5, TimeUnit.SECONDS));

        FutureTask<Optional<Double>> doubleTask = startDialogCall(() -> dialogs.readDouble("Rate?", "Rate", null));
        JDialog doubleDialog = waitForWindow(JDialog.class, dialog -> "Rate".equals(dialog.getTitle()));
        setText(findComponent(doubleDialog, JTextField.class, field -> true), "12.5");
        triggerButton(findButton(doubleDialog, "OK"));
        assertEquals(12.5, doubleTask.get(5, TimeUnit.SECONDS).orElseThrow(AssertionError::new), 0.0);

        FutureTask<Optional<Path>> saveTask = startDialogCall(() ->
                dialogs.chooseFile("Save file", "Save", baseDirectory, true, Collections.singletonList(filter))
        );
        approveFileChooser(
                waitForWindow(JDialog.class, dialog -> "Save file".equals(dialog.getTitle())),
                baseDirectory.resolve("program")
        );
        assertEquals(Optional.of(baseDirectory.resolve("program.txt")), saveTask.get(5, TimeUnit.SECONDS));

        FutureTask<Optional<Path>> listTask = startDialogCall(() ->
                dialogs.chooseFile("Save with list", "Save", baseDirectory, true, Collections.singletonList(filter))
        );
        approveFileChooser(
                waitForWindow(JDialog.class, dialog -> "Save with list".equals(dialog.getTitle())),
                baseDirectory.resolve("already.txt")
        );
        assertEquals(Optional.of(baseDirectory.resolve("already.txt")), listTask.get(5, TimeUnit.SECONDS));

        FutureTask<Optional<Path>> cancelTask = startDialogCall(() ->
                dialogs.chooseFile("Open file", "Open", null, false, Collections.singletonList(filter))
        );
        cancelFileChooser(waitForWindow(JDialog.class, dialog -> "Open file".equals(dialog.getTitle())));
        assertFalse(cancelTask.get(5, TimeUnit.SECONDS).isPresent());

        FutureTask<Optional<Path>> directoryTask = startDialogCall(() ->
                dialogs.chooseDirectory("Choose directory", "Choose", baseDirectory)
        );
        approveDirectoryChooser(
                waitForWindow(JDialog.class, dialog -> "Choose directory".equals(dialog.getTitle())),
                baseDirectory
        );
        assertEquals(Optional.of(baseDirectory), directoryTask.get(5, TimeUnit.SECONDS));

        FutureTask<Optional<Path>> defaultDirectoryTask = startDialogCall(() ->
                dialogs.chooseDirectory("Default directory", "Choose", null)
        );
        cancelFileChooser(waitForWindow(JDialog.class, dialog -> "Default directory".equals(dialog.getTitle())));
        assertFalse(defaultDirectoryTask.get(5, TimeUnit.SECONDS).isPresent());
    }

    @Test
    public void consecutiveInputsStayInteractiveInsideModalSettings() throws Exception {
        JFrame frame = showFrame(onEdt(() -> new JFrame("parent")));
        JDialog memory = showDialog(onEdt(() -> new JDialog(frame, "Byte Operating Memory", false)));
        JDialog settings = onEdt(() -> new JDialog(memory, "Memory Settings", true));
        DialogsGui dialogs = new DialogsGui(new EmuStudioGui());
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

        FutureTask<Optional<Integer>> inputTask = startDialogCall(() ->
                dialogs.readInteger("Enter FROM address:", "Add ROM range", 0).flatMap(from ->
                        dialogs.readInteger("Enter TO address:", "Add ROM range", 0)));
        JDialog from = waitForWindow(JDialog.class, dialog -> "Add ROM range".equals(dialog.getTitle()));
        assertSame(settings, onEdt(from::getOwner));
        Robot robot = new Robot();
        click(robot, findButton(from, "OK"));

        JDialog to = waitForWindow(JDialog.class, dialog -> dialog != from && "Add ROM range".equals(dialog.getTitle()));
        assertSame(settings, onEdt(to::getOwner));
        JTextField toField = findComponent(to, JTextField.class, field -> true);
        click(robot, toField);
        assertTrue(onEdt(toField::isFocusOwner));
        robot.keyPress(KeyEvent.VK_END);
        robot.keyRelease(KeyEvent.VK_END);
        robot.keyPress(KeyEvent.VK_7);
        robot.keyRelease(KeyEvent.VK_7);
        robot.waitForIdle();
        assertEquals("07", onEdt(toField::getText));

        robot.keyPress(KeyEvent.VK_ESCAPE);
        robot.keyRelease(KeyEvent.VK_ESCAPE);
        assertEquals(Optional.empty(), inputTask.get(5, TimeUnit.SECONDS));
        assertTrue(onEdt(settings::isShowing));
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

    private <T> FutureTask<T> startDialogCall(java.util.concurrent.Callable<T> callable) {
        FutureTask<T> task = new FutureTask<>(callable);
        SwingUtilities.invokeLater(task);
        return task;
    }

    private void closeDialog(JDialog dialog) {
        runOnEdt(dialog::dispose);
    }


    private void approveFileChooser(JDialog dialog, Path file) {
        JFileChooser chooser = findComponent(dialog, JFileChooser.class, component -> true);
        runOnEdt(() -> {
            chooser.setSelectedFile(file.toFile());
            chooser.approveSelection();
        });
    }

    private void approveDirectoryChooser(JDialog dialog, Path directory) {
        JFileChooser chooser = findComponent(dialog, JFileChooser.class, component -> true);
        runOnEdt(() -> {
            chooser.setSelectedFile(directory.toFile());
            chooser.approveSelection();
        });
    }

    private void cancelFileChooser(JDialog dialog) {
        JFileChooser chooser = findComponent(dialog, JFileChooser.class, component -> true);
        runOnEdt(chooser::cancelSelection);
    }
}
