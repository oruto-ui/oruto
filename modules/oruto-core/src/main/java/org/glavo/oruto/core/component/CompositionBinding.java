package org.glavo.oruto.core.component;

import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.OpacityTrack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional visual-only decorators outside a widget's recorded content.
@SuppressWarnings("exports")
@NotNullByDefault
public record CompositionBinding(@Nullable CompositionTrack transformTrack, @Nullable CompositionTrack opacityTrack) {
    /// Rejects tracks assigned to the wrong decorator.
    public CompositionBinding {
        if (transformTrack instanceof OpacityTrack || opacityTrack != null && !(opacityTrack instanceof OpacityTrack)) {
            throw new IllegalArgumentException("Wrong composition track type");
        }
    }
}
