package org.glavo.oruto.render.cpu.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.render.cpu.tests.RenderFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/// Ensures helper lanes preserve serial output and respect borrowed segment ownership.
@NotNullByDefault
class TileWorkersTest {
    /// Large enough to share work, with partial tiles on both axes.
    private static final int W = 385, H = 267;

    /// Exercises independent layer stacks, vector paths, shadows, text and image sampling.
    @Test
    void sharedAndConfinedTargets() {
        assertThrows(IllegalArgumentException.class, () -> new CPURenderer(0));
        var scene = cards(5);
        var resources = CPURendererSceneTest.resources();
        var reference = MemorySegment.ofArray(new byte[480 * 240 * 4]);
        new CPURenderer(1).render(scene, target(reference, 480, 240), resources);
        var renderer = new CPURenderer(4);
        try (var shared = Arena.ofShared(); var confined = Arena.ofConfined()) {
            for (var data : new MemorySegment[]{shared.allocate(reference.byteSize()),
                    confined.allocate(reference.byteSize()), MemorySegment.ofArray(new byte[480 * 240 * 4])}) {
                var dst = target(data, 480, 240);
                for (int i = 0; i < 4; i++) {
                    data.fill((byte) i);
                    renderer.render(scene, dst, resources);
                    assertEquals(-1, reference.mismatch(data));
                }
                renderer.trimScratchMemory();
            }
        }
    }

    /// Shared filtering rectangles have a single owner even with non-aligned damage.
    @Test
    void sharedFilters() {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, W, H), Gradient.linear(0, 0, W, H, Color.WHITE, Color.BLACK));
            c.withLayer(new LayerSpec(0.7f, BlendMode.SRC_OVER, new Rect(21, 16, 278, 144), 11), v ->
                    v.fillRect(new Rect(78, 32, 56, 105), WHITE));
            c.drawOpticalGlass(RoundedRect.of(102, 84, 231, 137, 5),
                    OpticalGlassSpec.liquid(3, 12, 2, 0.2f, Color.TRANSPARENT));
        });
        var scene = Scene.of(1, new Size(W, H), 1, Color.WHITE, new DisplayListNode(1, Point.ZERO, list));
        var serial = new CPURenderer(1);
        var parallel = new CPURenderer(4);
        int stride = W * 4 + 7;
        byte[] expected = new byte[stride * H], actual = new byte[stride * H];
        var a = CPURenderTarget.of(MemorySegment.ofArray(expected), W, H, stride, ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var b = CPURenderTarget.of(MemorySegment.ofArray(actual), W, H, stride, ScenePixelFormat.BGRA8_UNORM,
                SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        for (var damage : new Rect[]{new Rect(0, 0, W, H), new Rect(66, 3, 290, 202), new Rect(32, 20, 1, 1)}) {
            a.segment().fill((byte) 123);
            b.segment().fill((byte) 123);
            serial.render(scene, a, SceneRenderResources.EMPTY, damage);
            parallel.render(scene, b, SceneRenderResources.EMPTY, damage);
            assertArrayEquals(expected, actual);
        }
    }

    /// A reused staging buffer must preserve nonzero row and column origins and all stride padding.
    @Test
    void stagedSubrectangles() {
        int stride = W * 4 + 11;
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, W, H), Gradient.linearOklab(0, 0, W, H,
                    Color.srgb(0.5f, 0.4f, 0.3f, 0.35f), Color.WHITE));
            c.drawOpticalGlass(RoundedRect.of(210, 142, 111, 86, 10),
                    OpticalGlassSpec.liquid(2, 6, 1, 0.3f, Color.TRANSPARENT));
        });
        var scene = Scene.of(1, new Size(W, H), 1, Color.TRANSPARENT, new DisplayListNode(1, Point.ZERO, list));
        var serial = new CPURenderer(1);
        var parallel = new CPURenderer(4);
        var expected = MemorySegment.ofArray(new byte[stride * H]);
        try (var arena = Arena.ofConfined()) {
            var actual = arena.allocate(expected.byteSize());
            for (var mode : SceneAlphaMode.values()) {
                var a = CPURenderTarget.of(expected, W, H, stride, ScenePixelFormat.BGRA8_UNORM, mode, ColorSpace.SRGB);
                var b = CPURenderTarget.of(actual, W, H, stride, ScenePixelFormat.BGRA8_UNORM, mode, ColorSpace.SRGB);
                for (var rect : new Rect[]{new Rect(0, 0, W, H), new Rect(65, 33, 310, 230),
                        new Rect(1, 37, 310, 213), new Rect(160, 160, 5, 5)}) {
                    expected.fill((byte) 42);
                    actual.fill((byte) 42);
                    serial.render(scene, a, SceneRenderResources.EMPTY, rect);
                    parallel.render(scene, b, SceneRenderResources.EMPTY, rect);
                    assertEquals(-1, expected.mismatch(actual), mode + " " + rect);
                }
            }
        }
    }

    /// A large reduction crosses only a handful of output tiles and may have a confined source or target.
    @Test
    void thumbnailPrefilter() {
        int w = 48, h = 27, sw = 960, sh = 540;
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, w, h), null, ImageSampling.BICUBIC, 1));
        var bytes = new byte[sw * sh * 4];
        new java.util.Random(473).nextBytes(bytes);
        var shared = MemorySegment.ofArray(bytes);
        var serial = new CPURenderer(1);
        var parallel = new CPURenderer(4);
        var expected = MemorySegment.ofArray(new byte[w * h * 4]);
        try (var arena = Arena.ofConfined()) {
            var actual = arena.allocate(expected.byteSize());
            for (var data : new MemorySegment[]{shared, arena.allocate(shared.byteSize()).copyFrom(shared), shared}) {
                var image = new SceneImageView(data, sw, sh, sw * 4, ScenePixelFormat.RGBA8_UNORM,
                        SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
                var resources = new SceneRenderResources(id -> image, GlyphOutlineResolver.EMPTY);
                actual.fill((byte) 0);
                serial.renderDisplayList(list, Color.BLACK, 1, target(expected, w, h), resources);
                parallel.renderDisplayList(list, Color.BLACK, 1, target(actual, w, h), resources);
                assertEquals(-1, expected.mismatch(actual));
            }
        }
    }

    /// Source memory can be confined even when the destination is globally accessible.
    @Test
    void confinedSource() {
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(0, 0, W, H)));
        var owner = Thread.currentThread();
        try (var arena = Arena.ofConfined()) {
            var source = new SceneImageView(arena.allocate(4).fill((byte) 255), 1, 1, 4, ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
            var resources = new SceneRenderResources(id -> {
                assertSame(owner, Thread.currentThread());
                return source;
            }, GlyphOutlineResolver.EMPTY);
            var data = new byte[W * H * 4];
            new CPURenderer(4).renderDisplayList(list, Color.BLACK, 1,
                    target(MemorySegment.ofArray(data), W, H), resources);
            for (byte b : data) assertEquals(255, b & 255);
        }
    }

    /// Reading from the same backing array as the target retains serial processing order.
    @Test
    void aliasing() {
        var list = DisplayList.record(c -> c.drawImage(IMAGE, new Rect(32, 0, W - 32, H),
                new Rect(0, 0, W - 32, H), ImageSampling.LINEAR, 1));
        var initial = new byte[W * H * 4];
        new java.util.Random(9242).nextBytes(initial);
        assertArrayEquals(alias(initial.clone(), list, 1), alias(initial.clone(), list, 8));
    }

    /// Renders a shifted source from the same storage.
    private static byte[] alias(byte[] bytes, DisplayList list, int lanes) {
        var data = MemorySegment.ofArray(bytes);
        var view = new SceneImageView(data, W, H, W * 4, ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB);
        new CPURenderer(lanes).renderDisplayList(list, Color.BLACK, 1, target(data, W, H),
                new SceneRenderResources(id -> view, GlyphOutlineResolver.EMPTY));
        return bytes;
    }
}
