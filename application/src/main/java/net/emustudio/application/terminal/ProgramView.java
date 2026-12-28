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
package net.emustudio.application.terminal;

import net.emustudio.application.compilation.ProgramLoaders;
import net.emustudio.application.gui.ExtendedDialogs;
import net.emustudio.application.virtualcomputer.VirtualComputer;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.plugin.compiler.Compiler;
import net.emustudio.emulib.plugin.compiler.CompilerListener;
import net.emustudio.emulib.plugin.compiler.CompilerMessage;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Container;
import net.emustudio.emulib.ui.Key;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.TextField;
import net.jcip.annotations.GuardedBy;
import net.jcip.annotations.Immutable;
import net.jcip.annotations.ThreadSafe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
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
 * Compiles a source file typed by the user, shows messages of the compiler, and loads the compiled program with a
 * chosen loader.
 * <p>
 * The compiler runs in the UI thread. Programs are loaded in the background, one at a time.
 */
@ThreadSafe
final class ProgramView {
    private static final Logger LOGGER = LoggerFactory.getLogger(ProgramView.class);
    static final Key COMPILE_KEY = Key.of(Key.Code.F3);
    static final Key LOAD_KEY = Key.of(Key.Code.F3).withShift();

    private final VirtualComputer computer;
    private final ProgramLoaders programLoaders;
    private final ExtendedDialogs dialogs;
    private final Optional<Path> inputFile;
    private final ExecutorService loader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Program loader");
        thread.setDaemon(true);
        return thread;
    });

    private final Object lock = new Object();
    @GuardedBy("lock")
    private final List<Message> messages = new ArrayList<>();
    @GuardedBy("lock")
    private int compilation;
    @GuardedBy("lock")
    private boolean loadable;

    private TextField source;
    private Label status;
    private ListBox<Message> output;
    private Choice<ProgramLoaders.Target> targets;
    private Button load;

    ProgramView(VirtualComputer computer, ProgramLoaders programLoaders, ExtendedDialogs dialogs,
                Optional<Path> inputFile) {
        this.computer = Objects.requireNonNull(computer);
        this.programLoaders = Objects.requireNonNull(programLoaders);
        this.dialogs = Objects.requireNonNull(dialogs);
        this.inputFile = Objects.requireNonNull(inputFile);
    }

    void build(Container<?> container) {
        boolean hasCompiler = computer.getCompiler().isPresent();
        source = container.textField("Source")
                .text(inputFile.map(Path::toString).orElse(""))
                .tooltip("Path of the source file; Enter compiles it")
                .onEnter(text -> compile());

        Panel compileRow = container.row();
        compileRow.button("Compile", this::compile)
                .shortcut(COMPILE_KEY)
                .tooltip("Compile the source file (" + COMPILE_KEY + ")")
                .enabled(hasCompiler);
        status = compileRow.label(hasCompiler ? "Not compiled yet" : "The computer has no compiler")
                .style(Style.MUTED)
                .grow();

        output = container.listBox(List.<Message>of()).format(Message::toString).grow();

        Panel loadRow = container.row();
        targets = loadRow.choice("Load to", List.<ProgramLoaders.Target>of())
                .format(ProgramLoaders.Target::getLabel)
                .tooltip("Where the compiled program goes")
                .grow();
        load = loadRow.button("Load", this::load)
                .shortcut(LOAD_KEY)
                .tooltip("Load the program, without reset (" + LOAD_KEY + ")")
                .enabled(false);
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
        String text = source.getText().strip();
        if (text.isEmpty()) {
            dialogs.showError("Type the path of the source file.", "Compile");
            return;
        }
        Path file;
        try {
            file = toPath(text);
        } catch (InvalidPathException e) {
            dialogs.showError("Invalid path: " + e.getMessage(), "Compile");
            return;
        }
        if (!Files.isRegularFile(file)) {
            dialogs.showError("The file " + file + " does not exist.", "Compile");
            return;
        }
        compile(compiler.get(), file);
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
        Path compiled = FileType.replaceExtension(
                file, compiler.getSourceFileTypes(), outputTypes.get(0).getExtensions().get(0)
        );
        CompilerListener listener = new CompilerListener() {
            @Override
            public void onMessage(CompilerMessage message) {
                add(new Message(message.getType(), message.toString()));
            }
        };
        boolean successful = false;
        compiler.addCompilerListener(listener);
        try {
            successful = compiler.compile(file, compiled);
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

    /**
     * Expands {@code ~} at the beginning to the home directory, as a shell does.
     */
    private static Path toPath(String text) {
        if (text.equals("~") || text.startsWith("~" + File.separator)) {
            return Path.of(System.getProperty("user.home") + text.substring(1));
        }
        return Path.of(text);
    }

    @Immutable
    private static final class Message {
        private final CompilerMessage.Type type;
        private final String text;

        private Message(CompilerMessage.Type type, String text) {
            this.type = Objects.requireNonNull(type);
            this.text = Objects.requireNonNull(text);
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
