package org.glavo.oruto.base.color;

import org.jetbrains.annotations.NotNullByDefault;

/// Highlight roll-off operator applied when resolving extended-linear colors to a target headroom.
@NotNullByDefault
public enum ToneMappingMode {
    /// Luminance-preserving highlight roll-off that leaves SDR values in [0, 1] bit-for-bit unchanged.
    BT2408,
    /// Narkowicz ACES filmic curve scaled to the active target headroom.
    ACES_FILMIC,
    /// Hard-clamps each channel at the active target headroom.
    CLIP
}
