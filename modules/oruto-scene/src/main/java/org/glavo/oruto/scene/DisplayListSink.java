package org.glavo.oruto.scene;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;

/// Primitive playback target. Geometric arguments are local to the current transform.
/// All object arguments are immutable and may be retained by the backend.
@SuppressWarnings("exports")
@NotNullByDefault
public interface DisplayListSink {
    /// Concatenates a local transform.
    void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12);

    /// Restores the enclosing transform.
    void popTransform();

    /// Intersects the current clip with a rectangle.
    void pushRectClip(float x, float y, float width, float height);

    /// Intersects with normalized rounded corners.
    void pushRoundedRectClip(float x, float y, float width, float height, float tl, float tr, float br,
            float bl);

    /// Intersects with a filled path.
    void pushPathClip(Path path, FillRule fillRule);

    /// Restores the enclosing clip.
    void popClip();

    /// Begins isolated composition. Missing bounds have zero coordinates.
    void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by,
            float bw, float bh, float backdropBlurRadius);

    /// Composites the current layer.
    void popLayer();

    /// Fills a rectangle.
    void fillRect(float x, float y, float width, float height, Brush brush);

    /// Fills a normalized rounded rectangle.
    void fillRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
            float bl, Brush brush);

    /// Strokes a rounded border centered on the outline.
    void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
            float bl, float strokeWidth, Brush brush);

    /// Draws indexed triangles in index order.
    default void drawTriangleMesh(TriangleMesh mesh) { throw new UnsupportedOperationException(); }

    /// Refracts previously painted content inside a rounded box.
    default void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec) { throw new UnsupportedOperationException(); }

    /// Draws a box shadow.
    void drawShadow(float x, float y, float width, float height, float tl, float tr, float br,
            float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius,
            Color color, boolean inset);

    /// Fills path interiors.
    void fillPath(Path path, FillRule fillRule, Brush brush);

    /// Strokes the path.
    void strokePath(Path path, Stroke stroke, Brush brush);

    /// Draws an image. Missing source coordinates are zero.
    void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
            boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
            ImageSampling sampling, float opacity);

    /// Draws positioned glyphs at a local origin.
    void drawGlyphRun(GlyphRun run, float x, float y, Brush brush);

    /// Whether flattened playback should enter this child in the current drawing state.
    /// Reference playback always delivers the child through [#drawDisplayList(DisplayList)].
    default boolean shouldReplay(DisplayList child) {
        return true;
    }

    /// References an immutable child fragment.
    void drawDisplayList(DisplayList child);

    /// Samples an independently updated surface.
    default void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination,
                             ImageSampling sampling, float opacity) { throw new UnsupportedOperationException(); }
    /// Samples a full-opacity external surface.
    default void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination) {
        drawExternalSurface(id, revision, destination, ImageSampling.LINEAR, 1f);
    }
}
