package org.glavo.oruto.core.control;

import org.glavo.oruto.core.component.CompositionBinding;
import org.glavo.oruto.scene.Canvas;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// One control-local drawing above the base skin, with its own parent-space decorators.
/// Use a stable ID unique within the skin. Only the recorded commands reach the renderer.
@SuppressWarnings("exports")
@NotNullByDefault
public record CompositionSubLayer(long subLayerId, Consumer<Canvas> painter, CompositionBinding binding) {
    /// Requires a drawing and its independent decorators.
    public CompositionSubLayer {
        Objects.requireNonNull(painter);
        Objects.requireNonNull(binding);
    }
}
