/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.gui.editor;

import com.formdev.flatlaf.FlatLaf;
import net.emustudio.application.Constants;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.application.ui.Dialogs;
import org.fife.io.UnicodeWriter;
import org.fife.rsta.ui.search.SearchEvent;
import org.fife.ui.rsyntaxtextarea.*;
import org.fife.ui.rtextarea.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.TextAttribute;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static java.awt.event.InputEvent.CTRL_DOWN_MASK;
import static net.emustudio.application.Constants.FONT_CODE;

public class REditor implements Editor {
    private final static Logger LOGGER = LoggerFactory.getLogger(REditor.class);
    private static final String COMPILER_STYLE = "text/emustudio";
    private final TextEditorPane textPane = new MultipleSelection.Pane();
    private final RTextScrollPane scrollPane = new RTextScrollPane(textPane) {
        @Override
        public void updateUI() {
            super.updateUI();
            // Swing calls this during construction and when the application changes look and feel.
            if (commands != null) {
                applyTheme();
            }
        }

        @Override
        protected void processMouseWheelEvent(MouseWheelEvent event) {
            int rotation = event.getWheelRotation();
            if (rotation != 0 && (event.getModifiersEx() & CTRL_DOWN_MASK) != 0) {
                setFontSize(getFontSize() + (rotation > 0 ? -1 : 1));
                event.consume();
            } else {
                super.processMouseWheelEvent(event);
            }
        }
    };
    private final List<DocumentListener> changeListeners = new ArrayList<>();

    private final Dialogs dialogs;
    private final List<FileType> fileTypes;
    private final Compiler compiler;
    private final EditorCommands commands;
    private final IncludeLinks includeLinks;
    private REditor sharedWith;
    private Consumer<Path> openFileHandler = path -> {
    };
    private boolean isnew = true;
    private SearchContext lastSearchedContext;

    public REditor(Dialogs dialogs) {
        this(dialogs, null);
    }

    @SuppressWarnings("unused")
    public REditor(Dialogs dialogs, Compiler compiler) {
        this.dialogs = Objects.requireNonNull(dialogs);
        this.compiler = compiler;

        UnicodeWriter.setWriteUtf8BOM(false);

        // RSyntaxTextArea 4.0.1 measures an empty suffix after trailing tabs.
        // Kerning routes that measurement through TextLayout, which rejects empty text.
        textPane.setFont(FONT_CODE.deriveFont(Collections.singletonMap(TextAttribute.KERNING, 0)));

        textPane.setEncoding(StandardCharsets.UTF_8.name());
        textPane.setAutoIndentEnabled(true);
        textPane.setBracketMatchingEnabled(true);
        textPane.setAntiAliasingEnabled(true);
        if (compiler != null) installCompilerSyntax();

        textPane.setCaretPosition(0);
        textPane.requestFocusInWindow();
        textPane.setMarkOccurrences(true);
        textPane.setClearWhitespaceLinesEnabled(false);
        scrollPane.setIconRowHeaderEnabled(true);

        bindFontZoom("zoomIn", 1,
                KeyStroke.getKeyStroke(KeyEvent.VK_PLUS, CTRL_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, CTRL_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, CTRL_DOWN_MASK | KeyEvent.SHIFT_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_ADD, CTRL_DOWN_MASK));
        bindFontZoom("zoomOut", -1,
                KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, CTRL_DOWN_MASK),
                KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, CTRL_DOWN_MASK));

        textPane.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    clearMarkedOccurences();
                }
            }
        });
        includeLinks = new IncludeLinks(textPane, compiler, () -> getCurrentFile().map(File::toPath),
                path -> openFileHandler.accept(path));

        if (compiler != null) {
            fileTypes = List.copyOf(compiler.getSourceFileTypes());
        } else {
            fileTypes = Collections.emptyList();
        }
        textPane.setDirty(false);
        commands = new EditorCommands(textPane, compiler, dialogs);
        applyTheme();
    }

    TextEditorPane textPane() {
        return textPane;
    }

    Compiler compiler() {
        return compiler;
    }

    REditor sourceEditor() {
        return sharedWith == null ? this : sharedWith;
    }

    EditorCommands commands() {
        return commands;
    }

    void configure(EditorState state) {
        commands.configure(state);
    }

    REditor mirror() {
        REditor mirror = new REditor(dialogs, compiler);
        mirror.sharedWith = this;
        mirror.textPane.setDocument(textPane.getDocument());
        mirror.commands.selections().installFilter();
        mirror.configure(commands.state());
        mirror.setOpenFileHandler(openFileHandler);
        return mirror;
    }

    @Override
    public Component getView() {
        return scrollPane;
    }

    @Override
    public void clearMarkedOccurences() {
        SearchEngine.find(textPane, new SearchContext());
    }

    @Override
    public void grabFocus() {
        textPane.grabFocus();
    }

    @Override
    public float getFontSize() {
        return textPane.getFont().getSize2D();
    }

    @Override
    public void setFontSize(float size) {
        float minimum = FONT_CODE.getSize2D() * MIN_FONT_ZOOM / 100.0f;
        float maximum = FONT_CODE.getSize2D() * MAX_FONT_ZOOM / 100.0f;
        textPane.setFont(textPane.getFont().deriveFont(Math.max(minimum, Math.min(size, maximum))));
    }

    @Override
    public void addFontSizeChangeListener(Runnable listener) {
        Objects.requireNonNull(listener);
        textPane.addPropertyChangeListener("font", e -> listener.run());
    }

    private void bindFontZoom(String name, int step, KeyStroke... keys) {
        textPane.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setFontSize(getFontSize() + step);
            }
        });
        for (KeyStroke key : keys) {
            textPane.getInputMap().put(key, name);
        }
    }

    @Override
    public void setPosition(SourceCodePosition position) {
        setPosition(position, false);
    }

    void setCompilerPosition(SourceCodePosition position) {
        setPosition(position, compiler != null
                && compiler.getSourcePositionColumnUnit() == SourceCodePosition.ColumnUnit.CODE_POINT);
    }

    private void setPosition(SourceCodePosition position, boolean codePointColumn) {
        if (position.line >= 0) {
            try {
                int line = Math.max(0, position.line - 1);
                int start = textPane.getLineStartOffset(line);
                int end = textPane.getLineEndOffset(line);
                if (line + 1 < textPane.getLineCount()) end--;
                int column = Math.max(0, position.column);
                if (codePointColumn) {
                    String text = textPane.getText(start, end - start);
                    column = text.offsetByCodePoints(0, Math.min(column, text.codePointCount(0, text.length())));
                }
                textPane.setCaretPosition(start + Math.min(column, end - start));
            } catch (BadLocationException ignored) {
            }
        }
    }

    @Override
    public boolean isDirty() {
        if (sharedWith != null) return sharedWith.isDirty();
        return textPane.isDirty();
    }

    @Override
    public boolean saveFile() {
        if (sharedWith != null) return sharedWith.saveFile();
        Optional<File> fileSource = Optional.ofNullable(textPane.getFileFullPath()).map(File::new);
        if (isnew || fileSource.isEmpty() || fileSource.filter(File::canWrite).isEmpty()) {
            return saveFileAs();
        } else {
            try {
                textPane.save();
                isnew = false;
                return true;
            } catch (IOException e) {
                LOGGER.error("Could not save file: {}", fileSource.get().getPath(), e);
                dialogs.showError("Cannot save current file. Please see log file for details.", "Error");
                return false;
            }
        }
    }

    @Override
    public Optional<File> getCurrentFile() {
        if (sharedWith != null) return sharedWith.getCurrentFile();
        return isnew ? Optional.empty() : Optional.ofNullable(textPane.getFileFullPath()).map(File::new);
    }

    @Override
    public boolean saveFileAs() {
        if (sharedWith != null) return sharedWith.saveFileAs();
        Optional<Path> savedPath = dialogs.chooseFile("Save file", "Save", getCurrentBaseDirectory(), true, fileTypes);
        if (savedPath.isPresent()) {
            try {
                textPane.saveAs(FileLocation.create(savedPath.get().toFile()));
                isnew = false;
                return true;
            } catch (IOException e) {
                LOGGER.error("Could not save file: {}", savedPath.get(), e);
                dialogs.showError("Cannot save current file. Please see log file for details.", "Error");
            }
        }
        return false;
    }

    @Override
    public boolean openFile() {
        return chooseFileToOpen().map(this::openFile).orElse(false);
    }

    Optional<Path> chooseFileToOpen() {
        return dialogs.chooseFile(
                "Open a file", "Open", getCurrentBaseDirectory(), false, openFilters()
        );
    }

    void addChangeListener(Runnable listener) {
        DocumentListener documentListener = onChange(listener);
        changeListeners.add(documentListener);
        textPane.getDocument().addDocumentListener(documentListener);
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

    void dispose() {
        commands.closeSettings();
        changeListeners.forEach(textPane.getDocument()::removeDocumentListener);
        changeListeners.clear();
        commands.selections().clear();
        if (textPane.getDocument().getProperty("activeSelections") == commands.selections()) {
            textPane.getDocument().putProperty("activeSelections", null);
        }
        // Detach Swing's document, undo and syntax listeners from a shared split document.
        textPane.setDocument(new RSyntaxDocument(SyntaxConstants.SYNTAX_STYLE_NONE));
    }

    void setOpenFileHandler(Consumer<Path> openFileHandler) {
        this.openFileHandler = Objects.requireNonNull(openFileHandler);
    }

    void openIncludeAt(int offset) {
        includeLinks.openAt(offset);
    }

    @Override
    public boolean openFile(Path fileName) {
        try {
            textPane.load(FileLocation.create(fileName.toString()));
            textPane.discardAllEdits();
            isnew = false;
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
    }

    @Override
    public void searchEvent(SearchEvent e) {
        SearchEvent.Type type = e.getType();
        SearchContext context = e.getSearchContext();
        SearchResult result;

        lastSearchedContext = context.clone();
        switch (type) {
            case MARK_ALL:
                SearchEngine.markAll(textPane, context);
                break;
            case FIND:
                result = SearchEngine.find(textPane, context);
                if (!result.wasFound() || result.isWrapped()) {
                    UIManager.getLookAndFeel().provideErrorFeedback(textPane);
                }
                break;
            case REPLACE:
                result = SearchEngine.replace(textPane, context);
                if (!result.wasFound() || result.isWrapped()) {
                    UIManager.getLookAndFeel().provideErrorFeedback(textPane);
                }
                break;
            case REPLACE_ALL:
                result = SearchEngine.replaceAll(textPane, context);
                dialogs.showInfo(result.getCount() + " occurrences replaced.", "Replace all");
                break;
            default:
                break;
        }
    }


    @Override
    public String getSelectedText() {
        return textPane.getSelectedText();
    }

    @Override
    public Optional<Boolean> findNext() {
        return Optional.ofNullable(lastSearchedContext).map(context -> {
            context.setSearchForward(true);
            context.setMarkAll(false);
            return SearchEngine.find(textPane, context).wasFound();
        });
    }

    @Override
    public Optional<Boolean> findPrevious() {
        return Optional.ofNullable(lastSearchedContext).map(context -> {
            context.setSearchForward(false);
            context.setMarkAll(false);
            return SearchEngine.find(textPane, context).wasFound();
        });
    }

    private Path getCurrentBaseDirectory() {
        return Optional.ofNullable(textPane.getFileFullPath())
                .filter(path -> !isnew)
                .map(Path::of)
                .map(Path::getParent)
                .orElseGet(() -> Path.of(System.getProperty("user.dir")));
    }

    private List<FileType> openFilters() {
        String[] sourceExtensions = fileTypes.stream()
                .flatMap(fileType -> fileType.getExtensions().stream())
                .distinct()
                .toArray(String[]::new);

        if (sourceExtensions.length == 0) {
            return Collections.emptyList();
        }
        return List.of(new FileType("All source files", sourceExtensions));
    }

    private void installCompilerSyntax() {
        // Keep compiler tokenization with the document when two panes share it.
        TokenMakerFactory fallback = TokenMakerFactory.getDefaultInstance();
        ((RSyntaxDocument) textPane.getDocument()).setTokenMakerFactory(new TokenMakerFactory() {
            @Override protected TokenMaker getTokenMakerImpl(String key) {
                return COMPILER_STYLE.equals(key) ? new RTokenMaker(compiler) : fallback.getTokenMaker(key);
            }

            @Override public Set<String> keySet() {
                Set<String> keys = new HashSet<>(fallback.keySet());
                keys.add(COMPILER_STYLE);
                return keys;
            }
        });
        textPane.setSyntaxEditingStyle(COMPILER_STYLE);
    }

    private void applyTheme() {
        boolean dark = FlatLaf.isLafDark();
        String resource = dark ? "themes/dark.xml" : "themes/default.xml";
        try {
            Theme theme = Theme.load(Theme.class.getResourceAsStream(resource), textPane.getFont());
            theme.apply(textPane);
            if (!dark) {
                applyLightTokenColors();
            }
            textPane.setForeground(textPane.getForegroundForTokenType(Token.IDENTIFIER));
            commands.applyColors();
        } catch (IOException e) {
            LOGGER.warn("Could not load the source editor theme {}", resource, e);
        }
    }

    private void applyLightTokenColors() {
        SyntaxScheme scheme = textPane.getSyntaxScheme();
        scheme.getStyle(Token.COMMENT_MARKUP).foreground = Constants.TOKEN_COMMENT;
        scheme.getStyle(Token.RESERVED_WORD).foreground = Constants.TOKEN_RESERVED;
        scheme.getStyle(Token.IDENTIFIER).foreground = Constants.TOKEN_IDENTIFIER;
        scheme.getStyle(Token.LITERAL_NUMBER_DECIMAL_INT).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_BACKQUOTE).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_BOOLEAN).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_CHAR).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_NUMBER_FLOAT).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_NUMBER_HEXADECIMAL).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.LITERAL_STRING_DOUBLE_QUOTE).foreground = Constants.TOKEN_LITERAL;
        scheme.getStyle(Token.ANNOTATION).foreground = Constants.TOKEN_LABEL;
        scheme.getStyle(Token.RESERVED_WORD_2).foreground = Constants.TOKEN_REGISTER;
        scheme.getStyle(Token.PREPROCESSOR).foreground = Constants.TOKEN_PREPROCESSOR;
        scheme.getStyle(Token.SEPARATOR).foreground = Constants.TOKEN_SEPARATOR;
        scheme.getStyle(Token.OPERATOR).foreground = Constants.TOKEN_OPERATOR;
        scheme.getStyle(Token.ERROR_IDENTIFIER).foreground = Constants.TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_CHAR).foreground = Constants.TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_NUMBER_FORMAT).foreground = Constants.TOKEN_ERROR;
        scheme.getStyle(Token.ERROR_STRING_DOUBLE).foreground = Constants.TOKEN_ERROR;
    }
}
