/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.audiotapeplayer;

import net.jcip.annotations.Immutable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One step of the automation. In the settings, it is {@code TYPE} or {@code TYPE:parameter}, for example
 * {@code LOAD_TAPE:game.tzx}.
 * <p>
 * Two steps with the same content are still two steps, so they are compared by identity.
 */
@Immutable
public final class AutomationEvent {

    /**
     * What the step does.
     */
    public enum Type {
        LOAD_TAPE("Load tape"),
        DELAY("Delay"),
        PLAY("Play tape"),
        STOP("Stop tape"),
        RESET("Reset player"),
        UNLOAD("Unload tape");

        private final String title;

        Type(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private final Type type; // null if the step is not valid
    private final String parameter; // the whole text if the step is not valid

    private AutomationEvent(String invalidText) {
        this.type = null;
        this.parameter = invalidText;
    }

    /**
     * Creates a step without a parameter.
     *
     * @param type type
     * @throws IllegalArgumentException if the type needs a parameter
     */
    public AutomationEvent(Type type) {
        this(type, "");
    }

    /**
     * Creates a step.
     *
     * @param type      type
     * @param parameter file of a tape, or number of seconds of a delay; otherwise empty
     * @throws IllegalArgumentException if the parameter is not valid
     */
    public AutomationEvent(Type type, String parameter) {
        this.type = Objects.requireNonNull(type);
        this.parameter = parameter.trim();
        switch (type) {
            case LOAD_TAPE:
                if (this.parameter.isEmpty()) {
                    throw new IllegalArgumentException(type.name() + " needs a file");
                }
                break;
            case DELAY:
                if (!this.parameter.matches("[0-9]{1,6}")) {
                    throw new IllegalArgumentException(
                            type.name() + " needs a number of seconds, not '" + this.parameter + "'");
                }
                break;
            default:
                if (!this.parameter.isEmpty()) {
                    throw new IllegalArgumentException(
                            type.name() + " has no parameter, but there is '" + this.parameter + "'");
                }
        }
    }

    /**
     * Reads steps from the settings.
     *
     * @param texts steps as texts
     * @return steps
     * @throws IllegalArgumentException if a text is not valid
     */
    public static List<AutomationEvent> parseAll(List<String> texts) {
        List<AutomationEvent> events = new ArrayList<>();
        for (String text : texts) {
            events.add(parse(text));
        }
        return events;
    }

    /**
     * Reads a step which the user can see and remove even if it is not valid.
     *
     * @param text step as a text
     * @return step. If the text is not valid, the step only keeps it and cannot be performed, see {@link #isValid()}.
     */
    public static AutomationEvent parseLeniently(String text) {
        try {
            return parse(text);
        } catch (IllegalArgumentException e) {
            return new AutomationEvent(text);
        }
    }

    private static AutomationEvent parse(String text) {
        int colon = text.indexOf(':');
        String typeName = (colon < 0) ? text : text.substring(0, colon);
        Type type;
        try {
            type = Type.valueOf(typeName.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown step '" + text + "'", e);
        }
        return new AutomationEvent(type, (colon < 0) ? "" : text.substring(colon + 1));
    }

    public boolean isValid() {
        return type != null;
    }

    /**
     * Returns the text for the settings.
     *
     * @return text which {@link #parseAll(List)} can read; the original one if the step is not valid
     */
    public String serialize() {
        if (!isValid()) {
            return parameter;
        }
        return parameter.isEmpty() ? type.name() : type.name() + ":" + parameter;
    }

    public Type getType() {
        return type;
    }

    public String getParameter() {
        return parameter;
    }

    @Override
    public String toString() {
        if (!isValid()) {
            return "Not valid: " + parameter;
        }
        if (parameter.isEmpty()) {
            return type.toString();
        }
        return type + ": " + parameter + (type == Type.DELAY ? " s" : "");
    }
}
