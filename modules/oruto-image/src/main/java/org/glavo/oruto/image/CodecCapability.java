package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional decoding features.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CodecCapability {
    /// Supports decoding before end of input.
    INCREMENTAL_DECODE,
    /// Produces successive refinements.
    PROGRESSIVE_PASSES,
    /// Decodes a source rectangle.
    REGION_DECODE,
    /// Reduces resolution during decoding.
    SUBSAMPLING,
    /// Reads timed frames.
    ANIMATED,
    /// Reads independently selectable images.
    MULTI_IMAGE,
    /// Exposes secondary payloads.
    AUXILIARY_ITEMS
}
