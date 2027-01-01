package org.glavo.oruto.core.adorner;

import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-node non-interactive painter anchored to a target widget in the top-level unclipped overlay.
@FunctionalInterface
@NotNullByDefault
public interface PaintAdorner {
    /// Paints adorner graphics using the target's live transformed geometry.
    void paint(Canvas canvas, AdornerGeometry geometry);
}
