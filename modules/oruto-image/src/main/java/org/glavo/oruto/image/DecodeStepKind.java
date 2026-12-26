package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome of an incremental step.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DecodeStepKind {
    /// Supply a longer prefix before advancing.
    NEED_MORE_DATA,
    /// Metadata is now available.
    HEADER_READY,
    /// A partial image is available.
    PARTIAL_FRAME_READY,
    /// A complete frame is available.
    FRAME_COMPLETE,
    /// No frames remain.
    END_OF_IMAGE
}
