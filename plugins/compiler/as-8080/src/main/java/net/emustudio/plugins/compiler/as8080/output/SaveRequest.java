/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.compiler.as8080.output;

import net.emustudio.emulib.plugin.compiler.CompileException;
import net.emustudio.emulib.plugin.compiler.SourceCodePosition;

/** Evaluated operands of one active SAVE statement, in source execution order. */
public final class SaveRequest {
    public enum Kind {
        BIN(1, 2, -1), EMPTY(0, 0, -1), BASIC(2, 4, 0), NUMBERS(2, 3, 1),
        CHARS(2, 3, 2), CODE(2, 4, 3), HEADLESS(2, 3, -1);

        private final int minimumOperands;
        private final int maximumOperands;
        final int headerType;

        Kind(int minimumOperands, int maximumOperands, int headerType) {
            this.minimumOperands = minimumOperands;
            this.maximumOperands = maximumOperands;
            this.headerType = headerType;
        }

        public static Kind parse(String format, String block, SourceCodePosition position) {
            if ("bin".equalsIgnoreCase(format)) {
                return BIN;
            }
            if ("tap".equalsIgnoreCase(format)) {
                for (Kind kind : values()) {
                    if (kind != BIN && kind.name().equalsIgnoreCase(block)) {
                        return kind;
                    }
                }
                throw new CompileException(position, "Unknown SAVE TAP block type: " + block);
            }
            throw new CompileException(position, "Expected SAVE BIN or SAVE TAP");
        }

        public boolean hasHeader() {
            return headerType >= 0;
        }

        public void checkOperandCount(int count, SourceCodePosition position) {
            if (count < minimumOperands || count > maximumOperands) {
                throw new CompileException(position, "Wrong number of operands for SAVE "
                        + (this == BIN ? "BIN" : "TAP " + name()));
            }
        }
    }

    final SourceCodePosition position;
    final Kind kind;
    final String filename;
    final String tapeName;
    private final int[] operands;

    public SaveRequest(SourceCodePosition position, Kind kind, String filename, String tapeName, int[] operands) {
        this.position = position;
        this.kind = kind;
        this.filename = filename;
        this.tapeName = tapeName;
        this.operands = operands.clone();
    }

    int operand(int index, int defaultValue) {
        return index < operands.length ? operands[index] : defaultValue;
    }
}
