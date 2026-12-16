/* SPDX-FileCopyrightText: 2006-2026 Peter Jakubčo
   SPDX-License-Identifier: GPL-3.0-or-later */
package net.emustudio.application.emulation.debugger;

import net.emustudio.emulib.application.annotations.MemoryAnnotations;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * User-metadata editor over CPU-visible addresses.
 */
public final class UserAnnotations {
    public static final long OWNER = Long.MIN_VALUE;
    private static final AtomicLong IDS = new AtomicLong();
    private final int addressSpaceSize;
    private final MemoryAnnotations engine;

    public UserAnnotations(int addressSpaceSize, MemoryAnnotations engine) {
        if (addressSpaceSize < 1) throw new IllegalArgumentException("Invalid memory layout");
        this.addressSpaceSize = addressSpaceSize;
        this.engine = Objects.requireNonNull(engine);
    }

    private static Entry withFreshIdentity(Entry entry) {
        return new Entry(IDS.getAndAdd(2), entry.address, entry.end, entry.label, entry.kind);
    }

    private static List<Object> key(Entry entry) {
        return List.of(entry.address, entry.end, entry.kind, entry.label);
    }

    public int addressSpaceSize() {
        return addressSpaceSize;
    }

    public Entry get(int address) {
        Entry result = null;
        for (Entry entry : entries()) if (entry.address == address) result = entry;
        return result;
    }

    /**
     * Adds an independent annotation even when another starts at the same address.
     */
    public Entry add(Entry entry) {
        Entry added = withFreshIdentity(entry);
        edit(List.of(added), false);
        return added;
    }

    /**
     * Updates an existing annotation by identity.
     */
    public void update(Entry entry) {
        if (entry.id < 0) throw new IllegalArgumentException("Unknown annotation");
        edit(List.of(entry), true);
    }

    public void remove(Entry entry) {
        if (entry.id < 0) throw new IllegalArgumentException("Unknown annotation");
        engine.remove(OWNER, entry.id);
    }

    /**
     * Optimistic edit of the user owner; a concurrent engine change retries it.
     */
    private void edit(List<Entry> changes, boolean update) {
        changes.forEach(this::validate);
        long revision;
        List<MemoryAnnotations.Entry> values;
        do {
            revision = engine.revision();
            values = userEntries();
            for (Entry entry : changes) {
                if (!values.removeIf(existing -> existing.entryId == entry.id) && update && engine.revision() == revision)
                    throw new IllegalArgumentException("Unknown annotation");
                values.add(new MemoryAnnotations.Entry(OWNER, entry.id, entry.address, entry.end,
                        entry.kind, entry.label, null));
            }
        } while (!engine.compareAndReplaceOwner(revision, OWNER, values));
    }

    public List<Entry> entries() {
        List<Entry> result = new ArrayList<>();
        for (MemoryAnnotations.Entry entry : userEntries())
            result.add(new Entry(entry.entryId, entry.start, entry.end, entry.text, entry.kind));
        return List.copyOf(result);
    }

    private List<MemoryAnnotations.Entry> userEntries() {
        List<MemoryAnnotations.Entry> result = new ArrayList<>();
        for (MemoryAnnotations.Entry entry : engine.all()) if (entry.ownerId == OWNER) result.add(entry);
        return result;
    }

    /**
     * Appends valid annotations with fresh identities, skipping duplicates. Returns the number of invalid entries.
     */
    public int merge(List<Entry> entries) {
        Set<List<Object>> known = new HashSet<>();
        for (Entry entry : entries()) known.add(key(entry));
        List<Entry> added = new ArrayList<>();
        int skipped = 0;
        for (Entry entry : entries) {
            try {
                validate(entry);
            } catch (RuntimeException invalid) {
                skipped++;
                continue;
            }
            if (known.add(key(entry)))
                added.add(withFreshIdentity(entry));
        }
        edit(added, false);
        return skipped;
    }

    private void validate(Entry entry) {
        if (!entry.kind.equals("CODE") && !entry.kind.equals("DATA"))
            throw new IllegalArgumentException("Invalid annotation kind");
        if (entry.address < 0 || entry.end <= entry.address || entry.end > addressSpaceSize)
            throw new IllegalArgumentException("Invalid annotation range");
    }

    public static final class Entry {
        public final long id;
        public final int address, end;
        public final String label, kind;

        public Entry(int address, String label, String kind) {
            this(-1, address, address + 1, label, kind);
        }

        public Entry(long id, int address, int end, String label, String kind) {
            this.id = id;
            this.address = address;
            this.end = end;
            this.label = Objects.requireNonNull(label);
            this.kind = Objects.requireNonNull(kind);
        }

        @Override
        public String toString() {
            return String.format("%04X %s", address, label);
        }
    }
}
