package org.glavo.oruto.core.animation;

import org.jetbrains.annotations.NotNullByDefault;

/// Index-backed handle referencing one float channel in a {@link KeyframeTimeline}.
@NotNullByDefault
public final class FloatTrackKey {
    /// Dense channel index inside {@link KeyframeSample}.
    final int index;

    /// Creates a handle pointing at {@code index}.
    FloatTrackKey(int index) {
        this.index = index;
    }
}
