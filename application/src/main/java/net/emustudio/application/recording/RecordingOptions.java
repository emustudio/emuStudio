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
package net.emustudio.application.recording;

import net.jcip.annotations.Immutable;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * What a new recording keeps.
 */
@Immutable
public final class RecordingOptions {
    public static final long DEFAULT_COUNT = 1_000;
    public static final long MAX_COUNT = 1_000_000;

    private final Keep keep;
    private final long count;
    private final Path file;
    private final int from;
    private final int to;

    private RecordingOptions(Keep keep, long count, Path file, int from, int to) {
        this.keep = keep;
        this.count = count;
        this.file = file;
        this.from = from;
        this.to = to;
    }

    public static RecordingOptions first(long count) {
        return new RecordingOptions(Keep.FIRST, checkCount(count), null, 0, -1);
    }

    public static RecordingOptions last(long count) {
        return new RecordingOptions(Keep.LAST, checkCount(count), null, 0, -1);
    }

    public static RecordingOptions toFile(Path file) {
        return new RecordingOptions(Keep.ALL_TO_FILE, Long.MAX_VALUE, Objects.requireNonNull(file), 0, -1);
    }

    /**
     * @param from first address
     * @param to   last address
     * @return options which record only instructions at the addresses
     */
    public RecordingOptions withRange(int from, int to) {
        if (from < 0 || to < from) {
            throw new IllegalArgumentException("Invalid range of addresses");
        }
        return new RecordingOptions(keep, count, file, from, to);
    }

    private static long checkCount(long count) {
        if (count < 1 || count > MAX_COUNT) {
            throw new IllegalArgumentException(String.format(
                    Locale.ROOT, "Number of instructions must be from 1 to %,d", MAX_COUNT
            ));
        }
        return count;
    }

    public Keep getKeep() {
        return keep;
    }

    public long getCount() {
        return count;
    }

    public Optional<Path> getFile() {
        return Optional.ofNullable(file);
    }

    public boolean hasRange() {
        return to >= 0;
    }

    public int getFrom() {
        return from;
    }

    /**
     * @return last recorded address; -1 if all addresses are recorded
     */
    public int getTo() {
        return to;
    }

    /**
     * @param header header of the recording
     * @return description for users, for example "last 1,000 instructions at 0x0100–0x01FF"
     */
    public String describe(RecordingHeader header) {
        String what;
        switch (keep) {
            case FIRST:
                what = String.format(Locale.ROOT, "first %,d instructions", count);
                break;
            case LAST:
                what = String.format(Locale.ROOT, "last %,d instructions", count);
                break;
            default:
                what = "all instructions to " + file.getFileName();
        }
        if (hasRange()) {
            what += " at " + header.formatAddress(from) + "–" + header.formatAddress(to);
        }
        return what;
    }

    public enum Keep {
        FIRST, LAST, ALL_TO_FILE
    }
}
