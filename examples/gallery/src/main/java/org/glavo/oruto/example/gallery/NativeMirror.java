package org.glavo.oruto.example.gallery;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.platform.web.*;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import java.util.*;
import java.util.function.ObjIntConsumer;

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
    /// Resolves pinned capture and gallery resources.
    private final DemoImageStore images;
    /// Live routes indexed by native surface identity.
    private final Map<Surface, MirroringSurfacePresenter> streams = new IdentityHashMap<>();
    /// Input destination after mounting.
    private @Nullable WindowHostSession owner;
    /// Browser input is bound only when a controller is present.
    private boolean controlling;
    /// Latest subpixel order forwarded to primary and secondary presenters.
    private SubpixelLayout textSubpixel = SubpixelLayout.NONE;
    /// Latest glyph hinting mode forwarded to primary and secondary presenters.
    private GlyphHintingMode textHinting = GlyphHintingMode.NONE;
    /// Latest display color space forwarded to primary and secondary presenters.
    private DisplayColorSpace colorSpace = DisplayColorSpace.SRGB;
    /// Latest HDR headroom multiplier forwarded to primary and secondary presenters.
    private float hdrHeadroom = 1.0f;
    /// Latest SDR white luminance in nits forwarded to primary and secondary presenters.
    private float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Latest color-management policy forwarded to primary and secondary presenters.
    private ColorManagementPolicy colorPolicy = ColorManagementPolicy.MANAGED;
    /// Latest tone-mapping operator forwarded to primary and secondary presenters.
    private ToneMappingMode toneMapping = ToneMappingMode.BT2408;

    /// Opens the endpoint only on explicit request.
    NativeMirror(WebMirrorConfig config, PlatformHost host, WindowSurface window, SurfacePresenter primary,
                 ResourceLifecycleTracker tracker, DemoFonts fonts, DemoImageStore images, ObjIntConsumer<Integer> badge) {
        this.primary = primary;
        this.tracker = tracker;
        this.fonts = fonts;
        this.images = images;
        endpoint = new WebMirrorEndpoint(config, host.eventLoop(), window.metrics(), "Oruto Gallery", this);
        endpoint.setFavicon(GalleryIcons.favicon());
        add(window, endpoint.mirrorSurface());
        endpoint.setViewerListener(() -> {
            if (owner != null && controlling != (endpoint.controllerCount() > 0)) {
                controlling = !controlling;
                owner.setRemoteInputSurface(controlling ? endpoint.mirrorSurface() : null);
            }
            streams.values().forEach(MirroringSurfacePresenter::requestMirrorRefresh);
            badge.accept(endpoint.observerCount(), endpoint.controllerCount());
            window.requestWakeup();
        });
        System.out.println("Observe " + endpoint.observeURI());
        if (endpoint.controlURI() != null) System.out.println("Remote control " + endpoint.controlURI());
    }

    /// Negotiates GPU and PNG against the actual native event loop.
    void smoke(PlatformHost host, boolean accelerate) {
        WebDemoProbe.run(host, endpoint.observeURI(), accelerate);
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
        var remote = Objects.requireNonNull(browser.queryCapability(RemoteGPUCapability.class));
        var secondary = new DemoPresenter(browser, fonts.resources(images), null, remote);
        secondary.session = owner;
        secondary.configureText(textSubpixel, textHinting);
        secondary.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, colorPolicy, toneMapping);
        secondaryViews.put(nativeSurface, secondary);
        var stream = new MirroringSurfacePresenter(nativeSurface, primary, browser, secondary, tracker, endpoint::hasViewers);
        streams.put(nativeSurface, stream);
        remote.setRemoteGPUStateListener(stream::requestMirrorRefresh);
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

    /// Forwards text rasterization policy to primary and all active mirror presenters.
    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode mode) {
        textSubpixel = layout;
        textHinting = mode;
        primary.configureText(layout, mode);
        secondaryViews.values().forEach(view -> view.configureText(layout, mode));
    }

    /// Forwards display color configuration to primary and all active mirror presenters.
    @Override public void configureColor(DisplayColorSpace space, float headroom, float whiteNits,
                                         ColorManagementPolicy policy, ToneMappingMode tone) {
        colorSpace = space;
        hdrHeadroom = headroom;
        sdrWhiteNits = whiteNits;
        colorPolicy = policy;
        toneMapping = tone;
        primary.configureColor(space, headroom, whiteNits, policy, tone);
        secondaryViews.values().forEach(view -> view.configureColor(space, headroom, whiteNits, policy, tone));
    }

    /// Routes a native scene, its pose, multi-rect damage, and presentation ID to its browser copy.
    @Override public boolean present(Surface surface, Scene scene,
                                     @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose,
                                     @Nullable org.glavo.oruto.base.geometry.DamageRegion damage,
                                     long presentationId) {
        @Nullable var stream = streams.get(surface);
        return stream != null && stream.present(surface, scene, pose, damage, presentationId);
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
