package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Exclusive writable sRGB frame. Close on the acquiring thread, even if presentation fails.
///
/// {@link #width()} and {@link #height()} report the rendered scene pixel extents matching
/// {@link SoftwarePresentCapability#acquireFrame(int, int)}, while {@link #strideBytes()} and
/// {@link #pixels()} describe the underlying physical scanout buffer of dimensions
/// `(rotation.scanoutWidth(width, height), rotation.scanoutHeight(width, height))`.
@NotNullByDefault
public interface SoftwareFrame extends AutoCloseable {
    /// Writable top-down scanout pixels, valid only while this lease is open.
    MemorySegment pixels();

    /// Rendered scene width in physical pixels.
    int width();

    /// Rendered scene height in physical pixels.
    int height();

    /// Byte distance between successive physical scanout rows.
    int strideBytes();

    /// True for BGRA, false for RGBA.
    boolean bgraOrder();

    /// Packed pixel layout of the underlying scanout buffer.
    default SoftwarePixelLayout pixelLayout() {
        return bgraOrder() ? SoftwarePixelLayout.BGRA8_UNORM : SoftwarePixelLayout.RGBA8_UNORM;
    }

    /// Clockwise rotation applied when writing rendered scene pixels into {@link #pixels()}.
    default SurfaceRotation rotation() {
        return SurfaceRotation.DEGREES_0;
    }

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

    /// Submits exact writes along with a refresh waveform hint for e-paper and low-power panels.
    default void presentExact(@Nullable IntDamageRegion physicalDamage, SoftwareRefreshHint hint) {
        presentExact(physicalDamage);
    }

    /// Whether the acquired buffer retains the exact immediately preceding frame pixels
    /// and accepts in-place scroll blit instructions.
    default boolean supportsCopyRect() { return false; }

    /// Submits a frame with optional preceding in-place copy blits and post-blit dirty damage.
    default void present(@Nullable IntDamageRegion physicalDamage,
                         @Unmodifiable List<SoftwareCopyRect> copyRects) {
        present(physicalDamage);
    }

    /// Submits exact post-blit writes along with a refresh waveform hint and preceding in-place copy blits.
    default void presentExact(@Nullable IntDamageRegion physicalDamage,
                              SoftwareRefreshHint hint,
                              @Unmodifiable List<SoftwareCopyRect> copyRects) {
        presentExact(physicalDamage, hint);
    }

    /// Bytes synchronized between buffers during the most recent submission.
    default long lastSyncedBytes() { return 0L; }

    /// Releases the lease, discarding an unsubmitted frame.
    @Override
    void close();
}
