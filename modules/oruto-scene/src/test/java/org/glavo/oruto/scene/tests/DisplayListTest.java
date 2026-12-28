package org.glavo.oruto.scene.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.GlyphRun;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.scene.*;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Lexical recording and direct primitive playback.
@NotNullByDefault
class DisplayListTest {
    /// Paint shared across draw calls.
    private static final Brush WHITE = Brush.solid(Color.WHITE);
    /// A positioned test glyph.
    private static final GlyphRun RUN = GlyphRun.of(new FontResourceId(4), 14, new int[]{3},
            new float[]{0}, new float[]{0}, new Rect(0, -7, 8, 9));

    /// Records the card pattern with a shadow, a gradient and clipped vector content.
    @Test
    void card() {
        var box = RoundedRect.of(0, 0, 240, 120, 12);
        var shadow = Shadow.outer(0, 6, 16, Color.srgb(0, 0, 0, 0.18f));
        var gradient = Gradient.linearOklab(0, 0, 240, 120, Color.BLACK, Color.WHITE);
        var wave = Path.builder();
        wave.moveTo(-10, 0);
        wave.cubicTo(60, 300, 120, -100, 300, 100);
        var path = wave.build();
        var stroke = Stroke.width(2).capRound();
        var card = DisplayList.record(canvas -> {
            canvas.drawShadow(box, shadow);
            canvas.fillRoundedRect(box, gradient);
            canvas.withClip(box, c -> {
                c.strokePath(path, stroke, WHITE);
                c.drawGlyphRuns(List.of(RUN), 16, 20, WHITE);
            });
        });
        assertEquals(new Rect(-48, -42, 336, 216), card.bounds());
        assertEquals(Set.of(RUN.fontId()), card.fontDependencies());
        var sink = new TraceSink();
        card.replay(sink);
        assertEquals(List.of(
                List.of("drawShadow", 0f, 0f, 240f, 120f, 12f, 12f, 12f, 12f, 0f, 6f, 16f, 0f, shadow.color(), false),
                List.of("fillRoundedRect", 0f, 0f, 240f, 120f, 12f, 12f, 12f, 12f, gradient),
                List.of("pushRoundedRectClip", 0f, 0f, 240f, 120f, 12f, 12f, 12f, 12f),
                List.of("strokePath", path, stroke, WHITE),
                List.of("drawGlyphRun", RUN, 16f, 20f, WHITE),
                List.of("popClip")), sink.events);
    }

    /// Replaying a child by reference or flattening preserves surrounding scalar cursors.
    @Test
    void fragments() {
        var image = new ImageResourceId(9);
        var box = new Rect(1, 2, 3, 4);
        var child = DisplayList.record(c -> {
            c.drawImage(image, box, new Rect(5, 6, 7, 8), ImageSampling.BICUBIC, 0.5f);
            c.drawGlyphRun(RUN, 2, 10, WHITE);
        });
        var list = DisplayList.record(c -> c.withTransform(Affine.translate(11, 12), t -> {
            t.drawDisplayList(DisplayList.EMPTY);
            t.drawDisplayList(child);
            t.drawImage(image, box);
        }));
        assertEquals(4, list.commandCount());
        assertEquals(Set.of(image), list.imageDependencies());
        assertEquals(Set.of(RUN.fontId()), list.fontDependencies());
        assertThrows(UnsupportedOperationException.class, () -> list.fontDependencies().clear());
        assertEquals(new Rect(12, 14, 9, 10), list.bounds());
        var sink = new TraceSink();
        list.replay(sink);
        var push = List.of("pushTransform", 1f, 0f, 11f, 0f, 1f, 12f);
        var draw = List.of("drawImage", image, 1f, 2f, 3f, 4f, false, 0f, 0f, 0f, 0f, ImageSampling.LINEAR, 1f);
        assertEquals(List.of(push, List.of("drawDisplayList", child), draw, List.of("popTransform")), sink.events);
        assertSame(child, sink.events.get(1).get(1));
        sink.events.clear();
        list.replayFlattened(sink);
        assertEquals(List.of(push,
                List.of("drawImage", image, 1f, 2f, 3f, 4f, true, 5f, 6f, 7f, 8f, ImageSampling.BICUBIC, 0.5f),
                List.of("drawGlyphRun", RUN, 2f, 10f, WHITE), draw, List.of("popTransform")), sink.events);
    }

    /// Rejecting one child retains sibling operands, scopes and reference playback.
    @Test
    void filteredFragments() {
        var box = new Rect(1, 2, 3, 4);
        var first = DisplayList.record(c -> c.fillRect(box, WHITE));
        var second = DisplayList.record(c -> c.drawGlyphRun(RUN, 2, 10, WHITE));
        var parent = DisplayList.record(c -> c.withClip(box, v -> {
            v.drawDisplayList(first);
            v.drawDisplayList(second);
            v.fillRect(box, WHITE);
        }));
        var sink = new TraceSink();
        sink.excluded = first;
        parent.replay(sink);
        assertEquals(List.of("drawDisplayList", first), sink.events.get(1));
        sink.events.clear();
        parent.replayFlattened(sink);
        assertEquals(List.of(List.of("pushRectClip", 1f, 2f, 3f, 4f),
                List.of("drawGlyphRun", RUN, 2f, 10f, WHITE), List.of("fillRect", 1f, 2f, 3f, 4f, WHITE),
                List.of("popClip")), sink.events);
    }

    /// Exceptions restore state and every escaped handle expires.
    @Test
    void scopes() {
        var captured = new AtomicReference<Canvas>();
        var clip = new Rect(1, 2, 3, 4);
        var layer = new LayerSpec(0.25f, BlendMode.SCREEN, clip, 6);
        var list = DisplayList.record(c -> {
            assertThrows(ArithmeticException.class, () -> c.withTransform(Affine.scale(2, 3),
                    t -> t.withClip(clip, v -> v.withLayer(layer, inside -> {
                        captured.set(inside);
                        inside.fillRect(new Rect(0, 0, 100, 100), WHITE);
                        throw new ArithmeticException();
                    }))));
            assertThrows(IllegalStateException.class, () -> captured.get().fillRect(clip, WHITE));
            c.fillRect(new Rect(0, 0, 1, 1), WHITE);
            captured.set(c);
        });
        assertEquals(new Rect(0, 0, 8, 18), list.bounds());
        var sink = new TraceSink();
        list.replay(sink);
        assertEquals(List.of(
                List.of("pushTransform", 2f, 0f, 0f, 0f, 3f, 0f),
                List.of("pushRectClip", 1f, 2f, 3f, 4f),
                List.of("pushLayer", 0.25f, BlendMode.SCREEN, true, 1f, 2f, 3f, 4f, 6f),
                List.of("fillRect", 0f, 0f, 100f, 100f, WHITE),
                List.of("popLayer"), List.of("popClip"), List.of("popTransform"),
                List.of("fillRect", 0f, 0f, 1f, 1f, WHITE)), sink.events);
        assertThrows(IllegalStateException.class, () -> captured.get().drawGlyphRuns(List.of(), 0, 0, WHITE));
        assertThrows(ArithmeticException.class, () -> DisplayList.record(c -> {
            captured.set(c);
            throw new ArithmeticException();
        }));
        assertThrows(IllegalStateException.class, () -> captured.get().withOpacity(-1, ignored -> {}));
    }

    /// Outer handles see the current lexical state and operand streams grow independently.
    @Test
    void sharedStateAndGrowth() {
        var outer = new AtomicReference<Canvas>();
        var list = DisplayList.record(c -> {
            outer.set(c);
            c.withTransform(Affine.translate(5, 6), t -> t.withClip(new Rect(1, 2, 3, 4), v -> {
                for (int i = 0; i < 100; i++) {
                    c.fillRect(new Rect(0, 0, i + 10, i + 20), WHITE);
                }
            }));
        });
        assertEquals(new Rect(6, 8, 3, 4), list.bounds());
        var sink = new TraceSink();
        list.replay(sink);
        assertEquals(104, sink.events.size());
        assertEquals(List.of("fillRect", 0f, 0f, 109f, 119f, WHITE), sink.events.get(101));
        assertThrows(IllegalStateException.class, () -> outer.get().drawDisplayList(DisplayList.EMPTY));
    }

    /// Stroke reach is applied before transformation and path clipping.
    @Test
    void clippedStroke() {
        var path = Path.builder();
        path.moveTo(0, 0);
        path.lineTo(8, 0);
        var line = path.build();
        var clip = Path.builder().addRect(new Rect(1, -8, 10, 16)).build();
        var list = DisplayList.record(c -> c.withClip(clip, FillRule.EVEN_ODD, v ->
                v.withTransform(Affine.scale(2, 1), t -> t.strokePath(line, Stroke.width(2), WHITE))));
        assertEquals(new Rect(1, -4, 10, 8), list.bounds());
        var sink = new TraceSink();
        list.replay(sink);
        assertEquals(List.of("pushPathClip", clip, FillRule.EVEN_ODD), sink.events.getFirst());
        assertThrows(IllegalArgumentException.class, () -> DisplayList.record(c -> c.strokeCircle(0, 0, 1, 0, WHITE)));
        assertThrows(IllegalArgumentException.class, () -> DisplayList.record(c ->
                c.drawImage(new ImageResourceId(1), Rect.EMPTY, null, ImageSampling.LINEAR, Float.NaN)));
    }

    /// Optional operands have fixed slots and nesting has an explicit limit.
    @Test
    void circlesAndDepth() {
        var path = Path.builder().addCircle(2, 3, 1).build();
        var list = DisplayList.record(c -> c.withOpacity(0.5f, layer -> {
            layer.strokeCircle(3, 4, 2, 1, WHITE);
            layer.fillCircle(3, 4, 2, WHITE);
            layer.fillPath(path, FillRule.NON_ZERO, WHITE);
        }));
        var sink = new TraceSink();
        list.replay(sink);
        assertEquals(List.of("pushLayer", 0.5f, BlendMode.SRC_OVER, false, 0f, 0f, 0f, 0f, 0f), sink.events.get(0));
        assertEquals(List.of("strokeRoundedRect", 1f, 2f, 4f, 4f, 2f, 2f, 2f, 2f, 1f, WHITE), sink.events.get(1));
        assertEquals(List.of("fillPath", path, FillRule.NON_ZERO, WHITE), sink.events.get(3));
        for (int i = 0; i < 129; i++) {
            var child = list;
            list = DisplayList.record(c -> c.drawDisplayList(child));
        }
        var deep = list;
        assertThrows(IllegalStateException.class, () -> deep.replayFlattened(sink));
    }

    /// Tracks wide-gamut and HDR color flags and peak luminance across brushes, shadows, and nested lists.
    @Test
    void colorFlagsAndPeakLuminance() {
        var sdr = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 10, 10), Brush.solid(Color.srgb(0.2f, 0.5f, 0.8f))));
        assertEquals(SceneColorFlags.NONE, sdr.colorFlags());
        assertEquals(1.0f, sdr.peakLuminance());

        var p3 = DisplayList.record(c -> c.fillRect(new Rect(0, 0, 10, 10),
                Brush.solid(Color.of(org.glavo.oruto.base.color.ColorSpace.DISPLAY_P3, 1f, 0f, 0f, 1f))));
        assertEquals(SceneColorFlags.WIDE_GAMUT, p3.colorFlags());
        assertEquals(1.0f, p3.peakLuminance());

        var hdr = DisplayList.record(c -> {
            c.drawDisplayList(p3);
            c.fillRect(new Rect(0, 0, 10, 10),
                    Brush.solid(Color.of(org.glavo.oruto.base.color.ColorSpace.EXTENDED_LINEAR_SRGB, 3.2f, 1.0f, 1.0f, 1f)));
        });
        assertEquals(SceneColorFlags.WIDE_GAMUT | SceneColorFlags.HDR, hdr.colorFlags());
        assertEquals(3.2f, hdr.peakLuminance(), 1e-5f);
    }
}
