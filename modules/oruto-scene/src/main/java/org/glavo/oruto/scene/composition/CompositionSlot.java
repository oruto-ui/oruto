package org.glavo.oruto.scene.composition;

import org.jetbrains.annotations.NotNullByDefault;
import java.util.concurrent.atomic.AtomicLong;

/// Stable identity of one animated decorator, independent of the node ID.
@SuppressWarnings("exports")
@NotNullByDefault
public record CompositionSlot(long id) {
    /// Last identity allocated in this process.
    private static final AtomicLong NEXT = new AtomicLong();

    /// Zero is reserved for static nodes.
    public CompositionSlot {
        if (id <= 0) throw new IllegalArgumentException("Nonpositive composition slot");
    }

    /// Allocates a new identity for a mount.
    public static CompositionSlot allocate() {
        return new CompositionSlot(NEXT.incrementAndGet());
    }
}
