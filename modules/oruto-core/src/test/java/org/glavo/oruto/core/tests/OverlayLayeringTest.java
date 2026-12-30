package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollBarPolicy;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Regression tests for scoped overlay extraction across borders, scrollbars, sibling branches, and modals.
@NotNullByDefault
final class OverlayLayeringTest {
    /// Configurable overlay container exposing live visibility and stacking priority.
    @NotNullByDefault
    private static final class OverlayBox extends ContainerWidget {
        /// Whether this subtree currently elevates as an overlay.
        boolean open;
        /// Non-modal stacking priority relative to sibling overlays.
        final int priority;

        /// Creates an overlay wrapper with the supplied stacking priority.
        OverlayBox(int priority, Widget child) {
            this.priority = priority;
            children(child);
        }

        /// Reports current overlay state.
        @Override public boolean isOverlay() { return open; }

        /// Reports relative priority among non-modal overlays.
        @Override public int overlayPriority() { return priority; }
    }

    /// Places a single child at an explicit offset relative to this container.
    @NotNullByDefault
    private static final class Positioned extends ContainerWidget {
        /// Target horizontal offset.
        private final float x;
        /// Target vertical offset.
        private final float y;

        /// Wraps one child at the requested logical origin.
        Positioned(float x, float y, Widget child) {
            this.x = x;
            this.y = y;
            children(child);
        }

        /// Measures the child loosely and positions it at `(x, y)` within parent bounds.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            var m = cx.layout(child, limits.loosen(), false);
            cx.place(child, x, y);
            var size = limits.constrain(new Size(x + m.width(), y + m.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Renders a mounted runtime into packed RGB (`0xRRGGBB`) at `(x, y)`.
    private static int rgbAt(UIRuntime ui, int x, int y) {
        var scene = Objects.requireNonNull(ui.lastScene());
        int w = (int) scene.viewportSize().width();
        int h = (int) scene.viewportSize().height();
        var bytes = new byte[w * h * 4];
        var target = CPURenderTarget.of(MemorySegment.ofArray(bytes), w, h, w * 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
        new CPURenderer().render(scene, target);
        int offset = (y * w + x) * 4;
        int r = Byte.toUnsignedInt(bytes[offset]);
        int g = Byte.toUnsignedInt(bytes[offset + 1]);
        int b = Byte.toUnsignedInt(bytes[offset + 2]);
        return (r << 16) | (g << 8) | b;
    }

    /// Overlay inside a bordered Box paints and hit-tests above the ancestor border stroke.
    @Test
    void overlayPaintsAboveAncestorBoxBorder() {
        var redPanel = BoxWidget.create().size(60, 50)
                .style(s -> s.bg(Color.srgb(1, 0, 0)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var overlay = new OverlayBox(0, new Positioned(0, 10, redPanel));
        var card = BoxWidget.create().size(80, 40)
                .style(s -> s.bg(Color.WHITE).borderWidth(4).borderColor(Color.srgb(0, 0, 1)))
                .child(overlay);
        var root = StackWidget.create().children(card);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 100), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1);
            // Closed: card bottom border at y=38 is blue.
            assertEquals(0x0000FF, rgbAt(ui, 20, 38));

            overlay.open = true;
            overlay.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(2);
            // Open: red overlay escapes above the card's ForegroundDecoration border at y=38.
            assertEquals(0xFF0000, rgbAt(ui, 20, 38));
            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot()).hitTest(20, 38, PointerKind.MOUSE);
            assertNotNull(hit);
            assertSame(redPanel, hit.widget());
        }
    }

    /// Overlay inside a ScrollView paints and hit-tests above the viewport's OverlayPainter scrollbars.
    @Test
    void overlayInsideScrollViewPaintsAboveScrollbar() {
        var greenOverlay = BoxWidget.create().size(120, 80)
                .style(s -> s.bg(Color.srgb(0, 1, 0)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var overlay = new OverlayBox(0, greenOverlay);
        var content = StackWidget.create().children(BoxWidget.create().size(120, 400).style(s -> s.bg(Color.WHITE)), overlay);
        var scroll = ScrollViewWidget.of(content).scrollBarPolicy(ScrollBarPolicy.ALWAYS).fitWidth(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 100), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(1);
            // Closed: vertical scrollbar near right edge (x=115, y=20) is darker than white.
            int closedPixel = rgbAt(ui, 115, 20);
            assertNotEquals(0xFFFFFF, closedPixel);

            overlay.open = true;
            overlay.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(2);
            // Open: green overlay paints above the scrollbar and receives pointer hits there.
            assertEquals(0x00FF00, rgbAt(ui, 115, 20));
            var hit = Objects.requireNonNull(ui.lastHitTestSnapshot()).hitTest(115, 20, PointerKind.MOUSE);
            assertNotNull(hit);
            assertSame(greenOverlay, hit.widget());
        }
    }

    /// Opening an overlay in an earlier sibling never leaks elevation onto the sibling itself,
    /// while priority overlays beat standard overlays and modal barriers cover both.
    @Test
    void scopedOverlayPrecedenceAndDocumentOrder() {
        var headerBg = BoxWidget.create().size(120, 40).style(s -> s.bg(Color.srgb(0.2f, 0.2f, 0.2f)));
        var tooltip = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.srgb(0, 0, 1)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var tipOverlay = new OverlayBox(1, new Positioned(10, 30, tooltip));
        var header = BoxWidget.create().size(120, 40).child(StackWidget.create().children(headerBg, tipOverlay));

        var bodyBg = BoxWidget.create().size(120, 80).style(s -> s.bg(Color.srgb(1, 0, 0)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var popover = BoxWidget.create().size(60, 40).style(s -> s.bg(Color.srgb(0, 1, 0)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var popOverlay = new OverlayBox(0, new Positioned(10, 0, popover));
        var body = StackWidget.create().children(bodyBg, popOverlay);

        var modalBarrier = BoxWidget.create().size(120, 120)
                .style(s -> s.bg(Color.TRANSPARENT))
                .hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        var modalOverlay = new OverlayBox(0, modalBarrier);

        var column = ColumnWidget.create().children(header, body);
        var root = StackWidget.create().children(column, modalOverlay);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 120), 1f, Color.WHITE);
            ui.mount(root);
            ui.commitFrame(1);

            tipOverlay.open = true;
            popOverlay.open = true;
            tipOverlay.markDirty(DirtyDomain.PAINT);
            popOverlay.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(2);

            // Header tooltip (priority 1) paints above body popover (priority 0) and body background.
            assertEquals(0x0000FF, rgbAt(ui, 30, 50));
            // Header background is NOT elevated over body background outside tooltip bounds (x=90, y=50 is body).
            assertEquals(0xFF0000, rgbAt(ui, 90, 50));

            var snapshot = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(tooltip, Objects.requireNonNull(snapshot.hitTest(30, 50, PointerKind.MOUSE)).widget());
            assertSame(bodyBg, Objects.requireNonNull(snapshot.hitTest(90, 50, PointerKind.MOUSE)).widget());

            // documentEntries preserves header -> body order even though overlays are extracted.
            int docHeader = -1;
            int docBody = -1;
            var docs = snapshot.documentEntries();
            for (int i = 0; i < docs.size(); i++) {
                if (docs.get(i).widget() == header) docHeader = i;
                if (docs.get(i).widget() == body) docBody = i;
            }
            assertTrue(docHeader >= 0 && docBody > docHeader);

            // Modal barrier (rank 3) covers both standard (rank 1) and high-priority (rank 2) overlays.
            modalBarrier.style(s -> s.bg(Color.srgb(0, 0, 0)));
            modalBarrier.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            modalOverlay.open = true;
            modalOverlay.markDirty(DirtyDomain.PAINT);
            ui.commitFrame(3);
            assertEquals(0x000000, rgbAt(ui, 30, 50));
            assertSame(modalBarrier, Objects.requireNonNull(
                    Objects.requireNonNull(ui.lastHitTestSnapshot()).hitTest(30, 50, PointerKind.MOUSE)).widget());
        }
    }

    /// A non-modal Box's sibling overlay does not reorder ahead of an unrelated higher overlay.
    @Test
    void standardOverlayNestedInsideCardDoesNotBlockHigherSibling() {
        var lowPopup = BoxWidget.create().size(60, 60).style(s -> s.bg(Color.srgb(0, 1, 0)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var lowOverlay = new OverlayBox(0, lowPopup);
        var card = BoxWidget.create().size(80, 80)
                .style(s -> s.background(Brush.solid(Color.WHITE)))
                .child(lowOverlay);

        var highTip = BoxWidget.create().size(60, 60).style(s -> s.bg(Color.srgb(0, 0, 1)))
                .hitTestPolicy(HitTestPolicy.OPAQUE);
        var highOverlay = new OverlayBox(1, highTip);

        var root = StackWidget.create().children(card, highOverlay);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 120), 1f, Color.WHITE);
            ui.mount(root);
            lowOverlay.open = true;
            highOverlay.open = true;
            ui.commitFrame(1);
            assertEquals(0x0000FF, rgbAt(ui, 20, 20));
            assertSame(highTip, Objects.requireNonNull(
                    Objects.requireNonNull(ui.lastHitTestSnapshot()).hitTest(20, 20, PointerKind.MOUSE)).widget());
        }
    }
}
