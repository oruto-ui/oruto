package org.glavo.oruto.core;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable publication metadata, independent of presentation timing.
@NotNullByDefault
public record CommitSnapshot(long commitVersion, long surfaceGeneration, long frameTimeNanos,
                             int dirtyMaskProcessed) {}
