package org.glavo.oruto.core.scene;

import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.scene.PathSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Streams a font outline to a scene path.
@SuppressWarnings("exports")
@NotNullByDefault
public record OutlineAdapter(PathSink sink) implements GlyphOutlineSink {
    /// Starts a contour.
    public void moveTo(float x, float y) { sink.moveTo(x, y); }
    /// Adds a line.
    public void lineTo(float x, float y) { sink.lineTo(x, y); }
    /// Adds a quadratic.
    public void quadTo(float a, float b, float x, float y) { sink.quadTo(a, b, x, y); }
    /// Adds a cubic.
    public void cubicTo(float a, float b, float c, float d, float x, float y) {
        sink.cubicTo(a, b, c, d, x, y);
    }
    /// Finishes a contour.
    public void closePath() { sink.closePath(); }
}
