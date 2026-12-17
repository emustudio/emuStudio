/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import net.emustudio.application.gui.AbstractSwingTest;
import net.emustudio.application.settings.AppSettings;
import net.emustudio.emulib.application.ui.Dialogs;
import net.emustudio.emulib.plugin.compiler.Token;
import net.emustudio.emulib.ui.components.DialogBase;
import org.fife.ui.rsyntaxtextarea.RSyntaxUtilities;
import org.fife.ui.rsyntaxtextarea.TextEditorPane;
import org.fife.ui.rsyntaxtextarea.TokenTypes;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.fife.ui.rtextarea.TextMode;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mock;

public class EditingFeaturesTest extends AbstractSwingTest {
    private static final int SHORTCUT = RTextArea.getDefaultModifier();
    private static final KeyStroke BACKSPACE = KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0);
    private static final KeyStroke LEFT = KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, 0);
    private static final KeyStroke RIGHT = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, 0);
    private static final KeyStroke EXTEND_DOWN = KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK);
    private static final KeyStroke EXTEND_RIGHT = KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, InputEvent.SHIFT_DOWN_MASK);

    @Rule
    public final TemporaryFolder files = new TemporaryFolder();

    @Test
    public void tokenColorDialogKeepsPendingColorOfEachCategoryUntilOk() throws Exception {
        Color translucentComment = new Color(0x80000000, true);
        Path settingsFile = settingsFile("tokenColorReserved = " + Color.BLACK.getRGB() + "\n"
                + "tokenColorComment = " + translucentComment.getRGB() + "\n");
        AppSettings settings = AppSettings.fromFile(settingsFile, false);
        REditor editor = shownEditor(settings);
        JDialog dialog = openTokenColors(editor);
        JColorChooser chooser = findComponent(dialog, JColorChooser.class, any -> true);
        JList<?> categories = findComponent(dialog, JList.class, list -> !SwingUtilities.isDescendingFrom(list, chooser));
        JList<?> swatches = colorList(chooser, "Swatches");
        JList<?> recent = colorList(chooser, "Recent colors");

        assertFalse(onEdt(dialog::isModal));
        assertSame(findButton(dialog, "OK"), onEdt(() -> dialog.getRootPane().getDefaultButton()));
        assertEquals("Reserved words", onEdt(categories::getSelectedValue));
        assertEquals(Color.BLACK, onEdt(chooser::getColor));
        assertEquals(Color.BLACK, onEdt(swatches::getSelectedValue));

        runOnEdt(() -> {
            swatches.setSelectedValue(Color.MAGENTA, true);
            categories.setSelectedValue("Comments", true);
        });

        assertEquals(translucentComment, onEdt(chooser::getColor));
        assertTrue(onEdt(swatches::isSelectionEmpty));
        assertEquals(translucentComment, onEdt(recent::getSelectedValue));

        runOnEdt(() -> {
            chooser.setColor(Color.ORANGE);
            categories.setSelectedValue("Reserved words", true);
        });

        assertEquals(Color.MAGENTA, onEdt(chooser::getColor));
        assertEquals(Color.MAGENTA, onEdt(swatches::getSelectedValue));
        assertTrue(onEdt(recent::isSelectionEmpty));
        assertEquals(Color.BLACK.getRGB(), color(settings, "tokenColorReserved"));

        triggerButton(findButton(dialog, "OK"));

        AppSettings saved = AppSettings.fromFile(settingsFile, false);
        assertEquals(Color.MAGENTA, tokenColor(editor, TokenTypes.RESERVED_WORD));
        assertEquals(Color.ORANGE, tokenColor(editor, TokenTypes.COMMENT_EOL));
        assertEquals(Color.MAGENTA.getRGB(), color(saved, "tokenColorReserved"));
        assertEquals(Color.ORANGE.getRGB(), color(saved, "tokenColorComment"));
    }

    @Test
    public void cancellingTokenColorDialogKeepsAppliedAndSavedColors() throws Exception {
        Path settingsFile = settingsFile("tokenColorReserved = " + Color.BLACK.getRGB() + "\n");
        REditor editor = shownEditor(AppSettings.fromFile(settingsFile, false));
        JDialog dialog = openTokenColors(editor);
        JColorChooser chooser = findComponent(dialog, JColorChooser.class, any -> true);
        runOnEdt(() -> chooser.setColor(Color.CYAN));

        triggerButton(findButton(dialog, "Cancel"));

        assertEquals(Color.BLACK, tokenColor(editor, TokenTypes.RESERVED_WORD));
        assertEquals(Color.BLACK.getRGB(), color(AppSettings.fromFile(settingsFile, false), "tokenColorReserved"));
    }

    @Test
    public void toggleCommentUsesCompilerDelimiterInOpenedFile() throws Exception {
        Path source = Files.writeString(files.newFile("program.asm").toPath(), "first\nsecond\n");
        REditor editor = compilerEditor("", new ScriptedLexer().withLineComment("##"));
        runOnEdt(() -> {
            editor.openFile(source);
            editor.textPane().select(0, 12);
        });

        command(editor, "Toggle comment");
        String commented = text(editor);
        command(editor, "Toggle comment");

        assertEquals("##first\n##second\n", commented);
        assertEquals("first\nsecond\n", text(editor));
    }

    @Test
    public void commentShortcutDoesNotInsertSlashFromTypedEvent() {
        String line = "dcx sp        ; stack initialization (0FFFFh)";
        REditor editor = compilerEditor(line, new ScriptedLexer().withLineComment(";"));
        TextEditorPane pane = editor.textPane();
        List<String> texts = new ArrayList<>();

        runOnEdt(() -> {
            pane.setCaretPosition(0);
            typeSlash(pane, KeyEvent.VK_SLASH, SHORTCUT);
            texts.add(pane.getText());
            typeSlash(pane, KeyEvent.VK_DIVIDE, SHORTCUT);
            texts.add(pane.getText());
            typeSlash(pane, KeyEvent.VK_SLASH, 0);
            texts.add(pane.getText());
            typeSlash(pane, KeyEvent.VK_DIVIDE, 0);
            texts.add(pane.getText());
        });

        assertEquals(List.of(";" + line, line, "/" + line, "//" + line), texts);
    }

    @Test
    public void compilerBracketsMatchNestedPairsButNotInsideComments() {
        REditor brackets = compilerEditor("([{}])", separators("([{}])"));
        REditor comment = compilerEditor("()", new ScriptedLexer(new Token(Token.COMMENT, 0, "()")));

        List<Point> matches = new ArrayList<>();
        for (int caret = 1; caret <= 6; caret++) {
            matches.add(matchingBracket(brackets, caret));
        }
        Point inComment = matchingBracket(comment, 1);

        assertEquals(List.of(new Point(0, 5), new Point(1, 4), new Point(2, 3),
                new Point(3, 2), new Point(4, 1), new Point(5, 0)), matches);
        assertEquals(-1, inComment.y);
    }

    @Test
    public void multipleSelectionsAreReplacedTogetherAndUndoneAsOneEdit() {
        REditor editor = editor("one two one");
        selectRanges(editor, range(0, 3), range(8, 11));

        runOnEdt(() -> editor.textPane().replaceSelection("X"));
        String replaced = text(editor);
        runOnEdt(editor.textPane()::undoLastAction);

        assertEquals("X two X", replaced);
        assertEquals("one two one", text(editor));
    }

    @Test
    public void multipleCaretsDeleteWholeCodePointsAndKeepTyping() {
        REditor editor = editor("a😀\nbc");
        selectRanges(editor, range(3, 3), range(6, 6));

        runOnEdt(() -> {
            press(editor.textPane(), BACKSPACE);
            editor.textPane().replaceSelection("x");
            editor.textPane().replaceSelection("y");
        });

        assertEquals("axy\nbxy", text(editor));
    }

    @Test
    public void pasteDistributesClipboardRowsAcrossCarets() {
        REditor editor = editor("a\nb");
        selectRanges(editor, range(1, 1), range(3, 3));
        runOnEdt(() -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection("X\nY"), null));

        runOnEdt(() -> press(editor.textPane(), KeyStroke.getKeyStroke(KeyEvent.VK_V, SHORTCUT)));

        assertEquals("aX\nbY", text(editor));
    }

    @Test
    public void rectanglePadsShortRowsAndHonoursTabStops() {
        REditor padded = editor("abcd\na\nabcd");
        REditor tabbed = editor("a\tb\nx\n    c");
        runOnEdt(() -> tabbed.textPane().setTabSize(4));

        runOnEdt(() -> {
            padded.commands().selections().rectangle(3, 10);
            padded.textPane().replaceSelection("!");
            tabbed.commands().selections().rectangle(2, 10);
            tabbed.textPane().replaceSelection("!");
        });

        assertEquals("abc!d\na  !\nabc!d", text(padded));
        assertEquals("a\t!b\nx   !\n    !c", text(tabbed));
    }

    @Test
    public void columnSelectionModeClampsExistingSelectionToShortRows() {
        REditor editor = editor("abc\na\nabc");
        runOnEdt(() -> editor.textPane().select(1, 8));

        command(editor, "Column Selection Mode");
        runOnEdt(() -> editor.textPane().replaceSelection("!"));

        assertEquals("a!c\na!\na!c", text(editor));
    }

    @Test
    public void columnSelectionModeExtendsRectangleWithKeyboardOnlyInItsEditor() {
        REditor editor = columnModeEditor("abcd\na\nabcd", 3);
        REditor other = editor("other");

        runOnEdt(() -> {
            press(editor.textPane(), EXTEND_DOWN);
            press(editor.textPane(), EXTEND_DOWN);
            press(editor.textPane(), EXTEND_RIGHT);
            editor.textPane().replaceSelection("!");
        });

        assertEquals("abc!\na  !\nabc!", text(editor));
        assertFalse(onEdt(() -> columnSelectionItem(other).isSelected()));
    }

    @Test
    public void columnCaretsKeepTheirColumnOnBlankAndShortRows() {
        REditor editor = columnModeEditor("abc\n\nx\nabc", 1);

        runOnEdt(() -> {
            for (KeyStroke key : List.of(EXTEND_DOWN, EXTEND_DOWN, EXTEND_DOWN, RIGHT, RIGHT, LEFT)) {
                press(editor.textPane(), key);
            }
            editor.textPane().replaceSelection("!");
        });

        assertEquals("ab!c\n  !\nx !\nab!c", text(editor));
    }

    @Test
    public void columnSelectionShortcutRestoresLinearSelection() {
        REditor editor = columnModeEditor("abcd\na\nabcd", 3);
        REditor linear = editor("abcd\na\nabcd");
        JCheckBoxMenuItem mode = onEdt(() -> columnSelectionItem(editor));
        runOnEdt(() -> press(editor.textPane(), EXTEND_DOWN));

        runOnEdt(() -> press(editor.textPane(), mode.getAccelerator()));

        assertFalse(onEdt(mode::isSelected));
        assertTrue(onEdt(() -> editor.commands().selections().ranges().isEmpty()));
        assertEquals(onEdt(() -> linear.textPane().getInputMap().get(EXTEND_DOWN)),
                onEdt(() -> editor.textPane().getInputMap().get(EXTEND_DOWN)));
    }

    @Test
    public void columnSelectionModeMakesPlainMouseDragRectangular() {
        REditor editor = columnModeEditor("abc\ndef\nghi", 0);

        onEdt(() -> {
            drag(editor.textPane(), 1, 10);
            editor.textPane().replaceSelection("!");
            return null;
        });

        assertEquals("a!c\nd!f\ng!i", text(editor));
    }

    @Test
    public void searchWrapsWithinUserSelection() {
        REditor editor = editor("one one one one");
        InlineSearchBar bar = searchBar(editor);
        runOnEdt(() -> {
            editor.textPane().select(4, 11);
            bar.find.setText("one");
        });

        List<Integer> found = onEdt(() -> {
            List<Integer> starts = new ArrayList<>();
            for (boolean forward : new boolean[]{true, true, true, false}) {
                bar.next(forward);
                starts.add(editor.textPane().getSelectionStart());
            }
            return starts;
        });

        assertEquals(List.of(4, 8, 4, 8), found);
    }

    @Test
    public void replaceSelectsFirstMatchInSelectionThenGrowsSelectionToReplacedText() {
        REditor editor = editor("one one one one");
        InlineSearchBar bar = searchBar(editor);
        runOnEdt(() -> {
            editor.textPane().select(4, 11);
            bar.showReplace();
            bar.find.setText("one");
            bar.replace.setText("longer");
        });

        runOnEdt(bar::replaceCurrent);

        assertEquals("one one one one", text(editor));
        assertEquals("one", onEdt(editor.textPane()::getSelectedText));
        assertEquals(4, onEdt(editor.textPane()::getSelectionStart).intValue());

        runOnEdt(() -> {
            bar.replaceCurrent();
            bar.replaceAll();
            bar.find.setText("longer");
        });

        assertEquals("one longer longer one", text(editor));
        assertEquals(2, onEdt(() -> bar.matches().size()).intValue());
    }

    @Test
    public void selectionAtDocumentStartKeepsItsBoundariesThroughReplacement() {
        REditor editor = editor("one longer");
        InlineSearchBar bar = searchBar(editor);
        runOnEdt(() -> editor.textPane().select(0, 3));

        List<?> crossingSelectionEnd = onEdt(() -> matchesFor(bar, "one longer"));
        runOnEdt(() -> replaceAll(bar, "one", "longer"));
        String replaced = text(editor);
        int grownSelectionMatches = onEdt(() -> matchesFor(bar, "longer")).size();
        runOnEdt(() -> replaceAll(bar, "longer", ""));
        int emptiedSelectionMatches = onEdt(bar::matches).size();
        runOnEdt(() -> editor.textPane().setCaretPosition(editor.textPane().getDocument().getLength()));
        int wholeDocumentMatches = onEdt(bar::matches).size();

        assertEquals(List.of(), crossingSelectionEnd);
        assertEquals("longer longer", replaced);
        assertEquals(1, grownSelectionMatches);
        assertEquals(0, emptiedSelectionMatches);
        assertEquals(1, wholeDocumentMatches);
    }

    @Test
    public void disjointSelectionsStaySeparateThroughNavigationAndReplacement() {
        REditor editor = editor("one one one one");
        InlineSearchBar bar = searchBar(editor);
        selectRanges(editor, range(0, 3), range(4, 7), range(12, 15));

        List<?> spanningSelections = onEdt(() -> matchesFor(bar, "one one"));
        int found = onEdt(() -> {
            bar.find.setText("one");
            bar.next(true);
            return editor.textPane().getSelectionStart();
        });
        runOnEdt(() -> replaceAll(bar, "one", "longer"));
        String grown = text(editor);
        runOnEdt(() -> replaceAll(bar, "longer", "two"));

        assertEquals(List.of(), spanningSelections);
        assertEquals(4, found);
        assertEquals("longer longer one longer", grown);
        assertEquals("two two one two", text(editor));
    }

    @Test
    public void zeroWidthReplacementAtSelectionEndDoesNotOverwriteNextCharacter() {
        REditor editor = editor("one one");
        InlineSearchBar bar = searchBar(editor);
        runOnEdt(() -> {
            editor.textPane().setTextMode(TextMode.OVERWRITE);
            editor.textPane().select(0, 3);
            bar.regex.setSelected(true);
            bar.find.setText("$");
            bar.replace.setText("!");
            bar.next(true);
        });

        runOnEdt(bar::replaceCurrent);

        assertEquals("one! one", text(editor));
    }

    @Test
    public void replacementPreservesCaseOrExpandsRegexGroups() {
        REditor words = editor("ONE One one other");
        REditor pairs = editor("ab12 cd34");

        runOnEdt(() -> {
            EditorSearch.apply(words.textPane(), EditorSearch.find("ONE One one other", "one", "new",
                    false, false, true, true, 0, 17));
            EditorSearch.apply(pairs.textPane(), EditorSearch.find("ab12 cd34", "([a-z]+)([0-9]+)", "$2-$1",
                    true, true, false, false, 0, 9));
        });

        assertEquals("NEW New new other", text(words));
        assertEquals("12-ab 34-cd", text(pairs));
    }

    @Test
    public void replacementReferringToMissingRegexGroupIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> EditorSearch.find("x", "(x)", "$9", true, true, false, false, 0, 1));
    }

    @Test
    public void sourceEditorOmitsInheritedFoldingControls() {
        REditor editor = editor("block\n  body\nend\n");
        TextEditorPane pane = editor.textPane();

        List<String> foldShortcuts = onEdt(() -> Stream.of(KeyEvent.VK_ADD, KeyEvent.VK_SUBTRACT, KeyEvent.VK_DIVIDE, KeyEvent.VK_MULTIPLY)
                .map(key -> pane.getInputMap().get(KeyStroke.getKeyStroke(key, SHORTCUT)))
                .filter(Objects::nonNull)
                .map(Object::toString)
                .filter(binding -> binding.contains("Fold"))
                .collect(Collectors.toList()));

        assertFalse(onEdt(pane::isCodeFoldingEnabled));
        assertFalse(onEdt(((RTextScrollPane) editor.getView())::isFoldIndicatorEnabled));
        assertFalse(onEdt(() -> Stream.of(pane.getPopupMenu().getComponents()).anyMatch(JMenu.class::isInstance)));
        assertEquals(List.of(), foldShortcuts);
    }

    private REditor editor(String text) {
        REditor editor = onEdt(() -> new REditor(mock(Dialogs.class)));
        runOnEdt(() -> {
            editor.textPane().setText(text);
            editor.textPane().discardAllEdits();
        });
        return editor;
    }

    private REditor compilerEditor(String text, ScriptedLexer lexer) {
        REditor editor = onEdt(() -> new REditor(mock(Dialogs.class), new CompilerStub(lexer)));
        runOnEdt(() -> editor.textPane().setText(text));
        return editor;
    }

    private REditor shownEditor(AppSettings settings) {
        REditor editor = editor("NOP");
        runOnEdt(() -> editor.configure(new EditorState(settings)));
        JFrame frame = showInFrame(editor.getView());
        runOnEdt(() -> frame.setVisible(true));
        return editor;
    }

    private REditor columnModeEditor(String text, int caret) {
        REditor editor = editor(text);
        runOnEdt(() -> {
            editor.textPane().setSize(400, 180);
            editor.textPane().setCaretPosition(caret);
            columnSelectionItem(editor).doClick(0);
        });
        return editor;
    }

    private String text(REditor editor) {
        return onEdt(editor.textPane()::getText);
    }

    private void command(REditor editor, String name) {
        runOnEdt(() -> editor.commands().action(name).actionPerformed(new ActionEvent(editor.textPane(), 0, name)));
    }

    private void selectRanges(REditor editor, MultipleSelection.Range... ranges) {
        runOnEdt(() -> editor.commands().selections().set(List.of(ranges)));
    }

    private static MultipleSelection.Range range(int start, int end) {
        return new MultipleSelection.Range(start, end);
    }

    private static void press(TextEditorPane pane, KeyStroke key) {
        pane.getActionMap().get(pane.getInputMap().get(key)).actionPerformed(new ActionEvent(pane, ActionEvent.ACTION_PERFORMED, ""));
    }

    private static void typeSlash(TextEditorPane pane, int key, int modifiers) {
        KeyboardFocusManager keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        long time = System.currentTimeMillis();
        keyboard.redispatchEvent(pane, new KeyEvent(pane, KeyEvent.KEY_PRESSED, time, modifiers, key, '/'));
        keyboard.redispatchEvent(pane, new KeyEvent(pane, KeyEvent.KEY_TYPED, time, modifiers, KeyEvent.VK_UNDEFINED, '/'));
        keyboard.redispatchEvent(pane, new KeyEvent(pane, KeyEvent.KEY_RELEASED, time, modifiers, key, '/'));
    }

    private static void drag(TextEditorPane pane, int from, int to) throws BadLocationException {
        Rectangle start = pane.modelToView2D(from).getBounds();
        Rectangle end = pane.modelToView2D(to).getBounds();
        long time = System.currentTimeMillis();
        pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_PRESSED, time, InputEvent.BUTTON1_DOWN_MASK,
                start.x, (int) start.getCenterY(), 1, false, MouseEvent.BUTTON1));
        pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_DRAGGED, time, InputEvent.BUTTON1_DOWN_MASK,
                end.x, (int) end.getCenterY(), 0, false, MouseEvent.NOBUTTON));
        pane.dispatchEvent(new MouseEvent(pane, MouseEvent.MOUSE_RELEASED, time, 0,
                end.x, (int) end.getCenterY(), 1, false, MouseEvent.BUTTON1));
    }

    private static JCheckBoxMenuItem columnSelectionItem(REditor editor) {
        return editor.commands().editMenuItems().stream()
                .filter(JCheckBoxMenuItem.class::isInstance)
                .map(JCheckBoxMenuItem.class::cast)
                .filter(item -> "Column Selection Mode".equals(item.getText()))
                .findFirst()
                .orElseThrow();
    }

    private InlineSearchBar searchBar(REditor editor) {
        return onEdt(() -> {
            InlineSearchBar bar = new InlineSearchBar(() -> editor);
            bar.observe(editor);
            return bar;
        });
    }

    private static List<?> matchesFor(InlineSearchBar bar, String query) {
        bar.find.setText(query);
        return bar.matches();
    }

    private static void replaceAll(InlineSearchBar bar, String query, String replacement) {
        bar.find.setText(query);
        bar.replace.setText(replacement);
        bar.replaceAll();
    }

    private Point matchingBracket(REditor editor, int caret) {
        return onEdt(() -> {
            editor.textPane().setCaretPosition(caret);
            return RSyntaxUtilities.getMatchingBracketPosition(editor.textPane(), null);
        });
    }

    private static ScriptedLexer separators(String text) {
        Token[] tokens = new Token[text.length()];
        for (int i = 0; i < text.length(); i++) {
            tokens[i] = new Token(Token.SEPARATOR, i, text.substring(i, i + 1));
        }
        return new ScriptedLexer(tokens);
    }

    private JDialog openTokenColors(REditor editor) {
        SwingUtilities.invokeLater(() -> command(editor, "Token colors..."));
        return waitForWindow(DialogBase.class, window -> "Token colors".equals(window.getTitle()));
    }

    private JList<?> colorList(JColorChooser chooser, String name) {
        return findComponent(chooser, JList.class, list -> name.equals(list.getAccessibleContext().getAccessibleName()));
    }

    private Color tokenColor(REditor editor, int tokenType) {
        return onEdt(() -> editor.textPane().getSyntaxScheme().getStyle(tokenType).foreground);
    }

    private static int color(AppSettings settings, String key) {
        return settings.getInt(key).orElseThrow();
    }

    private Path settingsFile(String content) throws Exception {
        return Files.writeString(files.newFile("emuStudio.toml").toPath(), content);
    }
}
