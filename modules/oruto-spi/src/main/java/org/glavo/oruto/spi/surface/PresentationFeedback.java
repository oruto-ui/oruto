package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Observed presentation time, refresh period and dropped frames for a surface commit.
@SuppressWarnings("exports")
@NotNullByDefault
public record PresentationFeedback(long surfaceGeneration, long commitVersion, long actualPresentNanos,
                                   long refreshIntervalNanos, long droppedFrameCount) {}
