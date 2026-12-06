/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.plugins.device.ibmxt;

import java.awt.event.KeyEvent;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

final class XtKeyboardScript {
    private static final String SHIFTED = "~!@#$%^&*()_+{}|:\"<>?";
    private static final String UNSHIFTED = "`1234567890-=[]\\;',./";

    private XtKeyboardScript() {
    }

    static byte[] read(Path path) throws IOException {
        String text;
        try {
            text = Files.readString(path, StandardCharsets.US_ASCII);
        } catch (CharacterCodingException error) {
            throw new IOException(path + " must contain ASCII text", error);
        }

        ByteArrayOutputStream codes = new ByteArrayOutputStream();
        for (int i = 0; i < text.length(); i++) {
            int position = i;
            char character = text.charAt(i);
            if (character == '\\') {
                if (++i == text.length()) throw invalid(path, position, "unfinished escape");
                char escape = text.charAt(i);
                if (escape == 'x') {
                    codes.write(readHexByte(text, i + 1, path, position));
                    i += 2;
                    continue;
                }
                character = escapedCharacter(escape, path, position);
            } else if (character == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                i++;
            }
            writeKeystroke(codes, character, path, position);
        }
        return codes.toByteArray();
    }

    private static char escapedCharacter(char escape, Path path, int position) throws IOException {
        switch (escape) {
            case '\\': return '\\';
            case 'b': return '\b';
            case 't': return '\t';
            case 'n': return '\n';
            case 'r': return '\r';
            case 'e': return '\u001b';
            default: throw invalid(path, position, "unknown escape \\" + escape);
        }
    }

    private static int readHexByte(String text, int start, Path path, int position) throws IOException {
        if (start + 1 < text.length()) {
            int high = Character.digit(text.charAt(start), 16);
            int low = Character.digit(text.charAt(start + 1), 16);
            if (high >= 0 && low >= 0) return (high << 4) | low;
        }
        throw invalid(path, position, "expected two hexadecimal digits after \\x");
    }

    private static void writeKeystroke(ByteArrayOutputStream codes, char character, Path path, int position)
            throws IOException {
        int key;
        boolean shift = false;
        switch (character) {
            case '\r':
            case '\n': key = KeyEvent.VK_ENTER; break;
            case '\t': key = KeyEvent.VK_TAB; break;
            case '\b': key = KeyEvent.VK_BACK_SPACE; break;
            case '\u001b': key = KeyEvent.VK_ESCAPE; break;
            default:
                if (character < ' ' || character > '~') throw invalid(path, position, "unsupported ASCII character");
                int shiftedIndex = SHIFTED.indexOf(character);
                shift = shiftedIndex >= 0 || (character >= 'A' && character <= 'Z');
                char base = shiftedIndex >= 0 ? UNSHIFTED.charAt(shiftedIndex) : character;
                key = KeyEvent.getExtendedKeyCodeForChar(base);
        }

        int scan = XtKeyboard.scanCode(key);
        int shiftScan = XtKeyboard.scanCode(KeyEvent.VK_SHIFT);
        if (shift) codes.write(shiftScan);
        codes.write(scan);
        codes.write(scan | 0x80);
        if (shift) codes.write(shiftScan | 0x80);
    }

    private static IOException invalid(Path path, int position, String reason) {
        return new IOException(path + " at character " + (position + 1) + " - " + reason);
    }
}
