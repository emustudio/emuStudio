/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.debugging;

/**
 * An expression cannot be evaluated now, e.g. because of division by zero.
 */
class EvaluationException extends RuntimeException {

    EvaluationException(String message) {
        super(message, null, false, false);
    }
}
