package cloud.oruto.render.cpu.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.base.resource.GlyphRun;
import cloud.oruto.base.resource.ImageResourceId;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.CpuRenderer;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.scene.FillRule;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.Path;
import cloud.oruto.scene.PathSink;
import cloud.oruto.scene.Shadow;
import cloud.oruto.scene.Stroke;
import cloud.oruto.scene.tree.*;
import java.lang.foreign.MemorySegment;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// Small shared fixtures with transparent linear output.
@NotNullByDefault
final class RenderFixtures {
    /// Common solid source.
    static final Brush WHITE = Brush.solid(Color.WHITE);
    /// Logical resource handles.
    static final ImageResourceId IMAGE = new ImageResourceId(1);
    /// Positioned test outline.
    static final FontResourceId FONT = new FontResourceId(2);

    /// No instances.
    private RenderFixtures() {
    }

    /// Creates a tightly packed, borrowed target.
    static CpuRenderTarget target(MemorySegment data, int w, int h) {
        return CpuRenderTarget.of(data, w, h, w*4, CpuPixelFormat.RGBA8_UNORM, CpuAlphaMode.STRAIGHT, ColorSpace.LINEAR_SRGB);
    }

    /// Renders a 96-pixel square.
    static byte[] render(DisplayList list) {
        byte[] data = new byte[96*96*4];
        new CpuRenderer().renderDisplayList(list, Color.TRANSPARENT, 1, target(MemorySegment.ofArray(data), 96, 96),
                RenderResources.EMPTY);
        return data;
    }

    /// Returns an unsigned alpha sample.
    static int alpha(byte[] data, int x, int y) {
        return data[(y*96+x)*4+3]&255;
    }

    /// Minimal rectangular glyph with asymmetric dimensions.
    static boolean glyph(FontResourceId font, int id, float size, PathSink sink) {
        sink.moveTo(0, 0);
        sink.lineTo(3, 0);
        sink.lineTo(3, 7);
        sink.lineTo(0, 7);
        sink.closePath();
        return true;
    }

    /// Exercises both geometry tracks, layers, clipping and external resources.
    static Scene cards(float scale) {
        var wave = Path.builder();
        wave.moveTo(0, 24);
        wave.cubicTo(10, 0, 30, 44, 42, 16);
        wave.lineTo(42, 28);
        wave.lineTo(0, 28);
        wave.closePath();
        var path = wave.build();
        var run = GlyphRun.of(FONT, 9, new int[]{1, 2}, new float[]{0, 6}, new float[]{0, 0}, new Rect(0, 0, 9, 7));
        var box = RoundedRect.of(1, 1, 42, 32, 5);
        var card = DisplayList.record(c -> {
            c.drawShadow(box, Shadow.outer(0, 2, 4, Color.srgb(0, 0, 0, 0.5f)));
            c.fillRoundedRect(box, Gradient.linearOklab(0, 0, 42, 32, Color.srgb(1, 0, 0), Color.srgb(0, 0, 1)));
            c.strokeRoundedRect(box, 1, WHITE);
            c.withClip(box, v -> {
                v.fillPath(path, FillRule.NON_ZERO, Brush.solid(Color.srgb(0, 1, 0, 0.3f)));
                v.strokePath(path, Stroke.width(1).capRound().joinRound().dashed(3, 2, 1), WHITE);
                v.withClip(path, FillRule.NON_ZERO, p -> p.withOpacity(0.8f, l -> l.withOpacity(0.5f, q ->
                        q.drawImage(IMAGE, new Rect(5, 12, 30, 16)))));
                v.drawGlyphRuns(List.of(run), 6, 5, WHITE);
            });
        });
        return Scene.of(1, new Size(96, 48), scale, Color.TRANSPARENT, new GroupNode(1, List.of(
                new DisplayListNode(2, new Point(1, 2), card), new DisplayListNode(3, new Point(48, 2), card))));
    }
}
