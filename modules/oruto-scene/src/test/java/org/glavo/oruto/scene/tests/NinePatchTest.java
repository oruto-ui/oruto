package org.glavo.oruto.scene.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.LayerSpec;
import org.glavo.oruto.scene.NinePatch;
import org.glavo.oruto.scene.NinePatchRepeatMode;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.scene.TriangleMesh;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link NinePatch} validation and exact `Canvas.drawImage` emission geometry.
@NotNullByDefault
final class NinePatchTest {
    /// Captures emitted `drawImage` calls in exact order.
    @NotNullByDefault
    private record DrawCall(ImageResourceId id, Rect dst, @Nullable Rect src, ImageSampling sampling, float opacity) {}

    /// Minimal recording canvas collecting only `drawImage` invocations.
    @NotNullByDefault
    private static final class RecordingCanvas implements Canvas {
        /// Recorded image draws.
        final List<DrawCall> draws = new ArrayList<>();

        @Override public void drawImage(ImageResourceId imageId, Rect destination, @Nullable Rect sourceRect,
                                        ImageSampling sampling, float opacity) {
            draws.add(new DrawCall(imageId, destination, sourceRect, sampling, opacity));
        }

        @Override public void withTransform(org.glavo.oruto.base.geometry.Affine transform, Consumer<Canvas> body) {}
        @Override public void withClip(Rect clip, Consumer<Canvas> body) {}
        @Override public void withClip(RoundedRect clip, Consumer<Canvas> body) {}
        @Override public void withClip(Path clip, FillRule fillRule, Consumer<Canvas> body) {}
        @Override public void withLayer(LayerSpec spec, Consumer<Canvas> body) {}
        @Override public void fillRect(Rect rect, Brush brush) {}
        @Override public void fillRoundedRect(RoundedRect rect, Brush brush) {}
        @Override public void strokeRoundedRect(RoundedRect rect, float width, Brush brush) {}
        @Override public void drawTriangleMesh(TriangleMesh mesh) {}
        @Override public void drawOpticalGlass(RoundedRect bounds, OpticalGlassSpec spec) {}
        @Override public void drawShadow(RoundedRect box, Shadow shadow) {}
        @Override public void fillPath(Path path, FillRule fillRule, Brush brush) {}
        @Override public void strokePath(Path path, Stroke stroke, Brush brush) {}
        @Override public void drawGlyphRun(GlyphRun run, float x, float y, Brush brush) {}
        @Override public void drawDisplayList(DisplayList child) {}
        @Override public void drawExternalSurface(ExternalSurfaceId id, long revision, Rect destination,
                                                  ImageSampling sampling, float opacity) {}
    }

    /// Rejects invalid source rects, negative insets, overlapping insets, and non-positive scale.
    @Test void validation() {
        var id = new ImageResourceId(1);
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(0, 10), 1));
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(10, 10), -1));
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(10, 10), 6, 0, 5, 0));
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(10, 10), 0, 6, 0, 5));
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(10, 10), 2).withSliceScale(0f));
        assertThrows(IllegalArgumentException.class, () -> NinePatch.of(id, new Size(10, 10), 2).withSliceScale(Float.NaN));
    }

    /// Standard 9-slice, 3-patch horizontal pill, hollow 8-patch, and `@2x` slice scale.
    @Test void stretchEmissionAndSkipping() {
        var id = new ImageResourceId(7);
        var patch = NinePatch.of(id, new Size(30, 30), 10);

        var rec = new RecordingCanvas();
        rec.drawNinePatch(patch, new Rect(5, 6, 100, 80));
        assertEquals(9, rec.draws.size());
        // Corners remain crisp 10x10.
        assertEquals(new Rect(5, 6, 10, 10), rec.draws.getFirst().dst());
        assertEquals(new Rect(0, 0, 10, 10), rec.draws.getFirst().src());
        assertEquals(new Rect(95, 76, 10, 10), rec.draws.getLast().dst());
        assertEquals(new Rect(20, 20, 10, 10), rec.draws.getLast().src());
        // Center stretches cleanly.
        assertEquals(new Rect(15, 16, 80, 60), rec.draws.get(4).dst());

        // Hollow 8-patch skips center draw.
        rec.draws.clear();
        rec.drawNinePatch(patch.withDrawCenter(false), new Rect(0, 0, 50, 50));
        assertEquals(8, rec.draws.size());

        // Horizontal 3-patch pill skips zero-height top/bottom bands.
        rec.draws.clear();
        rec.drawNinePatch(NinePatch.of(id, new Size(30, 12), 10, 0, 10, 0), new Rect(0, 0, 80, 12));
        assertEquals(3, rec.draws.size());

        // @2x HiDPI slice scale halves destination corners while preserving full source crops.
        rec.draws.clear();
        var at2x = NinePatch.of(id, new Size(40, 40), 12).withSliceScale(0.5f);
        assertEquals(new Size(20, 20), at2x.intrinsicLogicalSize());
        rec.drawNinePatch(at2x, new Rect(0, 0, 50, 30));
        assertEquals(new Rect(0, 0, 6, 6), rec.draws.getFirst().dst());
        assertEquals(new Rect(0, 0, 12, 12), rec.draws.getFirst().src());
    }

    /// Proportional clamping prevents overlap when destination is smaller than border sum.
    @Test void proportionalClamping() {
        var id = new ImageResourceId(3);
        var patch = NinePatch.of(id, new Size(40, 40), 15, 10, 5, 10);
        var rec = new RecordingCanvas();
        rec.drawNinePatch(patch, new Rect(10, 20, 10, 10));
        // Horizontal sum is 20 -> scaled by 0.5 -> dstL = 7.5, dstR = 2.5, center width = 0.
        // Vertical sum is 20 -> scaled by 0.5 -> dstT = 5, dstB = 5, center height = 0.
        assertEquals(4, rec.draws.size());
        assertEquals(new Rect(10, 20, 7.5f, 5), rec.draws.get(0).dst());
        assertEquals(new Rect(17.5f, 20, 2.5f, 5), rec.draws.get(1).dst());
        assertEquals(new Rect(10, 25, 7.5f, 5), rec.draws.get(2).dst());
        assertEquals(new Rect(17.5f, 25, 2.5f, 5), rec.draws.get(3).dst());
    }

    /// Tiling repeats bands with exact cropped trailing tiles and falls back when exceeding MAX_TILE_DRAWS.
    @Test void tilingAndFallbackGuard() {
        var id = new ImageResourceId(5);
        var patch = NinePatch.of(id, new Size(12, 12), 2)
                .withRepeat(NinePatchRepeatMode.TILE, NinePatchRepeatMode.TILE);
        var rec = new RecordingCanvas();
        // Destination center is 20x12 with 8x8 tiles -> 3 cols (8, 8, 4) x 2 rows (8, 4).
        rec.drawNinePatch(patch, new Rect(0, 0, 24, 16));
        var centerDraws = rec.draws.stream()
                .filter(d -> d.dst().x() >= 2f && d.dst().y() >= 2f && d.dst().maxX() <= 22f && d.dst().maxY() <= 14f)
                .toList();
        assertEquals(6, centerDraws.size());
        // Last tile is cropped proportionally to half width and half height.
        var lastCenter = centerDraws.getLast();
        assertEquals(new Rect(18, 10, 4, 4), lastCenter.dst());
        assertEquals(new Rect(2, 2, 4, 4), lastCenter.src());

        // Pathological tiny tile over huge destination falls back to stretch instead of exploding commands.
        rec.draws.clear();
        var huge = NinePatch.of(id, new Size(4, 4), 1)
                .withRepeat(NinePatchRepeatMode.TILE, NinePatchRepeatMode.TILE);
        rec.drawNinePatch(huge, new Rect(0, 0, 400, 400));
        var hugeCenter = rec.draws.stream()
                .filter(d -> d.src() != null && d.src().equals(new Rect(1, 1, 2, 2)))
                .toList();
        assertEquals(1, hugeCenter.size());
        assertEquals(new Rect(1, 1, 398, 398), hugeCenter.getFirst().dst());
    }
}
