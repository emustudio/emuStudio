/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.Palette;
import net.emustudio.application.annotations.AnnotationStore;
import net.emustudio.application.naming.AnnotationOwners;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Dialogs;
import org.fife.io.UnicodeWriter;
import org.fife.ui.rsyntaxtextarea.*;
import org.fife.ui.rtextarea.RTextArea;
import org.fife.ui.rtextarea.RTextScrollPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.TextAttribute;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static java.awt.event.InputEvent.SHIFT_DOWN_MASK;

public class REditor implements Editor {
    private final static Logger LOGGER = LoggerFactory.getLogger(REditor.class);

    private static final String COMPILER_STYLE = "text/emustudio";
    private static final int SHORTCUT = RTextArea.getDefaultModifier(); // Cmd on macOS, Ctrl elsewhere
    private static final Font FONT_CODE = loadFontResource(
            "/net/emustudio/application/gui/JetBrainsMonoNL-Regular.ttf", 14);

    // Syntax of the light theme
    private static final Color TOKEN_COMMENT = new Color(0, 128, 0);
    private static final Color TOKEN_RESERVED = Color.BLACK;
    private static final Color TOKEN_IDENTIFIER = Color.BLACK;
    private static final Color TOKEN_LITERAL = new Color(0, 0, 128);
    private static final Color TOKEN_LABEL = new Color(0, 128, 128);
    private static final Color TOKEN_REGISTER = new Color(128, 0, 0);
    private static final Color TOKEN_PREPROCESSOR = new Color(80, 80, 80);
    private static final Color TOKEN_SEPARATOR = Color.BLACK;
    private static final Color TOKEN_OPERATOR = new Color(0, 0, 128);
    private static final Color TOKEN_ERROR = Color.RED;
    private static final Color TOKEN_COMMENT_DARK = new Color(0x8c9aa0);
    private static final Color TOKEN_REGISTER_DARK = new Color(0xe59a94);

    private final TextEditorPane textPane = new MultipleSelection.Pane();
    private final RTextScrollPane scrollPane = new RTextScrollPane(textPane) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (commands != null) { // not during construction
                applyTheme();
            }
        }

        @Override
        protected void processMouseWheelEvent(MouseWheelEvent event) {
            int rotation = event.getWheelRotation();
            if (rotation != 0 && (event.getModifiersEx() & SHORTCUT) != 0) {
                changeFontSize(rotation > 0 ? -1 : 1);
                event.consume();
            } else {
                super.processMouseWheelEvent(event);
            }
        }
    };

    private final Dialogs dialogs;
    private final List<FileType> fileTypes;
    private final Compiler compiler;
    private final EditorCommands commands;
    private final List<DocumentListener> changeListeners = new ArrayList<>();
    private REditor sharedWith; // editor of the same document in the other side of a split view; null if not a mirror
    private boolean isnew = true;
    private BreakpointGutter breakpoints;
    private Consumer<Path> includeOpener;
    private Supplier<List<Path>> includeSearchFolders = List::of;
    private Supplier<Optional<Path>> projectFolder = Optional::empty;

    public REditor(Dialogs dialogs) {
        this(dialogs, null);
    }

    @SuppressWarnings("unused")
    public REditor(Dialogs dialogs, Compiler compiler) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.compiler = compiler;

        UnicodeWriter.setWriteUtf8BOM(false);

        textPane.setFont(FONT_CODE);

        textPane.setEncoding(StandardCharsets.UTF_8.name());
        textPane.setAnimateBracketMatching(true);
        textPane.setAutoIndentEnabled(true);
        textPane.setBracketMatchingEnabled(true);
        textPane.setAntiAliasingEnabled(true);

        textPane.setCaretPosition(0);
        textPane.requestFocusInWindow();
        textPane.setMarkOccurrences(true);
        textPane.setClearWhitespaceLinesEnabled(false);

        bindZoom("zoomIn", 1,
                KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, SHORTCUT),
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, SHORTCUT),
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, SHORTCUT | SHIFT_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_ADD, SHORTCUT));
        bindZoom("zoomOut", -1,
                KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, SHORTCUT),
                KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, SHORTCUT));

        setupIncludeLinks();

        if (compiler != null) {
            fileTypes = compiler.getSourceFileTypes();
            installCompilerSyntax(compiler);
        } else {
            fileTypes = Collections.emptyList();
        }
        textPane.setDirty(false);
        commands = new EditorCommands(textPane, dialogs);
        applyTheme();
    }

    /**
     * The document keeps the syntax of the compiler, so that both sides of a split view have it.
     */
    private void installCompilerSyntax(Compiler compiler) {
        TokenMakerFactory common = TokenMakerFactory.getDefaultInstance();
        ((RSyntaxDocument) textPane.getDocument()).setTokenMakerFactory(new TokenMakerFactory() {
            @Override
            protected TokenMaker getTokenMakerImpl(String key) {
                return COMPILER_STYLE.equals(key) ? new RTokenMaker(compiler) : common.getTokenMaker(key);
            }

            @Override
            public Set<String> keySet() {
                Set<String> keys = new HashSet<>(common.keySet());
                keys.add(COMPILER_STYLE);
                return keys;
            }
        });
        textPane.setSyntaxEditingStyle(COMPILER_STYLE);
    }

    static DocumentListener onChange(Runnable listener) {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                listener.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                listener.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                listener.run();
            }
        };
    }

    TextEditorPane textPane() {
        return textPane;
    }

    EditorCommands commands() {
        return commands;
    }

    void configure(EditorState state) {
        commands.configure(state);
    }

    /**
     * @return editor which owns the document: this one, or the one from which this one was mirrored
     */
    REditor sourceEditor() {
        return (sharedWith == null) ? this : sharedWith;
    }

    /**
     * @return another view of the same document, with its own cursor. Dispose it when it is not needed.
     */
    REditor mirror() {
        REditor mirror = new REditor(dialogs, compiler);
        mirror.sharedWith = this;
        mirror.textPane.setDocument(textPane.getDocument());
        mirror.commands.selections().installFilter();
        mirror.configure(commands.state());
        mirror.setIncludeOpener(includeOpener);
        mirror.setIncludeSearchFolders(includeSearchFolders);
        mirror.setProjectFolder(projectFolder);
        mirror.setFontSize(getFontSize());
        return mirror;
    }

    /**
     * @param listener called when the text changes
     */
    void addChangeListener(Runnable listener) {
        DocumentListener documentListener = onChange(listener);
        changeListeners.add(documentListener);
        textPane.getDocument().addDocumentListener(documentListener);
    }

    void dispose() {
        if (breakpoints != null) {
            breakpoints.dispose();
            breakpoints = null;
        }
        commands.closeSettings();
        changeListeners.forEach(textPane.getDocument()::removeDocumentListener);
        changeListeners.clear();
        commands.selections().dispose();
        // Swing listens to the document, which the other side of a split view still uses
        textPane.setDocument(new RSyntaxDocument(SyntaxConstants.SYNTAX_STYLE_NONE));
    }

    /**
     * Shows breakpoints in the margin, and lets the user add or remove them there. Call it only if the CPU supports
     * breakpoints.
     */
    public void showBreakpoints(AnnotationStore annotations, AnnotationOwners owners) {
        breakpoints = new BreakpointGutter(scrollPane, textPane, this::getCurrentFile, annotations, owners);
    }

    void currentFileChanged() {
        if (breakpoints != null) {
            breakpoints.refresh();
        }
    }

    @Override
    public Component getView() {
        return scrollPane;
    }

    @Override
    public void grabFocus() {
        textPane.grabFocus();
    }

    @Override
    public int getZoom() {
        return Math.round(getFontSize() * 100 / FONT_CODE.getSize2D());
    }

    @Override
    public void setZoom(int percents) {
        setFontSize(FONT_CODE.getSize2D() * percents / 100);
    }

    @Override
    public void addZoomListener(Runnable listener) {
        Objects.requireNonNull(listener);
        textPane.addPropertyChangeListener("font", e -> listener.run());
    }

    private float getFontSize() {
        return textPane.getFont().getSize2D();
    }

    private void setFontSize(float size) {
        float minimum = FONT_CODE.getSize2D() * MIN_ZOOM / 100;
        float maximum = FONT_CODE.getSize2D() * MAX_ZOOM / 100;
        textPane.setFont(textPane.getFont().deriveFont(Math.max(minimum, Math.min(size, maximum))));
    }

    private void changeFontSize(int points) {
        setFontSize(getFontSize() + points);
    }

    private void bindZoom(String name, int points, KeyStroke... keys) {
        textPane.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                changeFontSize(points);
            }
        });
        for (KeyStroke key : keys) {
            textPane.getInputMap().put(key, name);
        }
    }

    @Override
    public void setPosition(int line, int column) {
        if (line >= 0) {
            try {
                int lineIndex = Math.min(Math.max(0, line - 1), textPane.getLineCount() - 1);
                int start = textPane.getLineStartOffset(lineIndex);
                int position = start;
                if (column >= 0) {
                    String text = textPane.getText(start, textPane.getLineEndOffset(lineIndex) - start);
                    position += charOffset(text.replaceFirst("\\R$", ""), column);
                }
                textPane.setCaretPosition(position);
            } catch (BadLocationException ignored) {
            }
        }
    }

    /**
     * @return offset in chars of the code point, or the length of the line if the line is shorter
     */
    static int charOffset(String line, int codePoints) {
        if (codePoints >= line.codePointCount(0, line.length())) {
            return line.length();
        }
        return line.offsetByCodePoints(0, codePoints);
    }

    @Override
    public void setIncludeOpener(Consumer<Path> opener) {
        this.includeOpener = opener;
    }

    /**
     * @param searchFolders folders where an included file is searched after the folder of the edited file
     */
    void setIncludeSearchFolders(Supplier<List<Path>> searchFolders) {
        this.includeSearchFolders = Objects.requireNonNull(searchFolders);
    }

    /**
     * @param projectFolder folder where Open and the first Save As start; empty if there is no project
     */
    void setProjectFolder(Supplier<Optional<Path>> projectFolder) {
        this.projectFolder = Objects.requireNonNull(projectFolder);
    }

    @Override
    public boolean isDirty() {
        return sourceEditor().textPane.isDirty();
    }

    @Override
    public boolean saveFile() {
        if (sharedWith != null) {
            return sharedWith.saveFile();
        }
        Optional<File> fileSource = Optional.ofNullable(textPane.getFileFullPath()).map(File::new);
        if (isnew || fileSource.isEmpty() || fileSource.filter(File::canWrite).isEmpty()) {
            return saveFileAs();
        } else {
            try {
                textPane.save();
                isnew = false;
                return true;
            } catch (IOException e) {
                LOGGER.error("Could not save file: " + fileSource.get().getPath(), e);
                dialogs.showError("Cannot save current file. Please see log file for details.", "Error");
                return false;
            }
        }
    }

    @Override
    public Optional<File> getCurrentFile() {
        if (sharedWith != null) {
            return sharedWith.getCurrentFile();
        }
        return isnew ? Optional.empty() : Optional.ofNullable(textPane.getFileFullPath()).map(File::new);
    }

    @Override
    public boolean saveFileAs() {
        if (sharedWith != null) {
            return sharedWith.saveFileAs();
        }
        Path location = getCurrentFile().isPresent() ? currentLocation() : projectFolder.get().orElseGet(this::currentLocation);
        Optional<Path> savedPath = dialogs.saveFile("Save file", location, fileTypes);
        if (savedPath.isPresent()) {
            try {
                textPane.saveAs(FileLocation.create(savedPath.get().toFile()));
                isnew = false;
                currentFileChanged();
                return true;
            } catch (IOException e) {
                LOGGER.error("Could not save file: " + savedPath.get(), e);
                dialogs.showError("Cannot save current file. Please see log file for details.", "Error");
            }
        }
        return false;
    }

    @Override
    public boolean openFile() {
        return chooseFile().map(this::openFile).orElse(false);
    }

    /**
     * Asks the user which file to open.
     */
    Optional<Path> chooseFile() {
        List<FileType> types = new ArrayList<>();
        String[] sourceExtensions = fileTypes.stream()
                .flatMap(type -> type.getExtensions().stream())
                .distinct()
                .toArray(String[]::new);
        if (fileTypes.size() > 1) {
            types.add(new FileType("All source files", sourceExtensions));
        }
        types.addAll(fileTypes);

        return dialogs.openFile("Open a file", projectFolder.get().orElseGet(this::currentLocation), types);
    }

    private Path currentLocation() {
        return getCurrentFile().map(File::toPath).orElseGet(() -> Path.of(System.getProperty("user.dir")));
    }

    @Override
    public boolean openFile(Path fileName) {
        try {
            textPane.load(FileLocation.create(fileName.toString()));
            textPane.discardAllEdits();
            isnew = false;
            currentFileChanged();
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not open file.", e);
            dialogs.showError("Could not open file: " + fileName + ". Please see log file for details.", "Error");
            return false;
        }
    }

    @Override
    public void newFile() {
        textPane.setText("");
        textPane.discardAllEdits();
        textPane.setDirty(false);
        isnew = true;
        currentFileChanged();
    }

    @Override
    public String getSelectedText() {
        return textPane.getSelectedText();
    }

    private void setupIncludeLinks() {
        textPane.setLinkGenerator((area, offset) -> includeAt(offset).map(link -> new LinkGeneratorResult() {
            @Override
            public HyperlinkEvent execute() {
                Consumer<Path> opener = includeOpener;
                if (opener != null) {
                    opener.accept(link.file);
                }
                return null;
            }

            @Override
            public int getSourceOffset() {
                return link.offset;
            }
        }).orElse(null));
        // without parsers, RSyntaxTextArea does not register itself for tooltips
        ToolTipManager.sharedInstance().registerComponent(textPane);
        textPane.setUseFocusableTips(false);
        textPane.setToolTipSupplier((area, event) -> {
            int offset = textPane.viewToModel2D(event.getPoint());
            String key = (Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() & InputEvent.META_DOWN_MASK) != 0
                    ? "Cmd" : "Ctrl";
            return offset < 0 ? null : includeAt(offset)
                    .map(link -> key + "+click to open " + link.file)
                    .orElse(null);
        });
    }

    private Optional<IncludeLink> includeAt(int offset) {
        if (includeOpener == null) {
            return Optional.empty();
        }
        Token token = textPane.modelToToken(offset);
        if (token == null || token.getType() != RTokenMaker.INCLUDE_PATH) {
            return Optional.empty();
        }
        int tokenOffset = token.getOffset();
        Path editedFile = getCurrentFile().map(File::toPath).orElse(null);
        return IncludePath.resolve(editedFile, token.getLexeme(), includeSearchFolders.get())
                .map(file -> new IncludeLink(file, tokenOffset));
    }

    private static final class IncludeLink {
        private final Path file;
        private final int offset;

        private IncludeLink(Path file, int offset) {
            this.file = file;
            this.offset = offset;
        }
    }

    private void applyTheme() {
        boolean dark = FlatLaf.isLafDark();
        String resource = dark ? "themes/dark.xml" : "themes/default.xml";
        try (InputStream in = Theme.class.getResourceAsStream(resource)) {
            Theme.load(in, textPane.getFont()).apply(textPane);
        } catch (IOException e) {
            LOGGER.error("Could not load theme of the editor: {}", resource, e);
        }
        scrollPane.getGutter().setLineNumberFont(FONT_CODE); // the theme cannot find a bundled font by its name
        if (dark) {
            setupDarkSyntax();
        } else {
            setupLightSyntax();
        }
        commands.applyColors();
    }

    private void setupDarkSyntax() {
        SyntaxScheme scheme = textPane.getSyntaxScheme();
        scheme.getStyle(Token.COMMENT_EOL).foreground = TOKEN_COMMENT_DARK;
        scheme.getStyle(Token.COMMENT_MULTILINE).foreground = TOKEN_COMMENT_DARK;
        scheme.getStyle(Token.RESERVED_WORD_2).foreground = TOKEN_REGISTER_DARK;
        for (int error : new int[]{Token.ERROR_IDENTIFIER, Token.ERROR_CHAR, Token.ERROR_NUMBER_FORMAT,
                Token.ERROR_STRING_DOUBLE}) {
            scheme.getStyle(error).foreground = Palette.DARK.error;
            scheme.getStyle(error).background = null;
        }
    }

    private void setupLightSyntax() {
        SyntaxScheme scheme = textPane.getSyntaxScheme();
        scheme.getStyle(Token.COMMENT_EOL).foreground = TOKEN_COMMENT;
        scheme.getStyle(Token.COMMENT_MARKUP).foreground = TOKEN_COMMENT;
        scheme.getStyle(Token.RESERVED_WORD).foreground = TOKEN_RESERVED;
        scheme.getStyle(Token.IDENTIFIER).foreground = TOKEN_IDENTIFIER;
        scheme.getStyle(Token.LITERAL_NUMBER_DECIMAL_INT).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_BACKQUOTE).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_BOOLEAN).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_CHAR).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_NUMBER_FLOAT).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_NUMBER_HEXADECIMAL).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_STRING_DOUBLE_QUOTE).foreground = TOKEN_LITERAL;
        scheme.getStyle(Token.ANNOTATION).foreground = TOKEN_LABEL;
        scheme.getStyle(Token.RESERVED_WORD_2).foreground = TOKEN_REGISTER;
        scheme.getStyle(Token.PREPROCESSOR).foreground = TOKEN_PREPROCESSOR;
        scheme.getStyle(Token.SEPARATOR).foreground = TOKEN_SEPARATOR;
        scheme.getStyle(Token.OPERATOR).foreground = TOKEN_OPERATOR;
        scheme.getStyle(Token.ERROR_IDENTIFIER).foreground = TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_CHAR).foreground = TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_NUMBER_FORMAT).foreground = TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_STRING_DOUBLE).foreground = TOKEN_ERROR;
    }

    private static Font loadFontResource(String path, int size) {
        try (InputStream in = REditor.class.getResourceAsStream(path)) {
            Font font = Font
                    .createFont(Font.TRUETYPE_FONT, Objects.requireNonNull(in))
                    .deriveFont(Font.PLAIN, size)
                    // RSyntaxTextArea 4.0.1 measures an empty text after tabs at the end of a line, and TextLayout, which
                    // is used with kerning, does not accept it
                    .deriveFont(Map.of(TextAttribute.KERNING, 0));
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
            return font;
        } catch (Exception e) {
            LOGGER.warn("Could not load font {}", path, e);
            return new Font(Font.MONOSPACED, Font.PLAIN, size);
        }
    }
}
