package org.glavo.oruto.spi.capture;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;

/// Top-down, straight-alpha sRGB pixels. Borrowed memory expires on close.
@NotNullByDefault
public interface CapturedFrame extends AutoCloseable {
    /// Borrowed pixel storage.
    MemorySegment pixels();
    /// Physical width.
    int width();
    /// Physical height.
    int height();
    /// Row pitch in bytes.
    int strideBytes();
    /// True for BGRA8, false for RGBA8.
    boolean bgraOrder();
    /// Physical pixels per logical unit.
    float scaleFactor();
    /// Releases storage.
    @Override void close();

    /// Allocates tightly packed storage transferable between threads.
    static CapturedFrame allocate(int width, int height, boolean bgraOrder, float scaleFactor) {
        if (width < 1 || height < 1 || !Float.isFinite(scaleFactor) || scaleFactor <= 0)
            throw new IllegalArgumentException("Invalid capture dimensions");
        int stride = Math.multiplyExact(width, 4);
        var arena = Arena.ofShared();
        try {
            return new Snapshot(arena, arena.allocate((long)stride*height, 4), width, height, stride, bgraOrder, scaleFactor);
        } catch (Throwable failure) {
            arena.close();
            throw failure;
        }
    }
}

/// Shared arena owned by a single capture.
@NotNullByDefault
record Snapshot(Arena arena, MemorySegment pixels, int width, int height, int strideBytes,
                boolean bgraOrder, float scaleFactor) implements CapturedFrame {
    /// Allows repeated closure.
    @Override public synchronized void close() {
        if (arena.scope().isAlive()) arena.close();
    }
}
