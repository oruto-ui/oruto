package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Exclusive writable sRGB frame. Close on the acquiring thread, even if presentation fails.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SoftwareFrame extends AutoCloseable {
    /// Writable top-down four-byte pixels, valid only while this lease is open.
    MemorySegment pixels();

    /// Physical width.
    int width();

    /// Physical height.
    int height();

    /// Byte distance between successive rows.
    int strideBytes();

    /// True for BGRA, false for RGBA.
    boolean bgraOrder();

    /// Surface-local frame identifier.
    long frameId();

    /// Submits the finished pixels once.
    void present();

    /// Submits once, with null for full damage or an empty rectangle for unchanged pixels.
    default void present(@Nullable IntRect physicalDamage) {
        present();
    }

    /// Submits exact physical writes. Null requests a full frame and empty means unchanged.
    default void present(@Nullable IntDamageRegion physicalDamage) {
        present(physicalDamage == null ? null : physicalDamage.bounds());
    }

    /// Submits a frame whose pixels outside the region are unchanged since acquisition.
    /// A backend may skip restoring those pixels. Null requests a full frame, empty means no writes.
    default void presentExact(@Nullable IntDamageRegion physicalDamage) {
        present(physicalDamage);
    }

    /// Bytes synchronized between buffers during the most recent submission.
    default long lastSyncedBytes() { return 0L; }

    /// Releases the lease, discarding an unsubmitted frame.
    @Override
    void close();
}
