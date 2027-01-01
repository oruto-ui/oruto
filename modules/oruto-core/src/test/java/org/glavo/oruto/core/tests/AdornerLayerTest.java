package org.glavo.oruto.core.tests;

import java.lang.foreign.ValueLayout;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.adorner.AdornerGeometry;
import org.glavo.oruto.core.adorner.AdornerHostWidget;
import org.glavo.oruto.core.adorner.AdornerVisibility;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.RotatedBoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.ViewboxStretch;
import org.glavo.oruto.core.widgets.ViewboxWidget;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@code HitTestSnapshot.visualTransform(...)}, transform-aware top-level focus rings,
/// zero-node {@code PaintAdorner}, and interactive {@link AdornerHostWidget}.
@NotNullByDefault
final class AdornerLayerTest {
    /// Sample scoped environment key verifying inheritance into interactive adorners.
    private static final EnvironmentKey<String> BADGE_THEME = EnvironmentKey.of(() -> "default");

    /// Reads an unsigned RGBA component from a straight-alpha buffer.
    private static int channel(PixelBuffer pixels, int x, int y, int component) {
        return pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + 4L * x + component) & 255;
    }

    /// Renders the latest scene into a freshly allocated buffer.
    private static PixelBuffer render(HeadlessTestPlatform host, int width, int height) {
        var buffer = PixelBuffer.allocateHeap(width, height, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        var scene = Objects.requireNonNull(host.runtime().lastScene());
        new CPURenderer().render(scene, CPURenderTarget.of(buffer.segment(), width, height,
                buffer.strideBytes(), ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.STRAIGHT, ColorSpace.SRGB));
        return buffer;
    }

    /// visualTransform matches exact rendered coordinates under scale, custom origin, Viewbox, RotatedBox, and scroll.
    @Test void visualTransformTracksScrollScaleRotationViewboxAndRotatedBox() {
        var scaled = BoxWidget.create().size(40f, 20f);
        scaled.style(s -> s.transformOrigin(0f, 0f).scale(2f));

        var rotated = BoxWidget.create().size(60f, 20f);
        var rotatedBox = RotatedBoxWidget.create(1).child(rotated);

        var viewboxChild = BoxWidget.create().size(50f, 25f);
        var viewbox = ViewboxWidget.create().stretch(ViewboxStretch.UNIFORM).child(viewboxChild);
        var viewboxSlot = BoxWidget.create().size(100f, 100f).child(viewbox);

        var scroller = ScrollViewWidget.of(ColumnWidget.create().gap(20f)
                .children(scaled, rotatedBox, viewboxSlot, BoxWidget.create().size(100f, 400f)));

        try (var host = HeadlessTestPlatform.create(new Size(240f, 240f), 1f, Color.WHITE)) {
            host.mount(scroller);
            var ui = host.runtime();
            var frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var pose = ui.visualPose();

            // Scaled 2x around (0, 0): local (40, 20) -> world (80, 40).
            Affine st = Objects.requireNonNull(frame.visualTransform(scaled, null, pose));
            Point sEnd = st.transform(new Point(40f, 20f));
            assertEquals(80f, sEnd.x(), 0.1f);
            assertEquals(40f, sEnd.y(), 0.1f);

            // Rotated 90° CW: local (0, 0) -> (20, top), local (60, 0) -> (20, top + 60).
            float rotTop = Objects.requireNonNull(rotatedBox.layoutGeometry()).logicalBounds().y();
            Affine rt = Objects.requireNonNull(frame.visualTransform(rotated, null, pose));
            Point r0 = rt.transform(new Point(0f, 0f));
            Point r1 = rt.transform(new Point(60f, 0f));
            assertEquals(20f, r0.x(), 0.1f);
            assertEquals(rotTop, r0.y(), 0.1f);
            assertEquals(20f, r1.x(), 0.1f);
            assertEquals(rotTop + 60f, r1.y(), 0.1f);

            // Viewbox 2x inside 100x100: local (50, 25) -> right=100, bottom=vbTop + 75.
            float vbTop = Objects.requireNonNull(viewboxSlot.layoutGeometry()).logicalBounds().y();
            Affine vt = Objects.requireNonNull(frame.visualTransform(viewboxChild, null, pose));
            Point v0 = vt.transform(new Point(0f, 0f));
            Point v1 = vt.transform(new Point(50f, 25f));
            assertEquals(0f, v0.x(), 0.1f);
            assertEquals(vbTop + 25f, v0.y(), 0.1f);
            assertEquals(100f, v1.x(), 0.1f);
            assertEquals(vbTop + 75f, v1.y(), 0.1f);

            // Scrolling shifts visualTransform immediately on the same commit.
            scroller.scrollTo(0f, 15f);
            host.commit();
            frame = Objects.requireNonNull(ui.lastHitTestSnapshot());
            st = Objects.requireNonNull(frame.visualTransform(scaled, null, ui.visualPose()));
            assertEquals(-15f, st.transform(new Point(0f, 0f)).y(), 0.1f);
        }
    }

    /// Top-level dual-ring focus indicator tracks a scaled widget accurately instead of raw layout bounds.
    @Test void focusRingTracksScaledTarget() {
        var target = BoxWidget.create().size(40f, 20f);
        target.focusable(true);
        target.style(s -> s.transformOrigin(0f, 0f)
                .scale(2f)
                .background(Brush.solid(Color.srgb8(240, 240, 240, 255))));
        var env = Environment.empty().with(Environment.FOCUS_VISUAL_STYLE,
                new FocusVisualStyle(Color.srgb8(255, 0, 0, 255), Color.WHITE, 2f, 0f, 0f, CornerRadii.ZERO));

        try (var host = HeadlessTestPlatform.create(new Size(160f, 120f), 1f, Color.WHITE)) {
            host.mount(ColumnWidget.create().children(target), env);
            assertTrue(host.runtime().focusManager().requestFocus(new FocusTarget(target), FocusOrigin.KEYBOARD));
            host.commit();

            try (var pixels = render(host, 160, 120)) {
                // Scaled right edge is at x=80 (not untransformed x=40).
                assertTrue(channel(pixels, 82, 20, 0) > 200 && channel(pixels, 82, 20, 1) < 50);
                // Untransformed right edge x=42 is inside the scaled light-gray interior, not red.
                assertTrue(channel(pixels, 42, 20, 1) > 200);
            }
        }
    }

    /// PaintAdorner escapes ancestor clips, hides offscreen and behind modals, suspends on hide, and unregisters on unmount.
    @Test void paintAdornerLifecycleClippingModalsAndActivity() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var showModal = Signal.ofBoolean(false);
        var target = BoxWidget.create().size(40f, 20f)
                .style(s -> s.background(Brush.solid(Color.srgb8(200, 200, 200, 255))));
        var paintCalls = new AtomicInteger();
        var lastOrigin = new AtomicReference<Point>();
        target.use(WidgetDirectives.paintAdorner((canvas, geom) -> {
            paintCalls.incrementAndGet();
            lastOrigin.set(geom.toWorld(0f, 0f));
            // Paint red dot 10px to the right of the clipped container's right edge.
            canvas.fillRect(new Rect(geom.visualWorldBounds().maxX() + 10f, geom.visualWorldBounds().y(),
                    12f, 12f), Brush.solid(Color.srgb8(255, 0, 0, 255)));
        }));

        var clipped = BoxWidget.create().size(50f, 30f).clipContent(true).child(target);
        var scroller = ScrollViewWidget.of(ColumnWidget.create().children(
                clipped, BoxWidget.create().size(50f, 300f)));
        var activity = ActivityWidget.of(mode, scroller);
        var modal = BoxWidget.create().size(200f, 160f)
                .style(s -> s.background(Brush.solid(Color.srgb8(20, 20, 20, 255))));
        modal.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        var root = StackWidget.create().children(
                activity,
                org.glavo.oruto.core.component.ShowWidget.when(showModal, () -> modal));

        try (var host = HeadlessTestPlatform.create(new Size(200f, 160f), 1f, Color.WHITE)) {
            host.mount(root);
            assertTrue(paintCalls.get() > 0, "paintAdorner must invoke on initial mount; hasActive="
                    + host.runtime().adorners().hasActivePaintAdorners());
            // BoxWidget(50x30) gives its child tight 50x30 bounds, so maxX+10 starts at x=60..72.
            try (var pixels = render(host, 200, 160)) {
                assertTrue(channel(pixels, 65, 5, 0) > 200 && channel(pixels, 65, 5, 2) < 50,
                        "Expected red adorner at (65,5), origin=" + lastOrigin.get()
                                + " rgb=" + channel(pixels, 65, 5, 0) + ","
                                + channel(pixels, 65, 5, 1) + "," + channel(pixels, 65, 5, 2));
            }
            assertEquals(0f, lastOrigin.get().y(), 0.1f);

            // Scrolling within view updates geometry on the exact same frame.
            scroller.scrollTo(0f, 10f);
            host.commit();
            assertEquals(-10f, lastOrigin.get().y(), 0.1f);

            // Scrolling completely out of view hides WHEN_TARGET_VISIBLE adorner.
            int beforeOffscreen = paintCalls.get();
            scroller.scrollTo(0f, 200f);
            host.commit();
            assertEquals(beforeOffscreen, paintCalls.get());

            // Bring target back, then open modal barrier: background adorner must suppress.
            scroller.scrollTo(0f, 0f);
            host.commit();
            assertTrue(paintCalls.get() > beforeOffscreen);

            int beforeModal = paintCalls.get();
            showModal.set(true);
            host.commit();
            assertEquals(beforeModal, paintCalls.get());

            // Close modal and hibernate Activity: adorner suspends immediately.
            showModal.set(false);
            host.commit();
            int beforeHide = paintCalls.get();
            mode.set(ActivityMode.HIDDEN);
            host.commit();
            assertEquals(beforeHide, paintCalls.get());
            assertFalse(host.runtime().adorners().hasActivePaintAdorners());

            // Reactivate and then unmount target: adorner cleans up cleanly.
            mode.set(ActivityMode.VISIBLE);
            host.commit();
            assertTrue(host.runtime().adorners().hasActivePaintAdorners());
            root.children(BoxWidget.create().size(10f, 10f));
            host.commit();
            assertFalse(host.runtime().adorners().hasActivePaintAdorners());
        }
    }

    /// Interactive AdornerHost routes clicks outside clipping parents, passes through elsewhere,
    /// inherits target environment, hides behind modals, and settles without layout loops.
    @Test void interactiveAdornerHostClipEscapePassthroughEnvAndModalBlocking() {
        var underlyingClicks = new AtomicInteger();
        var adornerClicks = new AtomicInteger();
        var seenTheme = new AtomicReference<String>();
        var showModal = Signal.ofBoolean(false);

        var underlying = Button.of("Under", underlyingClicks::incrementAndGet);
        underlying.fixedSize(80f, 40f);
        var target = BoxWidget.create().size(40f, 20f);
        target.use(WidgetDirectives.widgetAdorner(geom -> {
            var btn = Button.of("Handle", adornerClicks::incrementAndGet);
            btn.fixedSize(32f, 24f);
            var wrapper = new ContainerWidget() {
                @Override protected void onMount() {
                    seenTheme.set(environment().get(BADGE_THEME));
                }
            };
            wrapper.children(btn);
            // Offset slightly outside the 40x20 clipped box so clip escape is proven by hit testing.
            wrapper.style(s -> s.translateX(50f).translateY(0f));
            return wrapper;
        }));
        var clipped = BoxWidget.create().size(40f, 20f).clipContent(true).child(target);
        var themed = new EnvironmentProvider(Environment.empty().with(BADGE_THEME, "neon"), clipped);

        var content = ColumnWidget.create().gap(40f).children(themed, underlying);
        var modal = BoxWidget.create().size(240f, 180f);
        modal.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
        var hostWidget = AdornerHostWidget.of(StackWidget.create().children(
                content,
                org.glavo.oruto.core.component.ShowWidget.when(showModal, () -> modal)));

        try (var host = HeadlessTestPlatform.create(new Size(240f, 180f), 1f, Color.WHITE)) {
            host.mount(hostWidget);
            host.commit();
            var ui = host.runtime();
            assertEquals("neon", seenTheme.get());

            // Click on the adorner handle outside the 40px-wide clipped box.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    66f, 12f, 1_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    66f, 12f, 2_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, adornerClicks.get());
            assertEquals(0, underlyingClicks.get());

            // Clicks away from the handle pass straight through to underlying button.
            var underBounds = Objects.requireNonNull(ui.lastHitTestSnapshot().entry(underlying, null)).worldBounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    underBounds.centerX(), underBounds.centerY(), 3_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    underBounds.centerX(), underBounds.centerY(), 4_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, underlyingClicks.get());

            // Opening a modal suppresses interactive adorner hits and settles in bounded commits.
            showModal.set(true);
            int settles = 0;
            while (host.commit() != null) {
                assertTrue(++settles <= 3, "Adorner host did not settle within 3 commits");
            }
            assertNull(host.commit());
            assertEquals(0, ui.activeTickers());

            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    66f, 12f, 5_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    66f, 12f, 6_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, adornerClicks.get());
            host.commit();

            // No idle tickers or follow-up commits once settled.
            assertNull(host.commit());
            assertEquals(0, ui.activeTickers());
        }
    }
}
