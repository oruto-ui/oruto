package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Index-backed handle referencing one color channel in a {@link KeyframeTimeline}.
@NotNullByDefault
public final class ColorTrackKey {
    /// Dense channel index inside {@link KeyframeSample}.
    final int index;

    /// Creates a handle pointing at {@code index}.
    ColorTrackKey(int index) {
        this.index = index;
    }
}
