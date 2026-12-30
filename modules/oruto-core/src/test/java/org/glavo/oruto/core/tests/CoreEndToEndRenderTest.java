package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ErrorBoundary;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.GlyphOutlineSink;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.GlyphOutlineResolver;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.scene.tree.LayerNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.scene.tree.ScrollNode;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises publication, retained fragments, damage, and CPU image output together.
@NotNullByDefault
final class CoreEndToEndRenderTest {
    /// Connects the deterministic font fixture to the renderer without a system font service.
    static final GlyphOutlineResolver OUTLINES = (id, glyph, size, sink) ->
            TestFonts.face().emitOutline(glyph, size, true, new Outline(sink));

    /// Forwards screen-space contours.
    @NotNullByDefault
    private record Outline(PathSink sink) implements GlyphOutlineSink {
        /// Starts a contour.
        @Override
        public void moveTo(float x, float y) {
            sink.moveTo(x, y);
        }

        /// Adds an edge.
        @Override
        public void lineTo(float x, float y) {
            sink.lineTo(x, y);
        }

        /// Adds a quadratic curve.
        @Override
        public void quadTo(float cx, float cy, float x, float y) {
            sink.quadTo(cx, cy, x, y);
        }

        /// Adds a cubic curve.
        @Override
        public void cubicTo(float a, float b, float c, float d, float x, float y) {
            sink.cubicTo(a, b, c, d, x, y);
        }

        /// Closes a contour.
        @Override
        public void closePath() {
            sink.closePath();
        }
    }

    /// Builds two cards only once. Only the second card observes the counter.
    @NotNullByDefault
    private static final class Cards extends Component {
        /// Number of visible glyphs on the second card.
        private final IntSignal count = Signal.ofInt(1);
        /// Stable card retained in the same location.
        private final Widget stable = card(TextWidget.of("AAA")).repaintBoundary(true);
        /// Binds the mutable content independently of the parent build.
        private final TextWidget label = TextWidget.bind(() -> "A".repeat(count.get()));
        /// Count of component builds.
        private int builds;

        /// Configures a clipped card with a physical hairline.
        private static BoxWidget card(TextWidget text) {
            text.fonts(TestFonts.chain()).style(style -> style.fontSize(20).foreground(Color.WHITE));
            return BoxWidget.create().size(96, 56).borderWidth(BorderWidth.physicalPixels(1)).clipContent(true)
                    .style(style -> style.rounded(8).borderColor(Color.BLACK).paddingInline(8).paddingBlock(8)
                            .bg(Gradient.linearOklab(0, 0, 96, 0, Color.srgb(0, 0, 1), Color.srgb(1, 0, 0)))
                            .shadow(Shadow.outer(0, 4, 6, Color.srgb(0, 0, 0, 0.6f))))
                    .child(text);
        }

        /// Keeps the dynamic region spatially separate from the stable card.
        @Override
        protected Widget build(BuildContext cx) {
            builds++;
            return ColumnWidget.create().children(RowWidget.create().gap(16).children(stable, card(label)));
        }
    }

    /// Allocates a tightly packed, straight alpha surface.
    private static PixelBuffer surface(int width, int height) {
        return PixelBuffer.allocateHeap(width, height, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Shares backing memory with the PNG encoder.
    private static CPURenderTarget target(PixelBuffer pixels) {
        return CPURenderTarget.of(pixels.segment(), pixels.width(), pixels.height(), pixels.strideBytes(),
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Reads an unsigned RGBA component.
    private static int channel(PixelBuffer pixels, int x, int y, int component) {
        return pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + 4L * x + component) & 255;
    }

    /// Requires a completed, version-matched publication.
    private static Scene commit(UIRuntime ui, long time) {
        var snapshot = Objects.requireNonNull(ui.commitFrame(time));
        var scene = Objects.requireNonNull(ui.lastScene());
        assertEquals(snapshot.commitVersion(), scene.commitVersion());
        return scene;
    }

    /// A growing label changes real glyph pixels without invalidating the other card.
    @Test
    void renderCardsAndRepaintOnlyDamage() {
        var renderer = new CPURenderer();
        var resources = new SceneRenderResources(ImageResourceResolver.EMPTY, OUTLINES);
        try (var ui = new UIRuntime(); var prior = surface(280, 100); var fresh = surface(280, 100)) {
            var cards = new Cards();
            ui.configureViewport(new Size(224, 80), 1.25f, Color.TRANSPARENT);
            ui.mount(cards);
            var first = commit(ui, 1);
            assertTrue(first.fontDependencies().contains(new FontResourceId(1)));
            var stable = Objects.requireNonNull(ui.sceneProjector().lastNode(cards.stable));
            var binding = cards.label.mountId();
            renderer.render(first, target(prior), resources);
            var codecs = ImageCodecRegistry.createDefault();
            var png = codecs.encodeToBytes(ImageFormat.PNG, prior, EncodeOptions.defaults());
            try (var decoded = codecs.decode(MemorySegment.ofArray(png))) {
                assertEquals(-1L, prior.segment().mismatch(decoded.segment()));
                assertEquals(255, channel(decoded, 15, 20, 1));
                // The exterior shadow reaches the rounded corner but not the far edge of the surface.
                int corner = channel(decoded, 0, 0, 3);
                assertTrue(corner > 0 && corner < 16);
                assertEquals(0, channel(decoded, 279, 99, 3));
                assertTrue(channel(decoded, 60, 73, 3) > 0);
                assertTrue(channel(decoded, 10, 50, 2) > channel(decoded, 110, 50, 2));
            }

            ui.runEventBatch(cards.count::inc);
            var second = commit(ui, 2);
            assertEquals(1, cards.builds);
            assertEquals(binding, cards.label.mountId());
            assertSame(stable, ui.sceneProjector().lastNode(cards.stable));
            Rect damage = SceneDamage.computeDamage(first, second);
            assertFalse(damage.isEmpty());
            assertTrue(damage.x() >= 112 && damage.maxX() <= 208, damage.toString());
            renderer.render(second, target(fresh), resources);
            assertNotEquals(-1L, prior.segment().mismatch(fresh.segment()));
            renderer.render(second, target(prior), resources, damage);
            assertEquals(-1L, prior.segment().mismatch(fresh.segment()));

            ui.replaceSurface();
            var unchanged = commit(ui, 3);
            assertTrue(SceneDamage.computeDamage(second, unchanged).isEmpty());
            assertSame(stable, ui.sceneProjector().lastNode(cards.stable));
            ui.unmount();
            commit(ui, 4);
            assertNull(ui.sceneProjector().lastNode(cards.stable));
        }
    }

    /// Center crops, letterboxing, stretching and unscaled rendering use distinct source coordinates.
    @Test
    void imageFit() {
        try (var ui = new UIRuntime(); var source = surface(4, 2); var pixels = surface(8, 8)) {
            var id = new ImageResourceId(42);
            var image = ImageWidget.of(id, new Size(4, 2)).sampling(ImageSampling.NEAREST);
            ui.configureViewport(new Size(8, 8), 1, Color.TRANSPARENT);
            ui.mount(image);
            source.segment().fill((byte) 255);
            for (int y = 0; y < 2; y++) {
                source.segment().set(ValueLayout.JAVA_BYTE, source.rowOffset(y) + 4, (byte) 0);
                source.segment().set(ValueLayout.JAVA_BYTE, source.rowOffset(y) + 8, (byte) 0);
            }
            var view = new SceneImageView(source.segment(), 4, 2, source.strideBytes(),
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            var resources = new SceneRenderResources(key -> id.equals(key) ? view : null, GlyphOutlineResolver.EMPTY);
            var renderer = new CPURenderer();
            for (var fit : ImageFit.values()) {
                image.fit(fit);
                var scene = commit(ui, fit.ordinal() + 1L);
                assertTrue(scene.imageDependencies().contains(id));
                renderer.render(scene, target(pixels), resources);
                for (int y = 0; y < 8; y++) {
                    for (int x = 0; x < 8; x++) {
                        boolean inside = switch (fit) {
                            case NONE -> x >= 2 && x < 6 && y >= 3 && y < 5;
                            case CONTAIN -> y >= 2 && y < 6;
                            case COVER, FILL -> true;
                        };
                        boolean white = switch (fit) {
                            case NONE -> x == 2 || x == 5;
                            case CONTAIN, FILL -> x < 2 || x >= 6;
                            case COVER -> false;
                        };
                        assertEquals(inside ? 255 : 0, channel(pixels, x, y, 3), fit.name());
                        assertEquals(inside && white ? 255 : 0, channel(pixels, x, y, 0), fit.name());
                    }
                }
            }
        }
    }

    /// A nonzero viewport origin contributes exactly once, and opacity applies to the clipped content.
    @Test
    void nestedScrollAndClip() {
        var ink = BoxWidget.create().size(16, 16).style(s -> s.bg(Color.WHITE));
        var scroller = ScrollViewWidget.of(ink).scrollTo(4, 2);
        var panel = BoxWidget.create().size(16, 16).clipContent(true).style(s -> s.rounded(5).opacity(0.5f))
                .child(scroller);
        try (var ui = new UIRuntime(); var pixels = surface(40, 32)) {
            ui.configureViewport(new Size(40, 32), 1, Color.TRANSPARENT);
            ui.mount(StackWidget.create().children(StackWidget.offset(panel, 10, 6)));
            var scene = commit(ui, 1);
            assertInstanceOf(LayerNode.class, ui.sceneProjector().lastNode(panel));
            var node = assertInstanceOf(ScrollNode.class, ui.sceneProjector().lastNode(scroller));
            assertEquals(new Rect(10, 6, 16, 16), node.viewport());
            new CPURenderer().render(scene, target(pixels));
            assertEquals(0, channel(pixels, 10, 6, 3));
            assertEquals(128, channel(pixels, 21, 14, 3), 1);
            assertEquals(0, channel(pixels, 22, 14, 3));
            assertEquals(0, channel(pixels, 17, 20, 3));
            scroller.scrollTo(0, 20_000_000.5);
            commit(ui, 2);
            var moved = assertInstanceOf(ScrollNode.class, ui.sceneProjector().lastNode(scroller));
            assertEquals(20_000_000.5, moved.scrollY());
        }
    }

    /// Large content coordinates cancel before converting the fractional device edge to float.
    @Test
    void fractionalScrollAtLargeOffset() {
        try (var ui = new UIRuntime(); var pixels = surface(8, 8)) {
            var ink = BoxWidget.create().size(8, 8).style(s -> s.bg(Color.WHITE));
            var scroll = ScrollViewWidget.of(StackWidget.create().children(StackWidget.offset(ink, 0, 20_000_000)));
            ui.configureViewport(new Size(8, 8), 1, Color.TRANSPARENT);
            ui.mount(scroll.scrollTo(0, 20_000_000));
            var renderer = new CPURenderer();
            renderer.render(commit(ui, 1), target(pixels));
            assertEquals(255, channel(pixels, 4, 7, 3));
            scroll.scrollBy(0, 0.5);
            renderer.render(commit(ui, 2), target(pixels));
            assertEquals(128, channel(pixels, 4, 7, 3), 1);
        }
    }

    /// Uniform translucent coverage detects both overlaps and seams at shared edges.
    @Test
    void snappedCoverage() {
        try (var ui = new UIRuntime(); var pixels = surface(63, 10)) {
            var cells = new Widget[5];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = BoxWidget.create().size(10, 8).style(s -> s.bg(Color.srgb(1, 1, 1, 0.5f)));
            }
            ui.configureViewport(new Size(50, 8), 1.25f, Color.TRANSPARENT);
            ui.mount(RowWidget.create().children(cells));
            new CPURenderer().render(commit(ui, 1), target(pixels));
            for (int x = 0; x < 63; x++) {
                assertEquals(128, channel(pixels, x, 4, 3), 1);
            }
        }
    }

    /// A bad opacity from a live binding fails while constructing the isolated scene layer.
    @Test
    void projectionFailureRecoversInsideTheSameSlot() {
        try (var ui = new UIRuntime(); var pixels = surface(16, 8)) {
            var opacity = Signal.ofFloat(1);
            var failing = BoxWidget.create().style(s -> s.bg(Color.BLACK).opacity(opacity::get));
            var replacement = BoxWidget.create().style(s -> s.bg(Color.WHITE));
            var boundary = new ErrorBoundary(failing, ignored -> replacement).fixedSize(8, 8);
            var stable = BoxWidget.create().size(8, 8).style(s -> s.bg(Color.BLACK)).repaintBoundary(true);
            ui.configureViewport(new Size(16, 8), 1, Color.TRANSPARENT);
            ui.mount(RowWidget.create().children(stable, boundary));
            var first = commit(ui, 1);
            var cached = Objects.requireNonNull(ui.sceneProjector().lastNode(stable));
            opacity.set(-1);
            var second = commit(ui, 2);
            assertFalse(failing.isMounted());
            assertTrue(replacement.isMounted());
            assertSame(cached, ui.sceneProjector().lastNode(stable));
            assertEquals(new Rect(8, 0, 8, 8), SceneDamage.computeDamage(first, second));
            new CPURenderer().render(second, target(pixels));
            assertEquals(0, channel(pixels, 4, 4, 0));
            assertEquals(255, channel(pixels, 12, 4, 0));
        }
    }

    /// Failed publication cannot replace the accepted snapshot or any boundary fragment.
    @Test
    void atomicScenePublication() {
        try (var ui = new UIRuntime()) {
            var box = BoxWidget.create().style(s -> s.bg(Color.WHITE)).repaintBoundary(true);
            ui.configureViewport(new Size(12, 8), 1, Color.TRANSPARENT);
            ui.mount(box);
            var accepted = commit(ui, 1);
            var cached = Objects.requireNonNull(ui.sceneProjector().lastNode(box));
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {
                assertSame(accepted, ui.lastScene());
                throw new IllegalStateException("Publication rejected");
            });
            box.style(s -> s.bg(Color.BLACK));
            assertThrows(IllegalStateException.class, () -> ui.commitFrame(2));
            assertSame(accepted, ui.lastScene());
            assertSame(cached, ui.sceneProjector().lastNode(box));
            ui.setPhaseHook(CommitPhase.ATOMIC_PUBLISH, () -> {});
            var next = commit(ui, 3);
            assertNotSame(accepted, next);
            assertNotSame(cached, ui.sceneProjector().lastNode(box));
        }
    }
}
