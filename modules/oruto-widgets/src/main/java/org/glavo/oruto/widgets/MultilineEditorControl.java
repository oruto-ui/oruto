package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Theme-neutral contract allowing design-system skins to style multiline editors without depending on
/// {@code oruto-widgets-editor}.
@NotNullByDefault
public interface MultilineEditorControl {
    /// Whether the editor renders without its own chrome border and background.
    boolean isChromeless();

    /// Delegates editor layout and IME anchoring to the editor implementation.
    LayoutMetrics measureEditorContent(LayoutContext cx, BoxConstraints limits);

    /// Paints editor content with optional theme overrides for the live caret and placeholder text.
    void paintEditorContent(Canvas canvas, Rect box, float scale,
                            @Nullable Color caretColor, @Nullable Color placeholderColor);
}
