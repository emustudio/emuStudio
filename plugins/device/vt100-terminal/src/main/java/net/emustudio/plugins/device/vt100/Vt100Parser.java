/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.vt100;

import java.util.ArrayList;
import java.util.List;

/**
 * VT100 escape sequence parser after <a href="https://vt100.net/emu/dec_ansi_parser">Paul Williams' DEC parser</a>.
 * Sequences with intermediate bytes or private markers, and all control strings (DCS, OSC, SOS, PM, APC) are
 * consumed without being dispatched.
 */
final class Vt100Parser {
    private static final int MAX_PARAM = 0xFFFF;

    interface Actions {
        void execute(int data);

        void print(int data);

        void escDispatch(int data);

        void csiDispatch(int data, List<Integer> params);
    }

    private enum State {GROUND, ESCAPE, ESCAPE_IGNORE, CSI_PARAM, CSI_IGNORE, CONTROL_STRING}

    private final Actions actions;
    private final List<Integer> params = new ArrayList<>();
    private State state = State.GROUND;
    private int param = -1;

    Vt100Parser(Actions actions) {
        this.actions = actions;
    }

    void cancel() {
        state = State.GROUND;
    }

    void accept(int data) {
        if (data == 0x18 || data == 0x1A || data == 0x99 || data == 0x9A
                || (data >= 0x80 && data <= 0x97 && data != 0x90)) {
            actions.execute(data);
            state = State.GROUND;
        } else if (data == 0x1B) {
            state = State.ESCAPE;
        } else if (data == 0x9B) {
            enterCsi();
        } else if (data == 0x90 || data == 0x98 || data >= 0x9D && data <= 0x9F) {
            state = State.CONTROL_STRING;
        } else if (data == 0x9C) {
            state = State.GROUND;
        } else if (data < 0x20 && state != State.CONTROL_STRING) {
            actions.execute(data);
        } else {
            acceptInState(data);
        }
    }

    private void acceptInState(int data) {
        boolean isFinal = data >= 0x40 && data <= 0x7E;
        switch (state) {
            case GROUND:
                if (data >= 0x20 && data <= 0x7E) {
                    actions.print(data);
                }
                break;
            case ESCAPE:
                if (data == '[') {
                    enterCsi();
                } else if (data == 'P' || data == 'X' || data == ']' || data == '^' || data == '_') {
                    state = State.CONTROL_STRING;
                } else if (data >= 0x20 && data <= 0x2F) {
                    state = State.ESCAPE_IGNORE;
                } else if (data >= 0x30 && data <= 0x7E) {
                    actions.escDispatch(data);
                    state = State.GROUND;
                }
                break;
            case ESCAPE_IGNORE:
                if (data >= 0x30 && data <= 0x7E) {
                    state = State.GROUND;
                }
                break;
            case CSI_PARAM:
                if (data >= '0' && data <= '9') {
                    param = Math.min(Math.max(param, 0) * 10 + data - '0', MAX_PARAM);
                } else if (data == ';') {
                    params.add(Math.max(param, 0));
                    param = -1;
                } else if (isFinal) {
                    if (param >= 0) {
                        params.add(param);
                    }
                    actions.csiDispatch(data, List.copyOf(params));
                    state = State.GROUND;
                } else if (data >= 0x20 && data <= 0x3F) {
                    state = State.CSI_IGNORE;
                }
                break;
            case CSI_IGNORE:
                if (isFinal) {
                    state = State.GROUND;
                }
                break;
            default:
                break;
        }
    }

    private void enterCsi() {
        params.clear();
        param = -1;
        state = State.CSI_PARAM;
    }
}
