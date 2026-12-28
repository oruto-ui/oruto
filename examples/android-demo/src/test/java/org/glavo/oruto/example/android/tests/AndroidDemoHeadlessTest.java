package org.glavo.oruto.example.android.tests;

import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.VirtualOutputSurface;
import org.glavo.oruto.example.android.AndroidDemoApp;
import org.glavo.oruto.example.android.AndroidDemoApp.DemoTab;
import org.glavo.oruto.example.android.AndroidDemoEntryPoint;
import org.glavo.oruto.platform.android.AndroidAppEntryPoint;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.SystemBackCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.SurfaceEventListener;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies all 4 showcase tabs, safe-area inset updates, Back navigation, and ServiceLoader wiring
/// without requiring an Android device or native library access.
@NotNullByDefault
final class AndroidDemoHeadlessTest {
    /// Steps through every tab inside `OrutoApp.runHeadless` with zero commit or layout failures.
    @Test
    void rendersAllFourTabsHeadlessly() throws Exception {
        var config = AndroidDemoApp.launchConfig(new String[]{"--platform=headless", "--backend=cpu"});
        var tabRef = new AtomicReference<@Nullable Signal<DemoTab>>();
        OrutoApp.runHeadless(config, app -> {
            var tab = Signal.of(DemoTab.FEED);
            tabRef.set(tab);
            return AndroidDemoApp.buildRoot(app, tab);
        }, app -> {
            var tab = Objects.requireNonNull(tabRef.get());
            for (var next : DemoTab.values()) {
                tab.set(next);
                app.primaryWindow().session().commit();
                assertNull(app.primaryWindow().session().runtime().lastFailure());
            }
            assertEquals(CommitPhase.IDLE, app.primaryWindow().session().runtime().currentPhase());
        });
    }

    /// Exercises `AndroidDemoApp` against a virtual mobile host with live safe insets and Back dispatch.
    @Test
    void updatesSafeInsetsAndHandlesBackNavigation() {
        var config = AndroidDemoApp.launchConfig(new String[]{"--platform=headless", "--backend=cpu"});
        var tab = Signal.of(DemoTab.DIAGNOSTICS);
        try (var host = new MobileVirtualHost();
             var session = OrutoApp.attach(host, config, app -> AndroidDemoApp.buildRoot(app, tab))) {
            var windowSession = session.context().primaryWindow().session();
            windowSession.commit();
            assertNull(windowSession.runtime().lastFailure());

            var surface = Objects.requireNonNull(host.primarySurface());
            // Simulate notch + gesture bar insets, then soft-keyboard lift.
            var notchInsets = new Rect(0f, 32f, 0f, 20f);
            surface.setSafeInsets(notchInsets);
            windowSession.commit();
            assertNull(windowSession.runtime().lastFailure());
            assertEquals(notchInsets, session.context().primaryWindow().surface().metrics().safeInsets());

            var imeInsets = new Rect(0f, 32f, 0f, 320f);
            surface.setSafeInsets(imeInsets);
            windowSession.commit();
            assertNull(windowSession.runtime().lastFailure());
            assertEquals(imeInsets, session.context().primaryWindow().surface().metrics().safeInsets());

            // Back returns from DIAGNOSTICS -> FEED (consumed), then yields to the OS on FEED.
            assertTrue(host.dispatchBack());
            windowSession.commit();
            assertEquals(DemoTab.FEED, tab.peek());
            assertNull(windowSession.runtime().lastFailure());
            assertFalse(host.dispatchBack());
        }
    }

    /// Verifies `META-INF/services` and JPMS `provides` expose [AndroidDemoEntryPoint].
    @Test
    void discoversAndroidAppEntryPointViaServiceLoader() {
        var providers = ServiceLoader.load(AndroidAppEntryPoint.class).stream()
                .map(ServiceLoader.Provider::type)
                .toList();
        assertTrue(providers.contains(AndroidDemoEntryPoint.class),
                () -> "Expected AndroidDemoEntryPoint in " + providers);
    }

    /// Virtual platform host adding `SystemBackCapability` and mutable safe-area metrics for desktop tests.
    @NotNullByDefault
    private static final class MobileVirtualHost implements PlatformHost, SystemBackCapability {
        /// Underlying offscreen host running at mobile 3x scale.
        private final VirtualOutputHost delegate = new VirtualOutputHost(System::nanoTime, 3.0f);
        /// Installed system Back navigation callback.
        private @Nullable BooleanSupplier backHandler;
        /// Most recently created window surface.
        private @Nullable MobileVirtualSurface primarySurface;

        /// Returns the primary test surface, or null before window creation.
        @Nullable MobileVirtualSurface primarySurface() {
            return primarySurface;
        }

        /// Dispatches a simulated system Back press to the registered handler.
        boolean dispatchBack() {
            return backHandler != null && backHandler.getAsBoolean();
        }

        /// Returns the host identifier.
        @Override public String name() { return delegate.name(); }

        /// Returns the virtual owner-thread event loop.
        @Override public HostEventLoop eventLoop() { return delegate.eventLoop(); }

        /// Wraps the created virtual surface so tests can push safe-inset changes.
        @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
            var surface = new MobileVirtualSurface(delegate.createWindow(descriptor));
            primarySurface = surface;
            return surface;
        }

        /// Returns the monotonic host timestamp in nanoseconds.
        @Override public long nanoTime() { return delegate.nanoTime(); }

        /// Exposes `SystemBackCapability` and forwards other lookups to the virtual host.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == SystemBackCapability.class) {
                return type.cast(this);
            }
            return delegate.queryCapability(type);
        }

        /// Installs or clears the system Back handler.
        @Override public void setBackHandler(@Nullable BooleanSupplier handler) {
            backHandler = handler;
        }

        /// Closes the underlying virtual host.
        @Override public void close() { delegate.close(); }
    }

    /// Wrapping `WindowSurface` that lets tests mutate safe insets and notify the surface listener.
    @NotNullByDefault
    private static final class MobileVirtualSurface implements WindowSurface {
        /// Underlying virtual output surface.
        private final VirtualOutputSurface delegate;
        /// Current geometry and safe-area insets.
        private SurfaceMetrics metrics;
        /// Attached session event listener.
        private @Nullable SurfaceEventListener listener;

        /// Wraps [delegate] preserving its initial geometry and scale.
        MobileVirtualSurface(VirtualOutputSurface delegate) {
            this.delegate = delegate;
            this.metrics = delegate.metrics();
        }

        /// Replaces safe insets and delivers a metrics-change event to the attached listener.
        void setSafeInsets(Rect safeInsets) {
            metrics = new SurfaceMetrics(metrics.logicalSize(), metrics.physicalSize(),
                    metrics.scaleFactor(), safeInsets);
            if (listener != null) {
                listener.onMetricsChanged(metrics);
            }
        }

        /// Tracks the attached event listener and forwards registration to the delegate.
        @Override public void setEventListener(@Nullable SurfaceEventListener listener) {
            this.listener = listener;
            delegate.setEventListener(listener);
        }

        /// Returns the logical surface ID.
        @Override public long surfaceId() { return delegate.surfaceId(); }

        /// Returns the surface generation.
        @Override public long surfaceGeneration() { return delegate.surfaceGeneration(); }

        /// Returns the current lifecycle state.
        @Override public SurfaceLifecycleState lifecycleState() { return delegate.lifecycleState(); }

        /// Returns the current surface metrics including test-supplied safe insets.
        @Override public SurfaceMetrics metrics() { return metrics; }

        /// Delegates independent presentation support.
        @Override public boolean supportsIndependentPresentation() {
            return delegate.supportsIndependentPresentation();
        }

        /// Delegates independent software presentation support.
        @Override public boolean supportsIndependentSoftwarePresentation() {
            return delegate.supportsIndependentSoftwarePresentation();
        }

        /// Delegates composition interval.
        @Override public long compositionIntervalNanos() {
            return delegate.compositionIntervalNanos();
        }

        /// Delegates frame pacing updates.
        @Override public void setFramePacing(FramePacingConfig config) {
            delegate.setFramePacing(config);
        }

        /// Delegates wakeup scheduling.
        @Override public void requestWakeup() { delegate.requestWakeup(); }

        /// Delegates title updates.
        @Override public void setTitle(String title) { delegate.setTitle(title); }

        /// Delegates window icon updates.
        @Override public void setWindowIcon(TrayIconImage image) { delegate.setWindowIcon(image); }

        /// Delegates visibility changes.
        @Override public void setVisible(boolean visible) { delegate.setVisible(visible); }

        /// Delegates popup creation.
        @Override public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
            return delegate.createPopup(anchor, logicalSize);
        }

        /// Delegates capability queries.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            return delegate.queryCapability(type);
        }

        /// Closes the underlying surface.
        @Override public void close() { delegate.close(); }
    }
}
