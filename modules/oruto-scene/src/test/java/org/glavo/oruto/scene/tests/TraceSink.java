package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.*;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Captures raw callback arguments for ordered assertions.
@NotNullByDefault
final class TraceSink implements DisplayListSink {
    /// Ordered events including scope boundaries.
    final List<@Unmodifiable List<?>> events = new ArrayList<>();

    /// Optional child excluded only during flattened playback.
    @Nullable DisplayList excluded;

    /// Rejects the selected child by identity.
    @Override
    public boolean shouldReplay(DisplayList child) {
        return child != excluded;
    }

    /// Concatenates a local transform.
    @Override
    public void pushTransform(float m00, float m01, float m02, float m10, float m11, float m12) {
        events.add(List.of("pushTransform", m00, m01, m02, m10, m11, m12));
    }

    /// Restores the enclosing transform.
    @Override
    public void popTransform() {
        events.add(List.of("popTransform"));
    }

    /// Intersects the current clip with a rectangle.
    @Override
    public void pushRectClip(float x, float y, float width, float height) {
        events.add(List.of("pushRectClip", x, y, width, height));
    }

    /// Intersects with normalized rounded corners.
    @Override
    public void pushRoundedRectClip(float x, float y, float width, float height, float tl, float tr, float br,
                float bl) {
        events.add(List.of("pushRoundedRectClip", x, y, width, height, tl, tr, br, bl));
    }

    /// Intersects with a filled path.
    @Override
    public void pushPathClip(Path path, FillRule fillRule) {
        events.add(List.of("pushPathClip", path, fillRule));
    }

    /// Restores the enclosing clip.
    @Override
    public void popClip() {
        events.add(List.of("popClip"));
    }

    /// Begins isolated composition. Missing bounds have zero coordinates.
    @Override
    public void pushLayer(float opacity, BlendMode blendMode, boolean hasBounds, float bx, float by,
                float bw, float bh, float backdropBlurRadius) {
        events.add(List.of("pushLayer", opacity, blendMode, hasBounds, bx, by, bw, bh, backdropBlurRadius));
    }

    /// Composites the current layer.
    @Override
    public void popLayer() {
        events.add(List.of("popLayer"));
    }

    /// Fills a rectangle.
    @Override
    public void fillRect(float x, float y, float width, float height, Brush brush) {
        events.add(List.of("fillRect", x, y, width, height, brush));
    }

    /// Fills a normalized rounded rectangle.
    @Override
    public void fillRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, Brush brush) {
        events.add(List.of("fillRoundedRect", x, y, width, height, tl, tr, br, bl,
                brush));
    }

    /// Strokes a rounded border centered on the outline.
    @Override
    public void strokeRoundedRect(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float strokeWidth, Brush brush) {
        events.add(List.of("strokeRoundedRect", x, y, width, height, tl, tr, br, bl,
                strokeWidth, brush));
    }

    /// Draws a box shadow.
    @Override
    public void drawShadow(float x, float y, float width, float height, float tl, float tr, float br,
                float bl, float offsetX, float offsetY, float blurRadius, float spreadRadius,
                Color color, boolean inset) {
        events.add(List.of("drawShadow", x, y, width, height, tl, tr, br, bl,
                offsetX, offsetY, blurRadius, spreadRadius, color, inset));
    }

    /// Fills path interiors.
    @Override
    public void fillPath(Path path, FillRule fillRule, Brush brush) {
        events.add(List.of("fillPath", path, fillRule, brush));
    }

    /// Strokes the path.
    @Override
    public void strokePath(Path path, Stroke stroke, Brush brush) {
        events.add(List.of("strokePath", path, stroke, brush));
    }

    /// Draws an image. Missing source coordinates are zero.
    @Override
    public void drawImage(ImageResourceId imageId, float dstX, float dstY, float dstW, float dstH,
                boolean hasSourceRect, float srcX, float srcY, float srcW, float srcH,
                ImageSampling sampling, float opacity) {
        events.add(List.of("drawImage", imageId, dstX, dstY, dstW, dstH, hasSourceRect, srcX, srcY,
                srcW, srcH, sampling, opacity));
    }

    /// Draws positioned glyphs at a local origin.
    @Override
    public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {
        events.add(List.of("drawGlyphRun", run, x, y, brush));
    }

    /// References an immutable child fragment.
    @Override
    public void drawDisplayList(DisplayList child) {
        events.add(List.of("drawDisplayList", child));
    }
}
