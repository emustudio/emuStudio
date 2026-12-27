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
    DEC("dec", "x", true, "unsigned decimal number"),
    SDEC("sdec", "x, bits", true, "signed decimal number"),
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
