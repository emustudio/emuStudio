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
import org.fife.rsta.ui.search.SearchEvent;
import org.fife.ui.rsyntaxtextarea.*;
import org.fife.ui.rtextarea.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseWheelListener;
import java.awt.font.TextAttribute;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static java.awt.event.InputEvent.CTRL_DOWN_MASK;

public class REditor implements Editor {
    private final static Logger LOGGER = LoggerFactory.getLogger(REditor.class);

    private static final int FONT_DEFAULT_SIZE = 12;
    private static final Font FONT_CODE = loadFontResource(
            "/net/emustudio/application/gui/FiraCode-Regular.ttf", 13);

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

    private final TextEditorPane textPane = new TextEditorPane(RTextArea.INSERT_MODE, true) {
        @Override
        public void updateUI() {
            Font font = getFont();
            super.updateUI(); // resets the font
            if (font != null) {
                setFont(font);
            }
        }
    };
    private final RTextScrollPane scrollPane = new RTextScrollPane(textPane) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (getGutter() != null) { // not during construction
                applyTheme();
            }
        }
    };

    private final Dialogs dialogs;
    private final List<FileType> fileTypes;
    private boolean isnew = true;
    private SearchContext lastSearchedContext;
    private BreakpointGutter breakpoints;
    private Consumer<Path> includeOpener;

    public REditor(Dialogs dialogs) {
        this(dialogs, null);
    }

    @SuppressWarnings("unused")
    public REditor(Dialogs dialogs, Compiler compiler) {
        this.dialogs = Objects.requireNonNull(dialogs);

        UnicodeWriter.setWriteUtf8BOM(false);

        textPane.setFont(FONT_CODE);

        textPane.setCodeFoldingEnabled(false);
        textPane.setEncoding(StandardCharsets.UTF_8.name());
        textPane.setAnimateBracketMatching(true);
        textPane.setAutoIndentEnabled(true);
        textPane.setBracketMatchingEnabled(true);
        textPane.setAntiAliasingEnabled(true);
        textPane.clearParsers();

        textPane.setCaretPosition(0);
        textPane.requestFocusInWindow();
        textPane.setMarkOccurrences(true);
        textPane.setClearWhitespaceLinesEnabled(false);

        // CTRL+{mouse wheel} zooms text
        MouseWheelListener[] listeners = scrollPane.getMouseWheelListeners();
        for (MouseWheelListener listener : listeners) {
            scrollPane.removeMouseWheelListener(listener);
        }

        scrollPane.addMouseWheelListener(e -> {
            int wheelRotation = e.getWheelRotation();
            if (wheelRotation != 0 && (e.getModifiersEx() & CTRL_DOWN_MASK) != 0) {
                Font font = textPane.getFont();
                int currentSize = font.getSize();
                float newSize = (wheelRotation > 0) ? Math.max(currentSize - 1, FONT_DEFAULT_SIZE) : (currentSize + 1);
                textPane.setFont(font.deriveFont(newSize));
                e.consume();
            } else {
                for (MouseWheelListener listener : listeners) {
                    listener.mouseWheelMoved(e);
                }
            }
        });

        textPane.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    clearMarkedOccurences();
                }
            }
        });
        applyTheme();
        setupIncludeLinks();

        if (compiler != null) {
            fileTypes = compiler.getSourceFileTypes();
            RTokenMakerWrapper unusedButUseful = new RTokenMakerWrapper(compiler);

            AbstractTokenMakerFactory atmf = (AbstractTokenMakerFactory) TokenMakerFactory.getDefaultInstance();
            atmf.putMapping("text/emustudio", RTokenMakerWrapper.class.getName());
            textPane.setSyntaxEditingStyle("text/emustudio");
        } else {
            fileTypes = Collections.emptyList();
        }
        textPane.setDirty(false);
    }

    /**
     * Shows breakpoints in the margin, and lets the user add or remove them there. Call it only if the CPU supports
     * breakpoints.
     */
    public void showBreakpoints(AnnotationStore annotations, AnnotationOwners owners) {
        breakpoints = new BreakpointGutter(scrollPane, textPane, this::getCurrentFile, annotations, owners);
    }

    private void currentFileChanged() {
        if (breakpoints != null) {
            breakpoints.refresh();
        }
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

    @Override
    public boolean isDirty() {
        return textPane.isDirty();
    }

    @Override
    public boolean saveFile() {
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
                dialogs.showError("Cannot save current file. Please see log file for details.");
                return false;
            }
        }
    }

    @Override
    public Optional<File> getCurrentFile() {
        return isnew ? Optional.empty() : Optional.ofNullable(textPane.getFileFullPath()).map(File::new);
    }

    @Override
    public boolean saveFileAs() {
        File currentDirectory = Optional
                .ofNullable(textPane.getFileFullPath())
                .filter(p -> !isnew)
                .map(File::new)
                .orElse(new File(System.getProperty("user.dir")));

        Optional<Path> savedPath = dialogs.saveFile("Save file", currentDirectory.toPath(), fileTypes);
        if (savedPath.isPresent()) {
            try {
                textPane.saveAs(FileLocation.create(savedPath.get().toFile()));
                isnew = false;
                currentFileChanged();
                return true;
            } catch (IOException e) {
                LOGGER.error("Could not save file: " + savedPath.get(), e);
                dialogs.showError("Cannot save current file. Please see log file for details.");
            }
        }
        return false;
    }

    @Override
    public boolean openFile() {
        List<FileType> types = new ArrayList<>();
        String[] sourceExtensions = fileTypes.stream()
                .flatMap(type -> type.getExtensions().stream())
                .distinct()
                .toArray(String[]::new);
        if (fileTypes.size() > 1) {
            types.add(new FileType("All source files", sourceExtensions));
        }
        types.addAll(fileTypes);

        File currentDirectory = Optional
                .ofNullable(textPane.getFileFullPath())
                .filter(p -> !isnew)
                .map(File::new)
                .orElse(new File(System.getProperty("user.dir")));

        Optional<Path> openedFile = dialogs.openFile("Open a file", currentDirectory.toPath(), types);
        return openedFile.map(this::openFile).orElse(false);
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
            dialogs.showError("Could not open file: " + fileName + ". Please see log file for details.");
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
    public void searchEvent(SearchEvent e) {
        SearchEvent.Type type = e.getType();
        SearchContext context = e.getSearchContext();
        SearchResult result;

        lastSearchedContext = context.clone();
        switch (type) {
            default:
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
            return SearchEngine.find(textPane, context).wasFound();
        });
    }

    @Override
    public Optional<Boolean> findPrevious() {
        return Optional.ofNullable(lastSearchedContext).map(context -> {
            context.setSearchForward(false);
            return SearchEngine.find(textPane, context).wasFound();
        });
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
        return IncludePath.resolve(editedFile, token.getLexeme()).map(file -> new IncludeLink(file, tokenOffset));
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
                    .deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON));
            GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
            return font;
        } catch (Exception e) {
            LOGGER.warn("Could not load font {}", path, e);
            return new Font(Font.MONOSPACED, Font.PLAIN, size);
        }
    }
}
