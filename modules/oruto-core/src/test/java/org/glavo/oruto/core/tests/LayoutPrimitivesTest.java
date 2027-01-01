package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests Slice 182 core layout primitives: Box constraints, FractionallySizedBox,
/// AspectRatio, Spacer, IndexedStack hibernation, and Wrap maxLines overflow.
@NotNullByDefault
class LayoutPrimitivesTest {
    private static void frame(UIRuntime ui, float width, float height, long nanos) {
        ui.configureViewport(new Size(width, height), 1f, Color.TRANSPARENT);
        ui.commitFrame(nanos);
    }

    private static Rect bounds(Widget widget) {
        return Objects.requireNonNull(widget.layoutGeometry()).logicalBounds();
    }

    @NotNullByDefault
    private static final class IntrinsicProbe extends ContainerWidget {
        IntrinsicKind kind = IntrinsicKind.MAX_INLINE;
        float crossExtent = Float.POSITIVE_INFINITY;
        float result;

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            result = cx.intrinsic(child, kind, crossExtent);
            var m = cx.layout(child, limits.loosen(), false);
            cx.place(child, 0f, 0f);
            return LayoutMetrics.of(
                    Math.clamp(m.width(), limits.minWidth(), limits.maxWidth()),
                    Math.clamp(m.height(), limits.minHeight(), limits.maxHeight()));
        }
    }

    @NotNullByDefault
    private static final class TickingLeaf extends Widget {
        final AtomicInteger ticks = new AtomicInteger();
        final float width;
        final float height;

        TickingLeaf(float width, float height) {
            this.width = width;
            this.height = height;
            focusable(true);
        }

        @Override
        protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), new FrameTicker() {
                @Override
                public boolean isActive() {
                    return true;
                }

                @Override
                public void tick(long nowNanos) {
                    ticks.incrementAndGet();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(
                    Math.clamp(width, limits.minWidth(), limits.maxWidth()),
                    Math.clamp(height, limits.minHeight(), limits.maxHeight()));
        }
    }

    @Test
    void boxRangeConstraintsStaticReactiveAndIntrinsic() {
        var minW = Signal.ofFloat(80f);
        var maxW = Signal.ofFloat(120f);
        var spec = Box.create()
                .minWidth(minW)
                .maxWidth(maxW)
                .minHeight(50f)
                .maxHeight(90f)
                .child(Box.create().size(40f, 30f));
        var probe = new IntrinsicProbe();
        var box = (BoxWidget) spec.materialize();
        var child = box.children().getFirst();
        probe.children(box);

        try (var ui = new UIRuntime()) {
            ui.mount(probe);
            frame(ui, 300f, 200f, 1_000_000L);
            // Child 40x30 expands to min 80x50 in loose parent constraints.
            assertEquals(80f, bounds(box).width(), 0.01f);
            assertEquals(50f, bounds(box).height(), 0.01f);
            assertEquals(1, child.measureCount());

            probe.kind = IntrinsicKind.MIN_INLINE;
            maxW.set(100f);
            minW.set(95f);
            frame(ui, 300f, 200f, 2_000_000L);
            assertEquals(95f, bounds(box).width(), 0.01f);
            assertEquals(95f, probe.result, 0.01f);
            assertTrue(child.measureCount() >= 1 && child.measureCount() <= 2);
        }

        // Child larger than maxWidth/maxHeight shrinks cleanly in a single pass.
        try (var ui = new UIRuntime()) {
            var wide = BoxWidget.create().size(250f, 200f);
            var clamped = BoxWidget.create().maxWidth(100f).maxHeight(60f).child(wide);
            ui.mount(FlexWidget.create(FlexDirection.ROW).children(clamped));
            frame(ui, 400f, 300f, 1_000_000L);
            assertEquals(100f, bounds(clamped).width(), 0.01f);
            assertEquals(60f, bounds(clamped).height(), 0.01f);
            assertEquals(1, wide.measureCount());
        }
    }

    @NotNullByDefault
    private static final class UnboundedHost extends ContainerWidget {
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var child = children().getFirst();
            var m = cx.layout(child, BoxConstraints.unbounded(), false);
            cx.place(child, 0f, 0f);
            return LayoutMetrics.of(
                    Math.clamp(m.width(), limits.minWidth(), limits.maxWidth()),
                    Math.clamp(m.height(), limits.minHeight(), limits.maxHeight()));
        }
    }

    @Test
    void fractionallySizedBoxBoundedUnboundedRtlAndIntrinsic() {
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(20f, 10f);
            var frac = FractionallySizedBoxWidget.of(0.5f, 0.25f)
                    .child(child)
                    .alignment(Alignment.CENTER_LEFT);
            ui.mount(frac);
            frame(ui, 200f, 100f, 1_000_000L);
            assertEquals(new Rect(0f, 37.5f, 100f, 25f), bounds(child));

            // Mirror horizontally in RTL.
            ui.updateEnvironment(Environment.empty().with(Environment.TEXT_DIRECTION, TextDirection.RTL));
            frame(ui, 200f, 100f, 2_000_000L);
            assertEquals(new Rect(100f, 37.5f, 100f, 25f), bounds(child));
        }

        // Intrinsic size multiplies child natural extent by 1 / factor.
        try (var ui = new UIRuntime()) {
            var child = BoxWidget.create().size(20f, 10f);
            var frac = FractionallySizedBoxWidget.of(0.5f, 0.25f).child(child);
            var probe = new IntrinsicProbe();
            probe.children(frac);
            ui.mount(probe);
            frame(ui, 200f, 100f, 1_000_000L);
            assertEquals(40f, probe.result, 0.01f);
        }

        // Unbounded parent passes child natural size through.
        try (var ui = new UIRuntime()) {
            var frac = FractionallySizedBox.of(0.5f, 0.5f, Box.create().size(45f, 30f)).materialize();
            var host = new UnboundedHost();
            host.children(frac);
            ui.mount(host);
            frame(ui, 200f, 100f, 1_000_000L);
            var inner = frac.children().getFirst();
            assertEquals(45f, bounds(inner).width(), 0.01f);
            assertEquals(30f, bounds(inner).height(), 0.01f);
        }
    }

    @Test
    void aspectRatioSolverCoversRatiosAndSinglePass() {
        // Tight constraints pass through untouched.
        assertEquals(new Size(100f, 100f),
                AspectRatioWidget.resolveSize(BoxConstraints.tightFor(100f, 100f), 16f / 9f));
        // Width-bounded: 320 / (16/9) = 180.
        assertEquals(new Size(320f, 180f),
                AspectRatioWidget.resolveSize(new BoxConstraints(0f, 320f, 0f, Float.POSITIVE_INFINITY), 16f / 9f));
        // Height-bounded: 100 * (16/9) = 177.78.
        var hb = AspectRatioWidget.resolveSize(new BoxConstraints(0f, Float.POSITIVE_INFINITY, 0f, 100f), 16f / 9f);
        assertEquals(177.78f, hb.width(), 0.05f);
        assertEquals(100f, hb.height(), 0.01f);
        // Both bounded: height limits 16:9 inside 200x90 -> 160x90.
        assertEquals(new Size(160f, 90f),
                AspectRatioWidget.resolveSize(new BoxConstraints(0f, 200f, 0f, 90f), 16f / 9f));
        // 1:1 and 9:16.
        assertEquals(new Size(90f, 90f),
                AspectRatioWidget.resolveSize(new BoxConstraints(0f, 200f, 0f, 90f), 1f));
        var portrait = AspectRatioWidget.resolveSize(new BoxConstraints(0f, 200f, 0f, 160f), 9f / 16f);
        assertEquals(90f, portrait.width(), 0.05f);
        assertEquals(160f, portrait.height(), 0.01f);
        // Min-constrained fallback.
        var minC = AspectRatioWidget.resolveSize(new BoxConstraints(160f, Float.POSITIVE_INFINITY, 0f, Float.POSITIVE_INFINITY), 16f / 9f);
        assertEquals(160f, minC.width(), 0.01f);
        assertEquals(90f, minC.height(), 0.01f);

        try (var ui = new UIRuntime()) {
            var ar = AspectRatio.of(16f / 9f, Box.create()).materialize();
            var child = ar.children().getFirst();
            ui.mount(FlexWidget.create(FlexDirection.COLUMN).children(ar));
            frame(ui, 320f, 400f, 1_000_000L);
            assertEquals(320f, bounds(ar).width(), 0.01f);
            assertEquals(180f, bounds(ar).height(), 0.01f);
            assertEquals(1, child.measureCount());
        }
    }

    @Test
    void spacerDistributesFlexWithoutCrossInflationOrHit() {
        try (var ui = new UIRuntime()) {
            var left = BoxWidget.create().size(20f, 30f);
            var s1 = Spacer.create().materialize();
            var mid = BoxWidget.create().size(20f, 30f);
            var s2 = Spacer.flex(2f).materialize();
            var right = BoxWidget.create().size(20f, 30f);
            var row = FlexWidget.create(FlexDirection.ROW).children(left, s1, mid, s2, right);
            ui.mount(row);
            frame(ui, 360f, 200f, 1_000_000L);
            // Free space = 360 - 60 = 300 -> s1 gets 100, s2 gets 200.
            assertEquals(100f, bounds(s1).width(), 0.01f);
            assertEquals(200f, bounds(s2).width(), 0.01f);
            assertEquals(0f, bounds(s1).height(), 0.01f);
            assertEquals(HitTestPolicy.PASSTHROUGH, s1.hitTestPolicy());
            assertFalse(s1.isFocusable());
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .hitTest(50f, 10f, PointerKind.MOUSE));
        }
    }

    @Test
    void indexedStackKeepsMaxBoundsAndHibernatesInactiveChildren() {
        var index = Signal.ofInt(0);
        var p0 = new TickingLeaf(100f, 40f);
        var p1 = new TickingLeaf(60f, 120f);
        var p2 = new TickingLeaf(80f, 50f);
        var stack = IndexedStackWidget.of(index, List.of(p0, p1, p2));

        try (var ui = new UIRuntime()) {
            ui.mount(FlexWidget.create(FlexDirection.ROW).children(stack));
            frame(ui, 300f, 200f, 1_000_000L);
            assertEquals(100f, bounds(stack).width(), 0.01f);
            assertEquals(120f, bounds(stack).height(), 0.01f);
            assertEquals(1, stack.activeChildren().size());
            assertEquals(1, ui.activeTickers(), () -> "p0.active=" + p0.isSubtreeActive()
                    + " p1.active=" + p1.isSubtreeActive()
                    + " p2.active=" + p2.isSubtreeActive()
                    + " idx=" + stack.activeIndex());
            var mountId0 = p0.mountId();
            var mountId1 = p1.mountId();

            frame(ui, 300f, 200f, 2_000_000L);
            int p0TicksBefore = p0.ticks.get();
            assertTrue(p0TicksBefore >= 1);
            assertEquals(0, p1.ticks.get());

            // Only active child hits; p1 is hibernated.
            assertSame(p0, Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .hitTest(20f, 20f, PointerKind.MOUSE).widget());
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .hitTest(20f, 80f, PointerKind.MOUSE));

            index.set(1);
            frame(ui, 300f, 200f, 16_000_000L);
            // Stack bounds stay identical across switch, mount IDs preserved, p0 hibernated, p1 active.
            assertEquals(100f, bounds(stack).width(), 0.01f);
            assertEquals(120f, bounds(stack).height(), 0.01f);
            assertEquals(mountId0, p0.mountId());
            assertEquals(mountId1, p1.mountId());
            assertEquals(1, ui.activeTickers(), () -> "p0.active=" + p0.isSubtreeActive()
                    + " p1.active=" + p1.isSubtreeActive()
                    + " p2.active=" + p2.isSubtreeActive()
                    + " idx=" + stack.activeIndex());
            // Capture p0 ticks after the switch commit completes (tickers advance before reactive switch drains).
            int p0TicksAfterSwitch = p0.ticks.get();

            frame(ui, 300f, 200f, 32_000_000L);
            assertEquals(p0TicksAfterSwitch, p0.ticks.get());
            assertTrue(p1.ticks.get() >= 1);
            assertSame(p1, Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .hitTest(20f, 80f, PointerKind.MOUSE).widget());
        }
    }

    @Test
    void wrapMaxLinesOverflowUpdatesSignalSinglePassAndHitTest() {
        var items = List.of(
                BoxWidget.create().size(40f, 20f),
                BoxWidget.create().size(40f, 20f),
                BoxWidget.create().size(40f, 20f),
                BoxWidget.create().size(40f, 20f),
                BoxWidget.create().size(40f, 20f),
                BoxWidget.create().size(40f, 20f));
        var wrap = WrapWidget.of(items.toArray(Widget[]::new))
                .mainAxisGap(5f)
                .crossAxisGap(5f)
                .maxLines(2)
                .overflow(count -> Box.create().size(30f, 20f));
        wrap.children().getLast().hitTestPolicy(HitTestPolicy.OPAQUE);

        try (var ui = new UIRuntime()) {
            ui.mount(wrap);
            // Width 90 fits 2 items per line (40 + 5 + 40 = 85).
            // With 2 lines and overflowChip (30px), line 1 fits 2 items; line 2 fits 1 item + chip (40 + 5 + 30 = 75).
            frame(ui, 90f, 200f, 1_000_000L);
            assertEquals(3, wrap.visibleItemCount());
            assertEquals(3, wrap.hiddenCount().get());
            var overflowChip = wrap.activeChildren().getLast();
            assertFalse(items.contains(overflowChip));
            assertFalse(wrap.activeChildren().contains(items.get(3)));
            assertSame(overflowChip, Objects.requireNonNull(ui.lastHitTestSnapshot())
                    .hitTest(bounds(overflowChip).centerX(), bounds(overflowChip).centerY(), PointerKind.MOUSE).widget());
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot()).entry(items.get(3), null));
            for (var item : items) {
                assertTrue(item.measureCount() <= 1, "Child must be measured at most once per layout pass");
            }

            // Widen to 300: all 6 items fit on line 1, overflow disappears.
            frame(ui, 300f, 200f, 2_000_000L);
            assertEquals(6, wrap.visibleItemCount());
            assertEquals(0, wrap.hiddenCount().get());
            assertFalse(wrap.activeChildren().contains(overflowChip));
            assertNull(Objects.requireNonNull(ui.lastHitTestSnapshot()).entry(overflowChip, null));
        }

        // Declarative overflowLabel helper also works cleanly.
        var labelWrap = Wrap.create()
                .spacing(4f)
                .maxLines(1)
                .overflowLabel(n -> "+" + n)
                .children(Box.create().size(50f, 20f), Box.create().size(50f, 20f), Box.create().size(50f, 20f))
                .materialize();
        try (var ui = new UIRuntime()) {
            ui.mount(labelWrap, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
            frame(ui, 90f, 40f, 1_000_000L);
            assertTrue(((WrapWidget) labelWrap).hiddenCount().get() >= 1);
        }
    }
}
