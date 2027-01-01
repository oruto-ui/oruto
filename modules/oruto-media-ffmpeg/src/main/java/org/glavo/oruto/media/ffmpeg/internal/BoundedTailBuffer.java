package org.glavo.oruto.media.ffmpeg.internal;

import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNullByDefault;

/// Fixed-capacity ring buffer capturing the trailing diagnostic bytes emitted by a subprocess.
@NotNullByDefault
public final class BoundedTailBuffer {
    /// Default diagnostic tail limit (32 KiB).
    public static final int DEFAULT_CAPACITY = 32 * 1024;

    /// Circular byte storage.
    private final byte[] ring;
    /// Write cursor wrapping modulo {@code ring.length}.
    private int writePos;
    /// Number of valid bytes stored (`<= ring.length`).
    private int size;

    /// Allocates a ring buffer holding at most {@code capacity} trailing bytes.
    public BoundedTailBuffer(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be >= 1");
        this.ring = new byte[capacity];
    }

    /// Appends {@code len} bytes from {@code buffer} starting at {@code off}, overwriting the oldest bytes on wrap.
    public synchronized void append(byte[] buffer, int off, int len) {
        if (len <= 0) return;
        int cap = ring.length;
        int start = off;
        int remaining = len;
        if (remaining >= cap) {
            start += remaining - cap;
            remaining = cap;
            System.arraycopy(buffer, start, ring, 0, cap);
            writePos = 0;
            size = cap;
            return;
        }
        int first = Math.min(remaining, cap - writePos);
        System.arraycopy(buffer, start, ring, writePos, first);
        int second = remaining - first;
        if (second > 0) {
            System.arraycopy(buffer, start + first, ring, 0, second);
        }
        writePos = (writePos + remaining) % cap;
        size = Math.min(cap, size + remaining);
    }

    /// Decodes the retained trailing bytes as UTF-8.
    public synchronized String asString() {
        if (size == 0) return "";
        byte[] ordered = new byte[size];
        int cap = ring.length;
        int start = (writePos - size + cap) % cap;
        int first = Math.min(size, cap - start);
        System.arraycopy(ring, start, ordered, 0, first);
        int second = size - first;
        if (second > 0) {
            System.arraycopy(ring, 0, ordered, first, second);
        }
        return new String(ordered, StandardCharsets.UTF_8);
    }
}
