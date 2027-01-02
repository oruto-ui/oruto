package org.glavo.oruto.platform.web.tests;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.web.WebPlatformHost;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.scene.tree.ScrollNode;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.SoftwareCopyRect;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SoftwareRegionPresentCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.platform.web.tests.WebProbe.run;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies safe {@code CopyRect} scroll blits, overlay ghost prevention, and lagging-viewer fallback.
@NotNullByDefault
final class WebCopyRectScrollTest {
    /// Viewport width for scroll blit verification.
    private static final int WIDTH = 400;
    /// Viewport height for scroll blit verification.
    private static final int HEIGHT = 640;

    /// Builds a scrollable list scene with optional sticky header and floating overlay button.
    private static Scene buildListScene(long version, double scrollY, @Nullable Scene listContent, boolean withOverlays) {
        SceneNodeHolder holder = new SceneNodeHolder(listContent);
        var scroll = new ScrollNode(100L, new Rect(0, 0, WIDTH, HEIGHT), 0, scrollY, holder.node);
        if (!withOverlays) {
            return Scene.of(version, new Size(WIDTH, HEIGHT), 1f, Color.WHITE, scroll);
        }
        var headerList = DisplayList.record(c -> {
            c.fillRect(new Rect(0, 0, WIDTH, 40), Brush.solid(Color.srgb8(0x1E, 0x3A, 0x5F, 0xFF)));
            c.fillRect(new Rect(16, 12, 140, 16), Brush.solid(Color.srgb8(0xFF, 0xFF, 0xFF, 0xFF)));
        });
        var fabList = DisplayList.record(c -> {
            c.fillRect(new Rect(WIDTH - 56, HEIGHT - 56, 40, 40), Brush.solid(Color.srgb8(0xE0, 0x4F, 0x3E, 0xFF)));
        });
        var root = new GroupNode(1L, List.of(
                scroll,
                new DisplayListNode(200L, Point.ZERO, headerList),
                new DisplayListNode(201L, Point.ZERO, fabList)
        ));
        return Scene.of(version, new Size(WIDTH, HEIGHT), 1f, Color.WHITE, root);
    }

    /// Reuses the same immutable list content across scroll offsets.
    @NotNullByDefault
    private static final class SceneNodeHolder {
        /// Row stack rendered inside the scroll viewport.
        final org.glavo.oruto.scene.tree.SceneNode node;

        /// Builds or reuses distinct high-entropy rows so any ghost pixel is immediately detectable.
        SceneNodeHolder(@Nullable Scene reuse) {
            if (reuse != null && reuse.root() instanceof GroupNode g
                    && g.children().getFirst() instanceof ScrollNode s) {
                this.node = s.child();
            } else if (reuse != null && reuse.root() instanceof ScrollNode s) {
                this.node = s.child();
            } else {
                var rows = new ArrayList<org.glavo.oruto.scene.tree.SceneNode>();
                for (int i = 0; i < 40; i++) {
                    final int idx = i;
                    var dl = DisplayList.record(c -> {
                        int y = idx * 24;
                        int r = (idx * 53 + 20) & 0xFF;
                        int g = (idx * 97 + 40) & 0xFF;
                        int b = (idx * 149 + 60) & 0xFF;
                        c.fillRect(new Rect(0, y, WIDTH, 22), Brush.solid(Color.srgb8(r, g, b, 0xFF)));
                        for (int k = 0; k < 8; k++) {
                            int bx = 12 + k * 46 + ((idx * 11) % 13);
                            int br = (r + k * 29) & 0xFF;
                            int bg = (g + k * 41) & 0xFF;
                            int bb = (b + k * 17) & 0xFF;
                            c.fillRect(new Rect(bx, y + 5, 20, 12), Brush.solid(Color.srgb8(br, bg, bb, 0xFF)));
                        }
                    });
                    rows.add(new DisplayListNode(1000L + i, Point.ZERO, dl));
                }
                this.node = new GroupNode(500L, rows);
            }
        }
    }

    /// Renders a scene from scratch into an independent reference RGBA8 buffer.
    private static byte[] renderReference(Scene scene) {
        byte[] ref = new byte[WIDTH * HEIGHT * 4];
        var renderer = new CPURenderer(1);
        var target = CPURenderTarget.of(MemorySegment.ofArray(ref), WIDTH, HEIGHT, WIDTH * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, org.glavo.oruto.base.color.ColorSpace.SRGB);
        renderer.render(scene, target, SceneRenderResources.EMPTY, (DamageRegion) null);
        return ref;
    }

    /// Verifies >80% wire reduction on scrolling and exact pixel parity with a full reference render.
    @Test void scrollEmitsCopyRectAndSavesWireBytes() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Scroll", new Size(WIDTH, HEIGHT), true, true))) {
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            Scene s1 = buildListScene(1, 0, null, false);
            Scene s2 = buildListScene(2, 24, s1, false);
            byte[] ref2 = renderReference(s2);

            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    assertTrue(presenter.present(window, s1, (DamageRegion) null));
                    var raw1 = tab.tile();
                    var p1 = RasterTestDecoder.decode(raw1);
                    byte[] canvas = new byte[WIDTH * HEIGHT * 4];
                    RasterTestDecoder.applyToCanvas(canvas, WIDTH, HEIGHT, p1);
                    p1.ack(tab);

                    // Scroll down by 24px with CopyRect enabled.
                    var damage = SceneDamage.computeDamageRegion(s1, s2);
                    assertTrue(presenter.present(window, s2, damage));
                    var rawScroll = tab.tile();
                    var p2 = RasterTestDecoder.decode(rawScroll);
                    assertFalse(p2.copyRects().isEmpty(), "Expected CopyRect on exact integer scroll");
                    assertEquals(new SoftwareCopyRect(0, 24, WIDTH, HEIGHT - 24, 0, 0), p2.copyRects().getFirst());
                    RasterTestDecoder.applyToCanvas(canvas, WIDTH, HEIGHT, p2);
                    assertArrayEquals(ref2, canvas, "Scrolled canvas with CopyRect must match full render");
                    p2.ack(tab);

                    // Compare wire size against non-blit full-viewport update (raw1 was full reset of s1).
                    assertTrue(rawScroll.length * 5 < raw1.length,
                            "Expected >80% wire byte reduction; scroll=" + rawScroll.length + " full=" + raw1.length);
                }
            });
        }
    }

    /// Verifies sticky header and floating overlay produce zero ghost pixels when scrolling up and down.
    @Test void stickyHeaderAndFloatingOverlayHaveZeroGhosts() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Overlays", new Size(WIDTH, HEIGHT), true, true))) {
            var presenter = new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1);
            Scene s1 = buildListScene(1, 0, null, true);
            Scene s2 = buildListScene(2, 24, s1, true);
            Scene s3 = buildListScene(3, 0, s1, true);
            byte[] ref2 = renderReference(s2);
            byte[] ref3 = renderReference(s3);

            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    assertTrue(presenter.present(window, s1, (DamageRegion) null));
                    var p1 = RasterTestDecoder.decode(tab.tile());
                    byte[] canvas = new byte[WIDTH * HEIGHT * 4];
                    RasterTestDecoder.applyToCanvas(canvas, WIDTH, HEIGHT, p1);
                    p1.ack(tab);

                    // Scroll down (content moves UP; FAB at bottom would ghost upward if not repainted).
                    assertTrue(presenter.present(window, s2, SceneDamage.computeDamageRegion(s1, s2)));
                    var p2 = RasterTestDecoder.decode(tab.tile());
                    assertFalse(p2.copyRects().isEmpty(), "Expected CopyRect with overlays");
                    RasterTestDecoder.applyToCanvas(canvas, WIDTH, HEIGHT, p2);
                    assertArrayEquals(ref2, canvas, "Downward scroll with overlays must have zero ghost pixels");
                    p2.ack(tab);

                    // Scroll back up (content moves DOWN; sticky header at top would ghost downward if not repainted).
                    assertTrue(presenter.present(window, s3, SceneDamage.computeDamageRegion(s2, s3)));
                    var p3 = RasterTestDecoder.decode(tab.tile());
                    assertFalse(p3.copyRects().isEmpty(), "Expected CopyRect on reverse scroll with overlays");
                    RasterTestDecoder.applyToCanvas(canvas, WIDTH, HEIGHT, p3);
                    assertArrayEquals(ref3, canvas, "Upward scroll with overlays must have zero ghost pixels");
                    p3.ack(tab);
                }
            });
        }
    }

    /// Verifies a lagging viewer (outstanding != 0) safely degrades to coalesced dirty rects without CopyRect.
    @Test void laggingViewerDegradesWithoutCopyRect() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Lagging", new Size(200, 200), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            try (var f1 = Objects.requireNonNull(frames.acquireFrame(200, 200))) {
                f1.pixels().fill((byte) 0x30);
                f1.present();
            }
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    // Receive baseline frame 1, deliberately DO NOT acknowledge it so outstanding != 0.
                    var p1 = RasterTestDecoder.decode(tab.tile());
                    assertTrue(p1.reset());

                    // Submit a scroll blit while viewer still has frame 1 unacknowledged.
                    var cr = new SoftwareCopyRect(0, 20, 200, 180, 0, 0);
                    var strip = IntDamageRegion.of(new IntRect(0, 180, 200, 20));
                    try (var f2 = Objects.requireNonNull(frames.acquireFrame(200, 200))) {
                        assertTrue(f2.supportsCopyRect());
                        // Simulate shifted pixels (0x30) in top 180 rows and newly exposed strip (0x77) in bottom 20 rows.
                        f2.pixels().asSlice(180L * 200 * 4, 20L * 200 * 4).fill((byte) 0x77);
                        f2.present(strip, List.of(cr));
                    }

                    // Acknowledge frame 1 now so the lagging viewer receives its coalesced catch-up packet.
                    p1.ack(tab);
                    var p2 = RasterTestDecoder.decode(tab.tile());
                    assertTrue(p2.copyRects().isEmpty(), "Lagging viewer must NOT receive CopyRect");
                    assertEquals(new IntRect(0, 0, 200, 200), p2.rects().getFirst().rect());
                    assertEquals(0x30303030, p2.rects().getFirst().pixel(0, 0));
                    assertEquals(0x77777777, p2.rects().getFirst().pixel(0, 180));
                    p2.ack(tab);
                }
            });
        }
    }

    /// Verifies that region-streamed updates invalidate cached {@code writable} storage so a subsequent
    /// {@code CopyRect} frame copies fresh pixels rather than stale buffers.
    @Test void regionToCopyRectHandoffHasNoStaleWritable() {
        try (var host = new WebPlatformHost();
             var window = host.createWindow(new WindowDescriptor("Handoff", new Size(200, 200), true, true))) {
            var frames = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            var regions = Objects.requireNonNull(window.queryCapability(SoftwareRegionPresentCapability.class));
            run(host, () -> {
                try (var tab = new WebProbe(host)) {
                    tab.await("hello");
                    // Frame 1 via SoftwarePresentCapability populates both retained and writable with 0x11.
                    try (var f1 = Objects.requireNonNull(frames.acquireFrame(200, 200))) {
                        f1.pixels().fill((byte) 0x11);
                        f1.present();
                    }
                    var p1 = RasterTestDecoder.decode(tab.tile());
                    byte[] canvas = new byte[200 * 200 * 4];
                    RasterTestDecoder.applyToCanvas(canvas, 200, 200, p1);
                    p1.ack(tab);

                    // Frame 2 via WebRegionStreamer overwrites retained with 0x55 and must invalidate writable.
                    try (var session = Objects.requireNonNull(regions.beginFrame(200, 200))) {
                        var region = Objects.requireNonNull(session.acquireRegion(new IntRect(0, 0, 200, 200)));
                        try (region) {
                            region.pixels().fill((byte) 0x55);
                            region.present();
                        }
                        session.commitFrame(IntDamageRegion.of(new IntRect(0, 0, 200, 200)));
                    }
                    var p2 = RasterTestDecoder.decode(tab.tile());
                    RasterTestDecoder.applyToCanvas(canvas, 200, 200, p2);
                    p2.ack(tab);

                    // Frame 3 via acquireFrame must see 0x55 (not stale 0x11) and emit a safe CopyRect.
                    var cr = new SoftwareCopyRect(0, 20, 200, 180, 0, 0);
                    var strip = IntDamageRegion.of(new IntRect(0, 180, 200, 20));
                    try (var f3 = Objects.requireNonNull(frames.acquireFrame(200, 200))) {
                        assertTrue(f3.supportsCopyRect());
                        assertEquals(0x55555555,
                                f3.pixels().get(java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED, 0L),
                                "acquireFrame must reflect fresh region-streamed pixels");
                        f3.pixels().asSlice(180L * 200 * 4, 20L * 200 * 4).fill((byte) 0x99);
                        f3.present(strip, List.of(cr));
                    }
                    var p3 = RasterTestDecoder.decode(tab.tile());
                    RasterTestDecoder.applyToCanvas(canvas, 200, 200, p3);
                    assertEquals(0x55, canvas[0] & 0xFF, "Shifted top pixels must remain 0x55");
                    assertEquals(0x99, canvas[(180 * 200) * 4] & 0xFF, "Exposed strip must be 0x99");
                    p3.ack(tab);
                }
            });
        }
    }
}
