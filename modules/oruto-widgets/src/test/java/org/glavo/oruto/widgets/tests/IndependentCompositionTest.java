package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.widgets.Spinner;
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
        return SurfacePresenter.cpu(new CpuSurfacePresenter(RenderResources.EMPTY, 1));
    }

    /// Checks a retained software snapshot.
    private static int pixels(VirtualOutputSurface surface) {
        return Arrays.hashCode(surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE));
    }

    /// No event dispatch occurs while four spinners advance on one existing render worker.
    @Test void blockedUi() throws InterruptedException {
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
            var ui = new UiRuntime();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), new ResourceLifecycleTracker(),
                    RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                session.mount(Row.create().children(Spinner.create(), Spinner.create(), Spinner.create(), Spinner.create()));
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
                    var spin = assertInstanceOf(RotationTrack.class, track);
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
            var ui = new UiRuntime();
            var tracker = new ResourceLifecycleTracker();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), tracker, RenderThreadingMode.INLINE)) {
                var value = Signal.of("A");
                var spinner = Spinner.create();
                var row = Row.create().children(spinner, TextWidget.bind(value::get));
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
                var current = Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks().getFirst();
                assertEquals(initial.slotId(), current.slotId());
                assertEquals(.25f, current.progressAt(time.get()));
                assertNotEquals(prior, pixels(surface));
                row.children(Box.create());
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
            var ui = new UiRuntime();
            try (var session = new WindowHostSession(host, surface, ui, cpu(), new ResourceLifecycleTracker(),
                    RenderThreadingMode.INLINE)) {
                var spinner = Spinner.create();
                session.mount(spinner);
                spinner.disabled(true);
                session.commit();
                assertFalse(Objects.requireNonNull(ui.lastScene()).hasCompositionTracks());
                spinner.disabled(false);
                clock.set(500_000_000);
                session.commit();
                var track = Objects.requireNonNull(ui.lastScene()).compositionTracks().tracks().getFirst();
                assertEquals(clock.get(), track.startTimeNanos());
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
            var ui = new UiRuntime();
            try (var session = new WindowHostSession(host, host.createWindow(WINDOW), ui, cpu(),
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var spinner = Spinner.create();
                var original = spinner.skin();
                spinner.skin(new ControlSkin<>() {
                    /// Reuses the default geometry.
                    @Override public LayoutMetrics measure(Spinner c, LayoutContext cx, BoxConstraints limits) {
                        return original.measure(c, cx, limits);
                    }

                    /// Consumes UI phase explicitly.
                    @Override public void paint(Spinner c, Canvas canvas, Rect box, float scale) {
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
            var ui = new UiRuntime();
            try (var mirror = new MirroringSurfacePresenter(primary, cpu(), destination, cpu(), tracker, viewers::get);
                 var session = new WindowHostSession(host, primary, ui, mirror, tracker, RenderThreadingMode.INLINE)) {
                session.mount(Spinner.create());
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
