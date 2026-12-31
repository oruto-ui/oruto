package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SkeletonWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.foreign.ValueLayout;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.junit.jupiter.api.Assertions.*;

/// Drives real software frames with both presentation policies.
@NotNullByDefault
final class IndependentCompositionTest {
    /// Wide enough for four non-overlapping controls.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Motion", new Size(160, 48), false, false);

    /// A single raster worker makes thread ownership observable.
    private static SurfacePresenter cpu() {
        return SurfacePresenter.of(new CPUSurfacePresenter(SceneRenderResources.EMPTY, 1));
    }

    /// Checks a retained software snapshot.
    private static int pixels(VirtualOutputSurface surface) {
        return Arrays.hashCode(surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE));
    }

    /// No event dispatch occurs while four spinners advance on one existing render worker.
    @Test void blockedUI() throws InterruptedException {
        try (var host = new VirtualOutputHost()) {
            var surface = host.createWindow(WINDOW);
            var first = new CountDownLatch(1);
            var threads = ConcurrentHashMap.<Thread>newKeySet();
            var buffers = new AtomicReference<byte[]>();
            var latest = new AtomicReference<byte[]>();
            surface.setFrameSink((id, w, h, stride, bgra, data, damage) -> {
                threads.add(Thread.currentThread());
                var copy = data.toArray(ValueLayout.JAVA_BYTE);
                buffers.compareAndSet(null, copy);
                latest.set(copy);
                first.countDown();
            });
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), new ResourceLifecycleTracker(),
                    RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                session.mount(RowWidget.create().children(SpinnerWidget.create(), SpinnerWidget.create(), SpinnerWidget.create(), SpinnerWidget.create()));
                assertEquals(PresentationCapabilities.FULLY_INDEPENDENT, session.presentationCapabilities());
                var tracks = Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks();
                assertEquals(4, tracks.size());
                assertTrue(first.await(5, TimeUnit.SECONDS));
                long version = ui.commitVersion();
                long start = session.presentationCount();
                Thread.sleep(500);
                assertTrue(session.presentationCount() >= start + 2);
                var a = buffers.get();
                var b = latest.get();
                for (var track : tracks) {
                    var spin = assertInstanceOf(MotionTransformTrack.class, track);
                    int x = (int) spin.pivotX();
                    int y = (int) spin.pivotY();
                    boolean changed = false;
                    for (int row = y - 12; row < y + 12; row++) {
                        int startOffset = (row * 160 + x - 12) * 4;
                        changed |= !Arrays.equals(a, startOffset, startOffset + 96, b, startOffset, startOffset + 96);
                    }
                    assertTrue(changed, "Static spinner at " + x);
                }
                assertEquals(1, threads.size());
                assertTrue(threads.iterator().next().getName().startsWith("Oruto-Render-"));
                assertEquals(version, ui.commitVersion());
                surface.setVisible(false);
                Thread.sleep(60);
                long count = session.presentationCount();
                Thread.sleep(100);
                assertEquals(count, session.presentationCount());
                surface.setVisible(true);
                host.drainPending();
                long deadline = System.nanoTime() + 3_000_000_000L;
                while (session.presentationCount() <= count && System.nanoTime() < deadline) Thread.sleep(5);
                assertTrue(session.presentationCount() > count);
            }
        }
    }

    /// A sibling label changes independently of the timeline, then the target is detached.
    @Test void reprojectionAndUnmount() {
        var time = new AtomicLong();
        try (var host = new VirtualOutputHost(time::get, 1)) {
            var surface = host.createWindow(WINDOW);
            var ui = new UIRuntime();
            var tracker = new ResourceLifecycleTracker();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), tracker, RenderThreadingMode.INLINE)) {
                var value = Signal.of("A");
                var spinner = SpinnerWidget.create();
                var row = RowWidget.create().children(spinner, TextWidget.bind(value::get));
                tracker.registerOwned(org.glavo.oruto.spi.resource.ResourceKey.of(
                        new org.glavo.oruto.base.resource.FontResourceId(1)), () -> {});
                session.mount(row, Environment.empty().with(TextWidget.FONTS, TestFonts.chain()));
                var initial = Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks().getFirst();
                time.set(125_000_000);
                host.drainPending();
                int prior = pixels(surface);
                value.set("B");
                time.set(250_000_000);
                session.commit();
                var current = assertInstanceOf(MotionTransformTrack.class,
                        Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks().getFirst());
                assertEquals(initial.slotId(), current.slotId());
                assertEquals((float) (Math.TAU * 0.25), current.rotationRadians().sample(time.get()), 1e-4f);
                assertNotEquals(prior, pixels(surface));
                row.children(BoxWidget.create());
                session.commit();
                assertFalse(spinner.isMounted());
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                long count = session.presentationCount();
                time.addAndGet(200_000_000L);
                host.drainPending();
                assertEquals(count, session.presentationCount());
                tracker.collectReclaimable();
                assertEquals(0, tracker.activeResourceCount());
            }
        }
    }

    /// Motion preferences and disabled state remove all pending spin work.
    @Test void reducedMotion() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var surface = host.createWindow(WINDOW);
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), new ResourceLifecycleTracker(),
                    RenderThreadingMode.INLINE)) {
                var spinner = SpinnerWidget.create();
                session.mount(spinner);
                spinner.disabled(true);
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                spinner.disabled(false);
                clock.set(500_000_000);
                session.commit();
                var track = assertInstanceOf(MotionTransformTrack.class,
                        Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks().getFirst());
                var tween = assertInstanceOf(ScalarMotion.Tween.class, track.rotationRadians());
                assertEquals(clock.get(), tween.startTimeNanos());
                ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                long count = session.presentationCount();
                int before = pixels(surface);
                clock.addAndGet(200_000_000);
                host.drainPending();
                assertEquals(0, ui.activeTickers());
                assertEquals(count, session.presentationCount());
                assertEquals(before, pixels(surface));
            }
        }
    }

    /// Unmarked skins observe changing phases during UI commits.
    @Test void customSkin() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, host.createWindow(WINDOW), ui, cpu(),
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var spinner = SpinnerWidget.create();
                var original = spinner.skin();
                spinner.skin(new ControlSkin<>() {
                    /// Reuses the default geometry.
                    @Override public LayoutMetrics measure(SpinnerWidget c, LayoutContext cx, BoxConstraints limits) {
                        return original.measure(c, cx, limits);
                    }

                    /// Consumes UI phase explicitly.
                    @Override public void paint(SpinnerWidget c, Canvas canvas, Rect box, float scale) {
                        original.paint(c, canvas, box, scale);
                    }
                });
                session.mount(spinner);
                assertTrue(spinner.isActive());
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                long version = ui.commitVersion();
                clock.set(250_000_000);
                host.drainPending();
                assertTrue(ui.commitVersion() > version);
                assertEquals(.25f, spinner.phase());
            }
        }
    }

    /// Default ToggleSwitch, indeterminate ProgressBar, and Skeleton animate pixels with zero UI commits.
    @Test void toggleProgressAndSkeletonOffload() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var surface = host.createWindow(new WindowDescriptor("Controls", new Size(360, 120), false, false));
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), new ResourceLifecycleTracker(),
                    RenderThreadingMode.INLINE)) {
                var checked = Signal.ofBoolean(false);
                var toggle = ToggleSwitchWidget.controlled("Sync", checked, checked::set);
                var progress = ProgressBarWidget.indeterminate();
                var skeleton = SkeletonWidget.rounded(120f, 16f, 6f);
                session.mount(ColumnWidget.create().gap(8).children(toggle, progress, skeleton));
                checked.set(true);
                session.commit();
                assertEquals(0, ui.activeTickers());
                assertTrue(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                long version = ui.commitVersion();
                int p0 = pixels(surface);
                clock.set(40_000_000L);
                host.drainPending();
                int p1 = pixels(surface);
                clock.set(80_000_000L);
                host.drainPending();
                int p2 = pixels(surface);
                clock.set(250_000_000L);
                host.drainPending();
                int p3 = pixels(surface);
                assertNotEquals(p0, p1);
                assertTrue(p1 != p2 || p2 != p3);
                assertEquals(version, ui.commitVersion());

                ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
                session.commit();
                assertEquals(0, ui.activeTickers());
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                long count = session.presentationCount();
                clock.addAndGet(200_000_000L);
                host.drainPending();
                assertEquals(count, session.presentationCount());
            }
        }
    }

    /// Unmarked custom skins on ToggleSwitch, ProgressBar, and Skeleton fall back to FrameTicker updates.
    @Test void customSkinsFallbackToFrameTicker() {
        var clock = new AtomicLong();
        try (var host = new VirtualOutputHost(clock::get, 1)) {
            var ui = new UIRuntime();
            try (var session = new WindowHostSession(host, host.createWindow(new WindowDescriptor("Fallback", new Size(360, 120), false, false)),
                    ui, cpu(), new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var checked = Signal.ofBoolean(false);
                var toggle = ToggleSwitchWidget.controlled("Sync", checked, checked::set);
                var toggleBase = toggle.skin();
                toggle.skin(new ControlSkin<>() {
                    @Override public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
                        return toggleBase.measure(c, cx, limits);
                    }
                    @Override public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
                        toggleBase.paint(c, canvas, box, scale);
                    }
                });
                var progress = ProgressBarWidget.indeterminate();
                var progressBase = progress.skin();
                progress.skin(new ControlSkin<>() {
                    @Override public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
                        return progressBase.measure(c, cx, limits);
                    }
                    @Override public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
                        progressBase.paint(c, canvas, box, scale);
                    }
                });
                var skeleton = SkeletonWidget.rounded(80f, 16f, 4f);
                var skeletonBase = skeleton.skin();
                skeleton.skin(new ControlSkin<>() {
                    @Override public LayoutMetrics measure(SkeletonWidget c, LayoutContext cx, BoxConstraints limits) {
                        return skeletonBase.measure(c, cx, limits);
                    }
                    @Override public void paint(SkeletonWidget c, Canvas canvas, Rect box, float scale) {
                        skeletonBase.paint(c, canvas, box, scale);
                    }
                });
                session.mount(ColumnWidget.create().gap(8).children(toggle, progress, skeleton));
                checked.set(true);
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                assertEquals(3, ui.activeTickers());
                long version = ui.commitVersion();
                // First tick establishes the fallback tween origin; second tick advances it.
                clock.set(16_000_000L);
                host.drainPending();
                clock.set(64_000_000L);
                host.drainPending();
                assertTrue(ui.commitVersion() > version);
                assertTrue(toggle.thumbPosition() > 0f && toggle.thumbPosition() < 1f);
                assertTrue(progress.phase() > 0f);
                assertTrue(skeleton.phase() > 0f);
            }
        }
    }

    /// Browser demand drives its own presentations even when primary callbacks stop.
    @Test void mirror() throws InterruptedException {
        try (var host = new VirtualOutputHost()) {
            var primary = host.createWindow(WINDOW);
            var destination = host.createWindow(WINDOW);
            var tracker = new ResourceLifecycleTracker();
            var viewers = new AtomicBoolean(true);
            var samples = new LinkedBlockingQueue<Integer>();
            destination.setFrameSink((id, w, h, stride, bgra, data, damage) ->
                    samples.add(Arrays.hashCode(data.toArray(ValueLayout.JAVA_BYTE))));
            var ui = new UIRuntime();
            try (var mirror = new MirroringSurfacePresenter(primary, cpu(), destination, cpu(), tracker, viewers::get);
                 var session = new WindowHostSession(host, primary, ui, mirror, tracker, RenderThreadingMode.INLINE)) {
                session.mount(SpinnerWidget.create());
                long version = ui.commitVersion();
                var a = samples.poll(5, TimeUnit.SECONDS);
                var b = samples.poll(5, TimeUnit.SECONDS);
                assertNotNull(a);
                assertNotNull(b);
                assertNotEquals(a, b);
                assertEquals(version, ui.commitVersion());
                assertEquals(1, session.presentationCount());
                viewers.set(false);
                mirror.requestMirrorRefresh();
                Thread.sleep(60);
                samples.clear();
                assertNull(samples.poll(120, TimeUnit.MILLISECONDS));
            }
        }
    }
}
