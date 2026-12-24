package cloud.oruto.demo;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.host.*;
import cloud.oruto.platform.web.*;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.*;
import java.util.*;
import java.util.function.Consumer;

/// One independent browser renderer per native window or owned popup.
@NotNullByDefault
final class NativeMirror implements SurfacePresenter, SurfaceEventListener, WindowHostSession.SurfaceObserver, AutoCloseable {
    /// Secondary presenters use the owner's immutable external snapshots.
    private final Map<Surface, DemoPresenter> secondaryViews = new IdentityHashMap<>();

    /// Authenticated listener shared by owner and popups.
    private final WebMirrorEndpoint endpoint;
    /// Existing native presentation path.
    private final SurfacePresenter primary;
    /// Ledger shared across independent render workers.
    private final ResourceLifecycleTracker tracker;
    /// Font faces used by each renderer's private outline workspace.
    private final DemoFonts fonts;
    /// Resolves pinned capture resources.
    private final CaptureUtility images;
    /// Live routes indexed by native surface identity.
    private final Map<Surface, MirroringSurfacePresenter> streams = new IdentityHashMap<>();
    /// Input destination after mounting.
    private @Nullable WindowHostSession owner;
    /// Browser input is bound only when a controller is present.
    private boolean controlling;

    /// Opens the endpoint only on explicit request.
    NativeMirror(WebMirrorConfig config, PlatformHost host, WindowSurface window, SurfacePresenter primary,
                 ResourceLifecycleTracker tracker, DemoFonts fonts, CaptureUtility images, Consumer<String> badge) {
        this.primary = primary;
        this.tracker = tracker;
        this.fonts = fonts;
        this.images = images;
        endpoint = new WebMirrorEndpoint(config, host.eventLoop(), window.metrics(), "Oruto / Clip studio", this);
        add(window, endpoint.mirrorSurface());
        endpoint.setViewerListener(() -> {
            if (owner != null && controlling != (endpoint.controllerCount() > 0)) {
                controlling = !controlling;
                owner.setRemoteInputSurface(controlling ? endpoint.mirrorSurface() : null);
            }
            streams.values().forEach(MirroringSurfacePresenter::requestMirrorRefresh);
            badge.accept(endpoint.hasViewers() ? "Live Mirror: " + endpoint.observerCount() + " viewing, "
                    + endpoint.controllerCount() + " controlling" : "");
            window.requestWakeup();
        });
        System.out.println("Observe " + endpoint.observeUri());
        if (endpoint.controlUri() != null) System.out.println("Remote control " + endpoint.controlUri());
    }

    /// Negotiates GPU and PNG against the actual native event loop.
    void smoke(PlatformHost host, boolean accelerate) {
        WebDemoProbe.run(host, endpoint.observeUri(), accelerate);
    }

    /// Connects the native UI writer and popup lifecycle.
    void attach(WindowHostSession session) {
        owner = session;
        secondaryViews.values().forEach(view -> view.session = session);
        session.setNativeViewMirror(endpoint.mirrorSurface());
        session.setSurfaceObserver(this);
    }

    /// Creates an independent stream for a native target.
    private void add(Surface nativeSurface, Surface browser) {
        var remote = Objects.requireNonNull(browser.queryCapability(RemoteGpuCapability.class));
        var secondary = new DemoPresenter(browser, fonts.resources(images), null, remote);
        secondary.session = owner;
        secondaryViews.put(nativeSurface, secondary);
        var stream = new MirroringSurfacePresenter(nativeSurface, primary, browser, secondary, tracker, endpoint::hasViewers);
        streams.put(nativeSurface, stream);
        remote.setRemoteGpuStateListener(stream::requestMirrorRefresh);
    }

    /// Forwards authorized pointer samples.
    @Override public void onPointerEvent(HostPointerEvent event) { if (owner != null) owner.onPointerEvent(event); }
    /// Forwards authorized keyboard input.
    @Override public void onKeyEvent(HostKeyEvent event) { if (owner != null) owner.onKeyEvent(event); }
    /// Uses the native close policy.
    @Override public void onCloseRequested() { if (owner != null) owner.onCloseRequested(); }

    /// Keeps browser geometry aligned to the owner.
    @Override public void metricsChanged(Surface surface, SurfaceMetrics metrics) {
        if (metrics.physicalSize().isEmpty()) return;
        if (surface instanceof PopupSurface popup)
            endpoint.repositionMirrorPopup(popup.surfaceId(), popup.anchor(), metrics.logicalSize());
        else endpoint.syncMetrics(metrics);
    }

    /// Publishes the child before its first commit.
    @Override public void popupOpened(PopupSurface popup, WindowHostSession child) {
        add(popup, endpoint.openMirrorPopup(popup.surfaceId(), popup.anchor(), popup.metrics().logicalSize(), child));
    }

    /// Drains the child before retiring its canvas.
    @Override public void popupClosed(PopupSurface popup) {
        secondaryViews.remove(popup);
        @Nullable var stream = streams.remove(popup);
        if (stream != null) stream.close();
        endpoint.closeMirrorPopup(popup.surfaceId());
    }

    /// Routes a native scene and its independent browser copy.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        @Nullable var stream = streams.get(surface);
        return stream != null && stream.present(surface, scene, damage);
    }

    /// Drains all streams while retaining their routes.
    @Override public void hibernate() {
        streams.values().forEach(MirroringSurfacePresenter::hibernate);
    }

    /// Stops all workers before retiring the listener.
    @Override public void close() {
        owner = null;
        try (endpoint) {
            endpoint.setViewerListener(null);
            streams.values().forEach(MirroringSurfacePresenter::close);
            streams.clear();
            secondaryViews.values().forEach(DemoPresenter::close);
            secondaryViews.clear();
        }
    }
}
