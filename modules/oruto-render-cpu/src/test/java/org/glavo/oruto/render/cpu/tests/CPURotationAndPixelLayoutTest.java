package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.glavo.oruto.scene.resource.ScenePixelFormat.*;
import static org.junit.jupiter.api.Assertions.*;

/// Pixel-exact verification of L1 tile rotation, `RGB565_SWAPPED`, and e-paper refresh hints.
@NotNullByDefault
final class CPURotationAndPixelLayoutTest {
    /// Builds an asymmetric multicolored scene crossing multiple 32x32 tile boundaries.
    private static Scene asymmetricScene(int w, int h) {
        var list = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, w / 2f, h / 2f), Brush.solid(Color.srgb(0.95f, 0.15f, 0.10f)));
            c.fillRect(new Rect(w / 2f, 0, w - w / 2f, h / 2f), Brush.solid(Color.srgb(0.10f, 0.85f, 0.25f)));
            c.fillRect(new Rect(0, h / 2f, w / 2f, h - h / 2f), Brush.solid(Color.srgb(0.12f, 0.25f, 0.92f)));
            c.fillRect(new Rect(w / 2f, h / 2f, w - w / 2f, h - h / 2f), Brush.solid(Color.srgb(0.98f, 0.82f, 0.10f)));
            c.fillRect(new Rect(18, 22, 47, 13), Brush.solid(Color.WHITE));
            c.fillRect(new Rect(27, 73, 53, 29),
                    Gradient.linear(27, 73, 80, 102, Color.srgb(1, 0, 1), Color.srgb(0, 1, 1)));
        });
        return Scene.of(1, new Size(w, h), 1f, Color.BLACK, new DisplayListNode(1, Point.ZERO, list));
    }

    /// Naive reference rotation of a packed 0-degree image.
    private static byte[] rotateReference(byte[] src, int w, int h, int bpp, SurfaceRotation rot) {
        int sw = rot.scanoutWidth(w, h);
        int sh = rot.scanoutHeight(w, h);
        byte[] dst = new byte[sw * sh * bpp];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int dx = switch (rot) {
                    case DEGREES_0 -> x;
                    case DEGREES_90 -> h - 1 - y;
                    case DEGREES_180 -> w - 1 - x;
                    case DEGREES_270 -> y;
                };
                int dy = switch (rot) {
                    case DEGREES_0 -> y;
                    case DEGREES_90 -> x;
                    case DEGREES_180 -> h - 1 - y;
                    case DEGREES_270 -> w - 1 - x;
                };
                int s = (y * w + x) * bpp;
                int d = (dy * sw + dx) * bpp;
                System.arraycopy(src, s, dst, d, bpp);
            }
        }
        return dst;
    }

    /// Verifies exact byte-for-byte rotation match across formats, parallelism, and partial damage.
    @Test void fullAndPartialRotationExact() {
        int w = 97;
        int h = 131;
        var scene = asymmetricScene(w, h);
        var formats = new ScenePixelFormat[]{RGBA8_UNORM, BGRA8_UNORM, RGB565, RGB565_SWAPPED, L8_UNORM};
        var damage = DamageRegion.of(List.of(new Rect(11, 19, 43, 37), new Rect(50, 77, 35, 41)));

        for (var format : formats) {
            int bpp = format.bytesPerPixel();
            boolean dither = format == RGB565 || format == RGB565_SWAPPED;
            byte[] base = new byte[w * h * bpp];
            new CPURenderer(1).render(scene, CPURenderTarget.of(MemorySegment.ofArray(base), w, h, w * bpp,
                    format, SceneAlphaMode.OPAQUE, ColorSpace.SRGB, dither, SurfaceRotation.DEGREES_0),
                    SceneRenderResources.EMPTY);

            for (var rot : SurfaceRotation.values()) {
                byte[] expected = rotateReference(base, w, h, bpp, rot);
                int sw = rot.scanoutWidth(w, h);
                int sh = rot.scanoutHeight(w, h);
                int stride = sw * bpp + 9;
                for (int parallelism : new int[]{1, 4}) {
                    var renderer = new CPURenderer(parallelism);
                    try (var arena = Arena.ofShared()) {
                        var full = arena.allocate((long) stride * sh);
                        full.fill((byte) 0x5a);
                        var target = CPURenderTarget.of(full, w, h, stride, format,
                                SceneAlphaMode.OPAQUE, ColorSpace.SRGB, dither, rot);
                        renderer.render(scene, target, SceneRenderResources.EMPTY);
                        for (int y = 0; y < sh; y++) {
                            for (int x = 0; x < sw * bpp; x++) {
                                assertEquals(expected[y * sw * bpp + x], full.get(JAVA_BYTE, (long) y * stride + x),
                                        () -> "Mismatch full " + format + " " + rot + " p=" + parallelism);
                            }
                            for (int x = sw * bpp; x < stride; x++) {
                                assertEquals((byte) 0x5a, full.get(JAVA_BYTE, (long) y * stride + x));
                            }
                        }

                        var partial = arena.allocate((long) stride * sh);
                        partial.fill((byte) 0x33);
                        var partialTarget = CPURenderTarget.of(partial, w, h, stride, format,
                                SceneAlphaMode.OPAQUE, ColorSpace.SRGB, dither, rot);
                        renderer.render(scene, partialTarget, SceneRenderResources.EMPTY, damage);
                        var renderedDamage = renderer.lastRenderedPhysicalDamageRegion();
                        assertNotNull(renderedDamage);
                        var scanoutDamage = rot.toScanoutDamage(renderedDamage, w, h);
                        assertNotNull(scanoutDamage);
                        for (int y = 0; y < sh; y++) {
                            for (int x = 0; x < sw; x++) {
                                boolean inside = false;
                                for (var r : scanoutDamage.rects()) {
                                    if (r.contains(x, y)) {
                                        inside = true;
                                        break;
                                    }
                                }
                                for (int c = 0; c < bpp; c++) {
                                    long off = (long) y * stride + (long) x * bpp + c;
                                    byte want = inside ? expected[y * sw * bpp + x * bpp + c] : (byte) 0x33;
                                    assertEquals(want, partial.get(JAVA_BYTE, off),
                                            () -> "Mismatch partial " + format + " " + rot + " p=" + parallelism);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /// Verifies `RGB565_SWAPPED` is the exact per-pixel byte swap of `RGB565`.
    @Test void rgb565SwappedExactByteOrder() {
        int w = 64;
        int h = 48;
        var scene = asymmetricScene(w, h);
        byte[] le = new byte[w * h * 2];
        byte[] be = new byte[w * h * 2];
        var renderer = new CPURenderer(1);
        renderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(le), w, h, w * 2,
                RGB565, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        renderer.render(scene, CPURenderTarget.of(MemorySegment.ofArray(be), w, h, w * 2,
                RGB565_SWAPPED, SceneAlphaMode.OPAQUE, ColorSpace.SRGB));
        for (int i = 0; i < w * h * 2; i += 2) {
            assertEquals(le[i], be[i + 1]);
            assertEquals(le[i + 1], be[i]);
        }
    }

    /// Verifies `CPUSurfacePresenter` emits `AUTO`, `FAST_PARTIAL`, and `FULL_CLEAN` hints properly.
    @Test void epaperRefreshHints() {
        int w = 128;
        int h = 128;
        var scene = asymmetricScene(w, h);
        var hints = new ArrayList<SoftwareRefreshHint>();
        var surface = new CapturingSurface(SoftwarePixelLayout.L8_UNORM, SurfaceRotation.DEGREES_90, hints);
        var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);

        // Non-e-paper defaults to AUTO.
        assertTrue(presenter.present(surface, scene, (DamageRegion) null));
        assertEquals(SoftwareRefreshHint.AUTO, hints.getLast());

        // E-paper: full frame -> FULL_CLEAN, small frames -> FAST_PARTIAL until threshold.
        presenter.configureDisplayMedium(DisplayMedium.E_PAPER, 3);
        assertTrue(presenter.present(surface, scene, (DamageRegion) null));
        assertEquals(SoftwareRefreshHint.FULL_CLEAN, hints.getLast());

        var tiny = DamageRegion.of(new Rect(4, 4, 8, 8));
        assertTrue(presenter.present(surface, scene, tiny));
        assertEquals(SoftwareRefreshHint.FAST_PARTIAL, hints.getLast());
        assertTrue(presenter.present(surface, scene, tiny));
        assertEquals(SoftwareRefreshHint.FAST_PARTIAL, hints.getLast());
        assertTrue(presenter.present(surface, scene, tiny));
        assertEquals(SoftwareRefreshHint.FAST_PARTIAL, hints.getLast());
        // Fourth partial hits threshold (partialRefreshCount == 3) -> FULL_CLEAN and resets counter.
        assertTrue(presenter.present(surface, scene, tiny));
        assertEquals(SoftwareRefreshHint.FULL_CLEAN, hints.getLast());
        assertTrue(presenter.present(surface, scene, tiny));
        assertEquals(SoftwareRefreshHint.FAST_PARTIAL, hints.getLast());

        // Large damage (>= 60%) triggers FULL_CLEAN.
        assertTrue(presenter.present(surface, scene, DamageRegion.of(new Rect(0, 0, 128, 100))));
        assertEquals(SoftwareRefreshHint.FULL_CLEAN, hints.getLast());
    }

    /// Minimal test surface capturing layout, rotation, and refresh hints.
    @NotNullByDefault
    private static final class CapturingSurface implements Surface, SoftwarePresentCapability {
        /// Exposed layout.
        private final SoftwarePixelLayout layout;
        /// Exposed rotation.
        private final SurfaceRotation rotation;
        /// Recorded hints.
        private final List<SoftwareRefreshHint> hints;
        /// Backing buffer.
        private MemorySegment buffer = MemorySegment.NULL;
        /// Frame counter.
        private long frameId;

        /// Creates a capturing surface.
        CapturingSurface(SoftwarePixelLayout layout, SurfaceRotation rotation, List<SoftwareRefreshHint> hints) {
            this.layout = layout;
            this.rotation = rotation;
            this.hints = hints;
        }

        /// Exposes software presentation only.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return type == SoftwarePresentCapability.class ? type.cast(this) : null;
        }

        /// Allocates a buffer sized for the rotated scanout dimensions.
        @Override public SoftwareFrame acquireFrame(int width, int height) {
            int sw = rotation.scanoutWidth(width, height);
            int sh = rotation.scanoutHeight(width, height);
            int stride = sw * layout.bytesPerPixel();
            long size = (long) stride * sh;
            if (buffer.byteSize() < size) {
                buffer = MemorySegment.ofArray(new byte[(int) size]);
            }
            long id = ++frameId;
            return new SoftwareFrame() {
                @Override public MemorySegment pixels() { return buffer; }
                @Override public int width() { return width; }
                @Override public int height() { return height; }
                @Override public int strideBytes() { return stride; }
                @Override public boolean bgraOrder() { return layout == SoftwarePixelLayout.BGRA8_UNORM; }
                @Override public SoftwarePixelLayout pixelLayout() { return layout; }
                @Override public SurfaceRotation rotation() { return rotation; }
                @Override public long frameId() { return id; }
                @Override public void present() { hints.add(SoftwareRefreshHint.AUTO); }
                @Override public void presentExact(@Nullable IntDamageRegion physicalDamage, SoftwareRefreshHint hint) {
                    hints.add(hint);
                }
                @Override public void close() {}
            };
        }

        @Override public long surfaceId() { return 1L; }
        @Override public long surfaceGeneration() { return 1L; }
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(128, 128), new IntSize(128, 128), 1f, Rect.EMPTY);
        }
        @Override public void requestWakeup() {}
        @Override public void setFramePacing(FramePacingConfig config) {}
        @Override public void close() {}
    }
}
