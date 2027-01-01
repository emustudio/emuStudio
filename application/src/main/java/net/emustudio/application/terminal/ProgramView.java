/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.terminal;

import net.emustudio.application.DaemonThreads;
import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.settings.ConfigFiles;
import net.emustudio.application.ui.ExtendedDialogs;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Edits a source file, compiles it, shows messages of the compiler, and loads the compiled program with a chosen loader.
 * <p>
 * The compiler runs in the UI thread. Programs are loaded in the background, one at a time.
 */
@ThreadSafe
final class ProgramView {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProgramView.class);
    private static final double EDITOR_RATIO = 0.7;
    static final Key COMPILE_KEY = Key.of(Key.Code.F3);
    static final Key LOAD_KEY = Key.of(Key.Code.F3).withShift();

    private final VirtualComputer computer;
    private final ProgramLoaders programLoaders;
    private final ExtendedDialogs dialogs;
    private final Optional<Path> inputFile;
    private final SourceEditor editor;
    private final ExecutorService loader = Executors.newSingleThreadExecutor(DaemonThreads.named("Program loader"));

    private final Object lock = new Object();
    @GuardedBy("lock")
    private final List<Message> messages = new ArrayList<>();
    @GuardedBy("lock")
    private int compilation;
    @GuardedBy("lock")
    private boolean loadable;

    private Label status;
    private ListBox<Message> output;
    private Choice<ProgramLoaders.Target> targets;
    private Choice<FileType> outputType; // null if the compiler does not offer more types
    private Button load;

    ProgramView(VirtualComputer computer, ProgramLoaders programLoaders, ExtendedDialogs dialogs,
                Optional<Path> inputFile) {
        this.computer = Objects.requireNonNull(computer);
        this.programLoaders = Objects.requireNonNull(programLoaders);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.inputFile = Objects.requireNonNull(inputFile);
        this.editor = new SourceEditor(
                dialogs, computer.getCompiler().map(Compiler::getSourceFileTypes).orElse(List.of())
        );
    }

    void build(Container<?> container) {
        boolean hasCompiler = computer.getCompiler().isPresent();
        editor.buildToolbars(container);
        Split split = container.splitColumn().ratio(EDITOR_RATIO).grow();
        editor.buildText(split.first());
        Panel results = split.second();

        Panel compileRow = results.row();
        compileRow.button("Compile", this::compile)
                .shortcut(COMPILE_KEY)
                .tooltip("Save and compile the file (" + COMPILE_KEY + ")")
                .enabled(hasCompiler);
        List<FileType> outputTypes = computer.getCompiler().map(Compiler::getOutputFileTypes).orElse(List.of());
        if (outputTypes.size() > 1) {
            outputType = compileRow.choice("", outputTypes)
                    .format(FileType::getDescription)
                    .tooltip("Type of the compiled file");
        }
        status = compileRow.label(hasCompiler ? "Not compiled yet" : "The computer has no compiler")
                .style(Style.MUTED)
                .grow();

        output = results.listBox(List.<Message>of())
                .format(Message::toString)
                .tooltip("Enter shows the place in the text")
                .onOpen(this::showPosition)
                .grow();

        Panel loadRow = results.row();
        targets = loadRow.choice("Load to", List.<ProgramLoaders.Target>of())
                .format(ProgramLoaders.Target::getLabel)
                .tooltip("Where the compiled program goes")
                .grow();
        load = loadRow.button("Load", this::load)
                .shortcut(LOAD_KEY)
                .tooltip("Load the program, without reset; the memory pauses the computer (" + LOAD_KEY + ")")
                .enabled(false);
        inputFile.ifPresent(this::open);
    }

    private void open(Path file) {
        try {
            editor.open(file);
            editor.focus();
        } catch (IOException e) {
            LOGGER.error("Could not open file {}", file, e);
            status.text("Could not open " + file).style(Style.ERROR);
        }
    }

    /**
     * Asks whether to save the source file, if it is not saved. Call it in the UI thread.
     *
     * @return false if emuStudio should not end
     */
    boolean confirmClose() {
        return editor.confirmClose();
    }

    private void showPosition(Message message) {
        if (message.position != null && editor.moveTo(message.position)) {
            editor.focus();
        }
    }

    /**
     * Compiles or loads the program if the key is a shortcut of the Compile or Load button. Unlike the buttons, it
     * works also while the tab with them is hidden.
     *
     * @param key  pressed key
     * @param show shows the tab with the result; called only if the key was used
     * @return true if the key was used
     */
    boolean shortcut(Key key, Runnable show) {
        if (key.equals(COMPILE_KEY) && computer.getCompiler().isPresent()) {
            show.run();
            compile();
            return true;
        }
        if (key.equals(LOAD_KEY) && load()) {
            show.run();
            return true;
        }
        return false;
    }

    /**
     * Stops the loading thread; a program being loaded is loaded to the end.
     */
    void dispose() {
        loader.shutdown();
    }

    private void compile() {
        Optional<Compiler> compiler = computer.getCompiler();
        if (compiler.isEmpty()) {
            dialogs.showError("Compiler is not set", "Compile");
            return;
        }
        editor.synchronize().ifPresent(file -> {
            if (Files.isRegularFile(file)) {
                compile(compiler.get(), file);
            } else {
                dialogs.showError("The file " + file + " does not exist.", "Compile");
            }
        });
    }

    private void compile(Compiler compiler, Path file) {
        synchronized (lock) {
            compilation++;
            messages.clear();
            setLoadable(false);
        }
        output.items(List.of());
        targets.items(List.of());
        status.text("Compiling " + file.getFileName() + "…").style();

        List<FileType> outputTypes = compiler.getOutputFileTypes();
        if (outputTypes.isEmpty()) {
            add(new Message(CompilerMessage.Type.ERROR, "The compiler has no output file type."));
            finish(null);
            return;
        }
        FileType type = Optional.ofNullable(outputType).flatMap(Choice::getSelected).orElse(outputTypes.get(0));
        Path compiled = FileType.replaceExtension(
                file, compiler.getSourceFileTypes(), type.getExtensions().get(0)
        );
        CompilerListener listener = new CompilerListener() {
            private Message firstError; // in the edited file

            @Override
            public void onMessage(CompilerMessage message) {
                Message added = new Message(message.getType(), message.toString(), message.getPosition().orElse(null));
                add(added);
                if (firstError == null && added.type == CompilerMessage.Type.ERROR && added.position != null
                        && editor.moveTo(added.position)) {
                    firstError = added;
                }
                if (firstError != null) {
                    output.select(firstError);
                }
            }
        };
        boolean successful = false;
        compiler.addCompilerListener(listener);
        try {
            successful = compiler.compile(file, compiled, List.of(ConfigFiles.getStandardLibraryPath()));
        } catch (RuntimeException e) {
            LOGGER.error("Compiler failed on file {}", file, e);
            add(new Message(CompilerMessage.Type.ERROR, "The compiler failed: " + e));
        } finally {
            compiler.removeCompilerListener(listener);
        }
        finish(successful ? compiled : null);
    }

    private void finish(Path compiled) {
        if (compiled == null) {
            long errors;
            synchronized (lock) {
                errors = messages.stream().filter(m -> m.type == CompilerMessage.Type.ERROR).count();
            }
            status.text(errors == 0 ? "Compilation failed"
                    : "Compilation failed: " + errors + (errors == 1 ? " error" : " errors")).style(Style.ERROR);
            return;
        }
        status.text("Compiled to " + compiled.getFileName()).style();
        List<ProgramLoaders.Target> found = programLoaders.getTargets();
        if (found.isEmpty()) {
            add(new Message(CompilerMessage.Type.INFO, "No plugin can load the program"));
        }
        targets.items(found);
        synchronized (lock) {
            setLoadable(!found.isEmpty());
        }
    }

    /**
     * Starts loading the program to the selected target.
     *
     * @return false if there is nothing to load, or a program is being loaded
     */
    private boolean load() {
        Optional<ProgramLoaders.Target> selected = targets.getSelected();
        int loadedCompilation;
        synchronized (lock) {
            if (!loadable || selected.isEmpty()) {
                return false;
            }
            loadedCompilation = compilation;
            setLoadable(false);
        }
        ProgramLoaders.Target target = selected.get();
        try {
            loader.execute(() -> {
                IOException failure = null;
                try {
                    target.load();
                } catch (IOException e) {
                    failure = e;
                } catch (Throwable e) {
                    LOGGER.error("Program loader \"{}\" failed", target.getLabel(), e);
                    failure = new IOException("Unexpected error: " + e, e);
                }
                loaded(loadedCompilation, target, failure);
            });
        } catch (RejectedExecutionException e) {
            synchronized (lock) {
                if (loadedCompilation == compilation) {
                    setLoadable(true);
                }
            }
        }
        return true;
    }

    private void loaded(int loadedCompilation, ProgramLoaders.Target target, IOException failure) {
        Message message;
        if (failure != null) {
            message = new Message(CompilerMessage.Type.ERROR,
                    "Could not load to " + target.getLabel() + ": " + failure.getMessage());
        } else {
            OptionalInt start = target.getProgram().getEntryPoint();
            message = new Message(CompilerMessage.Type.INFO, target.isMemory() && start.isPresent()
                    ? String.format("Loaded to %s. The next reset starts the program at 0x%04X.",
                    target.getLabel(), start.getAsInt())
                    : "Loaded to " + target.getLabel() + ".");
        }
        synchronized (lock) {
            if (loadedCompilation != compilation) {
                if (failure != null) {
                    LOGGER.error("Could not load the previous program to {}: {}", target.getLabel(), failure.getMessage());
                }
                return;
            }
            add(message);
            setLoadable(true);
        }
    }

    @GuardedBy("lock")
    private void setLoadable(boolean loadable) {
        this.loadable = loadable;
        load.enabled(loadable);
    }

    private void add(Message message) {
        List<Message> shown;
        synchronized (lock) {
            messages.add(message);
            shown = List.copyOf(messages);
        }
        output.items(shown).select(message);
    }

    @Immutable
    private static final class Message {
        private final CompilerMessage.Type type;
        private final String text;
        private final SourceCodePosition position; // null if there is none

        private Message(CompilerMessage.Type type, String text) {
            this(type, text, null);
        }

        private Message(CompilerMessage.Type type, String text, SourceCodePosition position) {
            this.type = Objects.requireNonNull(type);
            this.text = Objects.requireNonNull(text);
            this.position = position;
        }

        @Override
        public String toString() {
            switch (type) {
                case ERROR:
                    return "error: " + text;
                case WARNING:
                    return "warning: " + text;
                default:
                    return text;
            }
        }
    }
}
