/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.visitors;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class CreateVisitors {
    private final static Map<Path, CreatePseudoVisitor> PSEUDO_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateExprVisitor> EXPR_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateInstrVisitor> INSTR_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateDataVisitor> DATA_CACHE = new ConcurrentHashMap<>();
    private final static Map<Path, CreateLineVisitor> LINE_CACHE = new ConcurrentHashMap<>();

    static CreatePseudoVisitor pseudo(Path sourceFileName) {
        PSEUDO_CACHE.putIfAbsent(sourceFileName, new CreatePseudoVisitor(sourceFileName));
        return PSEUDO_CACHE.get(sourceFileName);
    }

    static CreateExprVisitor expr(Path sourceFileName) {
        EXPR_CACHE.putIfAbsent(sourceFileName, new CreateExprVisitor(sourceFileName));
        return EXPR_CACHE.get(sourceFileName);
    }

    static CreateInstrVisitor instr(Path sourceFileName) {
        INSTR_CACHE.putIfAbsent(sourceFileName, new CreateInstrVisitor(sourceFileName));
        return INSTR_CACHE.get(sourceFileName);
    }

    static CreateDataVisitor data(Path sourceFileName) {
        DATA_CACHE.putIfAbsent(sourceFileName, new CreateDataVisitor(sourceFileName));
        return DATA_CACHE.get(sourceFileName);
    }

    static CreateLineVisitor line(Path sourceFileName) {
        LINE_CACHE.putIfAbsent(sourceFileName, new CreateLineVisitor(sourceFileName));
        return LINE_CACHE.get(sourceFileName);
    }
}
