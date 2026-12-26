package org.glavo.oruto.spi.surface;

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

    /// Releases the lease, discarding an unsubmitted frame.
    @Override
    void close();
}
