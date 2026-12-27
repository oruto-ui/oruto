package org.glavo.oruto.core.component;

import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional visual-only decorators outside a widget's recorded content.
@SuppressWarnings("exports")
@NotNullByDefault
public record CompositionBinding(@Nullable CompositionTrack transformTrack,
                                 @Nullable CompositionTrack opacityTrack,
                                 @Nullable CompositionTrack clipTrack) {
    /// Creates an unclipped binding.
    public CompositionBinding(@Nullable CompositionTrack transformTrack, @Nullable CompositionTrack opacityTrack) {
        this(transformTrack, opacityTrack, null);
    }

    /// Fills unassigned decorators from a lower-priority binding.
    CompositionBinding over(@Nullable CompositionBinding fallback) {
        if (fallback == null) return this;
        return new CompositionBinding(transformTrack == null ? fallback.transformTrack : transformTrack,
                opacityTrack == null ? fallback.opacityTrack : opacityTrack,
                clipTrack == null ? fallback.clipTrack : clipTrack);
    }

    /// Rejects tracks assigned to the wrong decorator.
    public CompositionBinding {
        if (transformTrack != null && !transformTrack.isTransformTrack()
                || opacityTrack != null && !opacityTrack.isOpacityTrack()
                || clipTrack != null && !(clipTrack instanceof MotionClipTrack)) {
            throw new IllegalArgumentException("Wrong composition track type");
        }
    }
}
