/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.ast;

import net.emustudio.plugins.compiler.as8080.CompileError;

import java.util.*;

public class NameSpace {
    private final List<CompileError> errors = new ArrayList<>();
    private final Map<String, Evaluated> definitions = new HashMap<>();

    private final Map<String, Evaluated> previousDefinitions;
    private final boolean trackRelocation;
    private final Map<String, Evaluated> forwardReads = new HashMap<>();
    private final Deque<Map<String, Evaluated>> arguments = new ArrayDeque<>();

    public NameSpace() {
        this(Map.of(), false);
    }

    public NameSpace(Map<String, Evaluated> previousDefinitions, boolean trackRelocation) {
        this.previousDefinitions = previousDefinitions;
        this.trackRelocation = trackRelocation;
    }

    public void pushArguments(Map<String, Evaluated> scope) {
        arguments.push(scope);
    }

    public void popArguments() {
        arguments.pop();
    }

    public boolean isDefined(String id) {
        return definitions.containsKey(id) || arguments.stream().anyMatch(scope -> scope.containsKey(id));
    }

    public boolean forwardValuesChanged(Map<String, Evaluated> newDefinitions) {
        return forwardReads.entrySet().stream().anyMatch(entry ->
                !sameValue(entry.getValue(), newDefinitions.get(entry.getKey())));
    }

    private boolean sameValue(Evaluated previous, Evaluated current) {
        return previous == current || (previous != null && current != null
                && previous.value == current.value && previous.isAddress == current.isAddress
                && (!trackRelocation || previous.relocation.equals(current.relocation)));
    }

    public void error(CompileError error) {
        errors.add(Objects.requireNonNull(error));
    }

    public boolean hasError(int errorCode) {
        return errors.stream().anyMatch(e -> e.errorCode == errorCode);
    }

    public boolean hasNoErrors() {
        return errors.isEmpty();
    }

    public void put(String id, Evaluated value) {
        definitions.put(id, value);
    }

    public void remove(String id) {
        definitions.remove(id);
    }

    public Evaluated get(String id) {
        for (Map<String, Evaluated> scope : arguments) {
            if (scope.containsKey(id)) {
                return scope.get(id);
            }
        }
        if (definitions.containsKey(id)) {
            return definitions.get(id);
        }
        Evaluated forward = previousDefinitions.get(id);
        forwardReads.put(id, forward);
        return forward;
    }

    public List<CompileError> getErrors() {
        return Collections.unmodifiableList(errors);
    }

    @Override
    public String toString() {
        return "NameSpace{" +
                "errors=" + errors +
                '}';
    }
}
