/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Symbols which always exist. All their parameters are numbers.
 */
enum Builtin {
    PC("pc", "", false, "address of the next executed instruction"),
    ADDR("addr", "", false, "address of the row in a debugger column, pc elsewhere"),
    STATE("state", "", true, "run state of the CPU"),
    FREQ("freq", "", true, "measured frequency of the CPU"),
    INSTR("instr", "a", true, "text of the instruction at the address a; addr if a is missing"),
    OPCODE("opcode", "a", true, "all bytes of the instruction"),
    LEN("len", "a", false, "length of the instruction in memory cells"),
    NEXT("next", "a", false, "address of the following instruction"),
    LABEL("label", "a", true, "labels at the address"),
    COMMENT("comment", "a", true, "comments at the address"),
    HEX("hex", "x, bits", true, "hexadecimal number; bits of the widest used symbol if bits is missing"),
    DEC("dec", "x", true, "decimal number"),
    SDEC("sdec", "x, bits", true, "decimal number read as signed"),
    OCT("oct", "x, bits", true, "octal digits"),
    BIN("bin", "x, bits", true, "binary digits"),
    CHR("chr", "x", true, "character with the code x"),
    FLT("flt", "x, bits", true, "floating-point number with 32 or 64 bits");

    private static final Map<String, Builtin> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toMap(b -> b.name, Function.identity()));

    final String name;
    final String parameters;
    final boolean text;
    final String description;

    Builtin(String name, String parameters, boolean text, String description) {
        this.name = name;
        this.parameters = parameters;
        this.text = text;
        this.description = description;
    }

    static Optional<Builtin> byName(String name) {
        return Optional.ofNullable(BY_NAME.get(name));
    }

    /**
     * @return the least number of arguments; the last parameter is optional, except for formatters with one parameter
     */
    int minArguments() {
        switch (this) {
            case HEX:
            case SDEC:
            case OCT:
            case BIN:
            case FLT:
            case DEC:
            case CHR:
                return 1;
            default:
                return 0;
        }
    }

    int maxArguments() {
        return parameters.isEmpty() ? 0 : parameters.split(",").length;
    }

    boolean hasBitsParameter() {
        return maxArguments() == 2;
    }

    String usage() {
        return parameters.isEmpty() ? name : name + "(" + parameters + ")";
    }
}
