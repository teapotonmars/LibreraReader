package com.foobnix.work;

import java.util.Comparator;
import java.util.PriorityQueue;

/** Newest known folder first, preserving discovery order for equal or missing timestamps. */
final class FolderQueue<T> {
    private static final class Entry<T> {
        final T folder;
        final long modified;
        final long sequence;

        Entry(T folder, long modified, long sequence) {
            this.folder = folder;
            this.modified = modified;
            this.sequence = sequence;
        }
    }

    private final PriorityQueue<Entry<T>> pending = new PriorityQueue<>(
            Comparator.<Entry<T>>comparingLong(entry -> entry.modified).reversed()
                    .thenComparingLong(entry -> entry.sequence));
    private long sequence;

    void add(T folder, Long modified) {
        pending.add(new Entry<>(folder, modified == null || modified == 0 ? Long.MIN_VALUE : modified,
                sequence++));
    }

    boolean isEmpty() { return pending.isEmpty(); }

    T remove() { return pending.remove().folder; }
}
