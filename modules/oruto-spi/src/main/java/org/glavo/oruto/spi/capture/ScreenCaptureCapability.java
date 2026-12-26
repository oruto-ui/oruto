package org.glavo.oruto.spi.capture;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import java.util.concurrent.CompletableFuture;

/// Asynchronous screen snapshots. Denial or cancellation completes with null.
@NotNullByDefault
@SuppressWarnings("exports")
public interface ScreenCaptureCapability {
    /// Captures a monitor by its current topology identifier.
    CompletableFuture<@Nullable CapturedFrame> captureDisplay(long displayId);
    /// Captures a nonempty area in logical desktop coordinates.
    CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect logicalScreenBounds);
}
