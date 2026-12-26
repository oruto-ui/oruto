package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Surface presentation queue with borrowed backbuffers.
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuSwapchain extends CapabilityProvider, AutoCloseable {
    /// Physical width.
    int width();

    /// Physical height.
    int height();

    /// Backbuffer format.
    GpuTextureFormat format();

    /// Recreates backbuffers for new physical dimensions.
    void resize(int width, int height);

    /// Borrows a backbuffer until present, or returns null when unavailable.
    @Nullable GpuTexture acquireNextBackbuffer();

    /// True only when the acquired image preserves the immediately preceding presentation.
    /// Unknown buffer age requires a full repaint.
    default boolean retainsPreviousFrame() {
        return false;
    }

    /// Presents the acquired image with its logical revision.
    PresentationFeedback present(long commitVersion);

    /// Releases this handle.
    @Override
    void close();
}
