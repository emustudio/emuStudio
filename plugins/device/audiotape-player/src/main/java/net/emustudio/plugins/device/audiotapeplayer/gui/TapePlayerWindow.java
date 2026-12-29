/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer.gui;

import net.emustudio.emulib.application.ApplicationApi;
import net.emustudio.emulib.application.PluginSettings;
import net.emustudio.emulib.io.FileLoader;
import net.emustudio.emulib.io.FileType;
import net.emustudio.emulib.ui.Button;
import net.emustudio.emulib.ui.Choice;
import net.emustudio.emulib.ui.Dialogs;
import net.emustudio.emulib.ui.Label;
import net.emustudio.emulib.ui.ListBox;
import net.emustudio.emulib.ui.Panel;
import net.emustudio.emulib.ui.Progress;
import net.emustudio.emulib.ui.Section;
import net.emustudio.emulib.ui.Split;
import net.emustudio.emulib.ui.Style;
import net.emustudio.emulib.ui.Table;
import net.emustudio.emulib.ui.Tabs;
import net.emustudio.emulib.ui.TextField;
import net.emustudio.emulib.ui.Toolbar;
import net.emustudio.emulib.ui.Window;
import net.emustudio.plugins.device.audiotapeplayer.AutomationEvent;
import net.emustudio.plugins.device.audiotapeplayer.DeviceImpl;
import net.emustudio.plugins.device.audiotapeplayer.TapeAutomation;
import net.emustudio.plugins.device.audiotapeplayer.TapeEvent;
import net.emustudio.plugins.device.audiotapeplayer.TapePlayer;
import net.jcip.annotations.GuardedBy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Window with tape images in a directory, the player, and steps of the automation.
 */
public class TapePlayerWindow {
    private static final Logger LOGGER = LoggerFactory.getLogger(TapePlayerWindow.class);
    private static final String TITLE_LOAD = "Load tape";
    private static final String TITLE_SAVE = "Save tape content";
    private static final String TITLE_ADD = "Add step";
    private static final List<FileType> LOG_TYPES = List.of(new FileType("Tab-separated values", "tsv"));

    private final PluginSettings settings;
    private final TapePlayer player;
    private final TapeAutomation automation;
    private final Dialogs dialogs;
    private final Window window;

    private final TextField directoryField;
    private final ListBox<Path> tapes;

    private final Button play;
    private final Button stop;
    private final Button eject;
    private final Button save;
    private final TextField tape;
    private final Label status;
    private final Progress progress;
    private final TapeEventsModel eventsModel = new TapeEventsModel();
    private final Table eventsTable;

    private final Button playSteps;
    private final Button stopSteps;
    private final List<Button> editButtons;
    private final Choice<AutomationEvent.Type> stepType;
    private final ListBox<AutomationEvent> stepsList;

    private Path directory; // UI thread only
    private volatile List<AutomationEvent> steps;

    @GuardedBy("this")
    private int shownEvent = -1;
    @GuardedBy("this")
    private AutomationEvent shownStep;

    /**
     * Creates the window.
     *
     * @param title          title of the plugin
     * @param applicationApi emuStudio API
     * @param settings       settings, where the directory and the steps are saved
     * @param player         tape player
     * @param automation     automation of the player
     */
    public TapePlayerWindow(String title, ApplicationApi applicationApi, PluginSettings settings, TapePlayer player,
                            TapeAutomation automation) {
        this.settings = Objects.requireNonNull(settings);
        this.player = Objects.requireNonNull(player);
        this.automation = Objects.requireNonNull(automation);
        this.dialogs = applicationApi.getDialogs();
        this.steps = loadSteps();
        this.directory = DeviceImpl.inMedia(settings.getPath(DeviceImpl.TAPE_DIRECTORY).orElse(Path.of("")))
                .toAbsolutePath();
        this.window = applicationApi.getGUI().window(title);

        Split split = window.splitRow().ratio(0.35).grow();
        Section available = split.first().section("Available tapes").grow();
        Panel directoryRow = available.row();
        directoryField = directoryRow.textField("").length(24).editable(false).grow();
        directoryRow.button("Browse...", this::chooseDirectory).icon(icon("open-file"));
        tapes = available.listBox(List.<Path>of())
                .format(path -> path.getFileName().toString())
                .onOpen(this::load)
                .grow();
        Panel tapesRow = available.row();
        tapesRow.button("Load", () -> tapes.getSelected().ifPresent(this::load))
                .icon(icon("load"))
                .tooltip("Insert the selected tape to the player");
        tapesRow.button("Refresh", this::showDirectory).icon(icon("refresh")).tooltip("Read the directory again");

        Tabs tabs = split.second().tabs().grow();
        Panel playerTab = tabs.tab("Player");
        Toolbar toolbar = playerTab.toolbar();
        play = toolbar.button("Play", player::play)
                .icon(icon("play"))
                .tooltip("Play the tape from the beginning; it moves when the CPU runs");
        stop = toolbar.button("Stop", player::stop).icon(icon("stop")).tooltip("Stop the tape");
        eject = toolbar.button("Eject", player::eject).icon(icon("eject")).tooltip("Take the tape out");
        toolbar.separator();
        save = toolbar.button("Save content...", this::saveContent)
                .icon(icon("save"))
                .tooltip("Save the table to a text file");
        tape = playerTab.textField("Tape").length(40).editable(false);
        status = playerTab.row("Status").label("").style(Style.BOLD);
        progress = playerTab.progress("Played");
        eventsTable = playerTab.table(eventsModel).wholeRows().grow();

        Panel automationTab = tabs.tab("Automation");
        Toolbar stepsToolbar = automationTab.toolbar();
        playSteps = stepsToolbar.button("Play", () -> automation.play(steps))
                .icon(icon("play"))
                .tooltip("Perform the steps from the first one");
        stopSteps = stepsToolbar.button("Stop", automation::stop).icon(icon("stop")).tooltip("Stop the automation");
        stepsToolbar.separator();
        Button remove = stepsToolbar.button("Remove", this::removeStep)
                .icon(icon("remove"))
                .tooltip("Remove the selected step");
        Button up = stepsToolbar.button("Up", () -> moveStep(-1))
                .icon(icon("move-up"))
                .tooltip("Move the selected step up");
        Button down = stepsToolbar.button("Down", () -> moveStep(1))
                .icon(icon("move-down"))
                .tooltip("Move the selected step down");
        stepsList = automationTab.listBox(steps).itemStyle(this::getStepStyle).grow();
        Panel addRow = automationTab.row();
        stepType = addRow.choice("New step", List.of(AutomationEvent.Type.values()));
        Button add = addRow.button("Add", this::addStep)
                .icon(icon("add"))
                .tooltip("Add the step to the end; Load tape uses the tape selected in the list");
        editButtons = List.of(add, remove, up, down);

        showDirectory();
        player.setChangeListener(this::update);
        automation.setChangeListener(this::update);
        update();
    }

    private static URL icon(String name) {
        return TapePlayerWindow.class.getResource("icons/" + name + ".svg");
    }

    /**
     * Opens the window, or brings it to the front.
     */
    public void show() {
        window.show();
    }

    // Called by any thread. It must not call anything that locks the player or the automation.
    private synchronized void update() {
        TapePlayer.State state = player.getState();
        boolean playing = state == TapePlayer.State.PLAYING;
        AutomationEvent currentStep = automation.getCurrent().orElse(null);
        boolean automated = currentStep != null;

        play.enabled(state == TapePlayer.State.STOPPED && !automated);
        stop.enabled(playing);
        eject.enabled(state != TapePlayer.State.EMPTY);
        tape.text(player.getTape().map(path -> path.getFileName().toString()).orElse(""));
        status.text(playing ? "Playing" : (state == TapePlayer.State.STOPPED) ? "Stopped" : "No tape");
        int percent = player.getProgress();
        progress.value(percent / 100.0).text(percent + " %");

        List<TapeEvent> events = player.getEvents();
        if (events != eventsModel.getEvents()) {
            eventsModel.setEvents(events);
            eventsTable.clearSelection().update();
            shownEvent = -1;
        }
        save.enabled(!events.isEmpty());
        int event = player.getCurrentEvent();
        if (event != shownEvent && event < events.size()) {
            shownEvent = event;
            if (event >= 0) {
                eventsTable.select(event, 0);
            }
        }

        playSteps.enabled(!automated && !playing && !steps.isEmpty());
        stopSteps.enabled(automated);
        editButtons.forEach(button -> button.enabled(!automated));
        if (currentStep != shownStep) {
            shownStep = currentStep;
            stepsList.items(steps);
        }
    }

    private void chooseDirectory() {
        dialogs.chooseDirectory("Directory with tapes", directory).ifPresent(path -> {
            directory = path.toAbsolutePath();
            settings.set(DeviceImpl.TAPE_DIRECTORY, directory);
            showDirectory();
        });
    }

    private void showDirectory() {
        directoryField.text(directory.toString()).tooltip(directory.toString());
        try (Stream<Path> files = Files.list(directory)) {
            tapes.items(files
                    .filter(path -> FileLoader.Format.fromPath(path).filter(FileLoader.Format::isTape).isPresent())
                    .filter(Files::isRegularFile)
                    .sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString()))
                    .collect(Collectors.toList()));
        } catch (IOException e) {
            LOGGER.warn("Cannot read directory {}", directory, e);
            tapes.items(List.of());
        }
    }

    private void load(Path path) {
        try {
            player.load(path);
        } catch (IOException e) {
            dialogs.showError("Cannot load " + path + ": " + e.getMessage(), TITLE_LOAD);
        }
    }

    private void saveContent() {
        dialogs.saveFile(TITLE_SAVE, null, LOG_TYPES).ifPresent(file -> {
            try {
                eventsModel.save(file);
            } catch (IOException e) {
                dialogs.showError("Cannot save " + file + ": " + e.getMessage(), TITLE_SAVE);
            }
        });
    }

    // Automation

    private List<AutomationEvent> loadSteps() {
        try {
            return AutomationEvent.parseAll(
                    settings.getList(DeviceImpl.AUTOMATION_EVENTS, String.class).orElse(List.of()));
        } catch (IllegalArgumentException e) {
            LOGGER.error("Setting {} is not valid", DeviceImpl.AUTOMATION_EVENTS, e);
            return List.of();
        }
    }

    private Set<Style> getStepStyle(AutomationEvent step) {
        return automation.getCurrent().filter(current -> current == step).isPresent()
                ? Set.of(Style.HIGHLIGHT)
                : Set.of();
    }

    private void setSteps(List<AutomationEvent> newSteps) {
        steps = List.copyOf(newSteps);
        settings.set(DeviceImpl.AUTOMATION_EVENTS,
                steps.stream().map(AutomationEvent::serialize).collect(Collectors.toList()));
        stepsList.items(steps);
        update();
    }

    private void addStep() {
        stepType.getSelected().flatMap(this::readStep).ifPresent(step -> {
            List<AutomationEvent> newSteps = new ArrayList<>(steps);
            newSteps.add(step);
            setSteps(newSteps);
            stepsList.select(step);
        });
    }

    private Optional<AutomationEvent> readStep(AutomationEvent.Type type) {
        switch (type) {
            case LOAD_TAPE:
                Optional<Path> selected = tapes.getSelected();
                if (selected.isEmpty()) {
                    dialogs.showInfo("Select a tape in the list first.", TITLE_ADD);
                }
                return selected.map(path -> new AutomationEvent(type, path.toString()));
            case DELAY:
                return dialogs.readInteger("Delay in seconds:", TITLE_ADD, 1)
                        .filter(seconds -> seconds > 0 && seconds < 1_000_000)
                        .map(seconds -> new AutomationEvent(type, seconds.toString()));
            default:
                return Optional.of(new AutomationEvent(type));
        }
    }

    private void removeStep() {
        stepsList.getSelected().ifPresent(step -> {
            List<AutomationEvent> newSteps = new ArrayList<>(steps);
            newSteps.remove(step);
            setSteps(newSteps);
        });
    }

    private void moveStep(int offset) {
        stepsList.getSelected().ifPresent(step -> {
            List<AutomationEvent> newSteps = new ArrayList<>(steps);
            int from = newSteps.indexOf(step);
            int to = from + offset;
            if (from >= 0 && to >= 0 && to < newSteps.size()) {
                Collections.swap(newSteps, from, to);
                setSteps(newSteps);
                stepsList.select(step);
            }
        });
    }
}
