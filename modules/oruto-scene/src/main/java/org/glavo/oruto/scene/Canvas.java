package org.glavo.oruto.scene;

import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lexically scoped drawing target. Each handle is valid only during its recording callback.
@NotNullByDefault
public interface Canvas {
    /// Applies a local transform for the duration of the callback.
    void withTransform(Affine transform, Consumer<Canvas> body);

    /// Clips the callback to a rectangle.
    void withClip(Rect clip, Consumer<Canvas> body);

    /// Clips the callback to a rounded rectangle.
    void withClip(RoundedRect clip, Consumer<Canvas> body);

    /// Clips the callback to the specified path interior.
    void withClip(Path clip, FillRule fillRule, Consumer<Canvas> body);

    /// Composites the callback as an isolated layer.
    void withLayer(LayerSpec spec, Consumer<Canvas> body);

    /// Applies opacity once to the callback's combined output.
    default void withOpacity(float opacity, Consumer<Canvas> body) {
        withLayer(LayerSpec.opacity(opacity), body);
    }

    /// Fills a rectangle.
    void fillRect(Rect rect, Brush brush);

    /// Fills a rounded rectangle.
    void fillRoundedRect(RoundedRect rect, Brush brush);

    /// Centers a finite, positive-width border on the outline.
    void strokeRoundedRect(RoundedRect rect, float width, Brush brush);

    /// Draws indexed triangles in index order.
    void drawTriangleMesh(TriangleMesh mesh);

    /// Tessellates and draws a 2D {@link MeshGradient} inside {@code destination}.
    default void drawMeshGradient(MeshGradient gradient, Rect destination) {
        java.util.Objects.requireNonNull(gradient, "gradient");
        java.util.Objects.requireNonNull(destination, "destination");
        if (destination.isEmpty() || gradient.opacity() <= 0f) return;
        drawTriangleMesh(gradient.tessellate(destination));
    }

    /// Refracts previously painted content inside a rounded box.
    void drawOpticalGlass(org.glavo.oruto.base.geometry.RoundedRect bounds, OpticalGlassSpec spec);

    /// Draws an inset or outer box shadow.
    void drawShadow(RoundedRect box, Shadow shadow);

    /// Fills a circle as a rounded box.
    default void fillCircle(float cx, float cy, float radius, Brush brush) {
        fillRoundedRect(RoundedRect.of(cx - radius, cy - radius, 2 * radius, 2 * radius, radius), brush);
    }

    /// Strokes a circle as a rounded box.
    default void strokeCircle(float cx, float cy, float radius, float width, Brush brush) {
        strokeRoundedRect(RoundedRect.of(cx - radius, cy - radius, 2 * radius, 2 * radius, radius), width, brush);
    }

    /// Fills the selected path interior.
    void fillPath(Path path, FillRule fillRule, Brush brush);

    /// Strokes a path without expanding its outline.
    void strokePath(Path path, Stroke stroke, Brush brush);

    /// Draws an optional image subregion at unit-range opacity.
    void drawImage(ImageResourceId imageId, Rect destination, @Nullable Rect sourceRect,
                   ImageSampling sampling, float opacity);

    /// Samples the full image with linear interpolation.
    default void drawImage(ImageResourceId imageId, Rect destination) {
        drawImage(imageId, destination, null, ImageSampling.LINEAR, 1);
    }

    /// Draws a 9-patch border-slice image expanding into standard {@link #drawImage} calls.
    default void drawNinePatch(NinePatch patch, Rect destination, ImageSampling sampling, float opacity) {
        NinePatchEmitter.emit(this, patch, destination, sampling, opacity);
    }

    /// Draws a full-opacity 9-patch border-slice image with linear interpolation.
    default void drawNinePatch(NinePatch patch, Rect destination) {
        drawNinePatch(patch, destination, ImageSampling.LINEAR, 1f);
    }

    /// Places a pre-positioned glyph run at the given origin.
    void drawGlyphRun(GlyphRun run, float x, float y, Brush brush);

    /// Places runs sharing a common layout origin in list order.
    default void drawGlyphRuns(List<GlyphRun> runs, float x, float y, Brush brush) {
        for (var run : runs) {
            drawGlyphRun(run, x, y, brush);
        }
    }

    /// Reuses an immutable fragment without copying its commands.
    void drawDisplayList(DisplayList child);

    /// Samples an independently updated surface.
    void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination,
                             ImageSampling sampling, float opacity);
    /// Samples a full-opacity external surface.
    default void drawExternalSurface(ExternalSurfaceId id, long revision, org.glavo.oruto.base.geometry.Rect destination) {
        drawExternalSurface(id, revision, destination, ImageSampling.LINEAR, 1f);
    }
}
