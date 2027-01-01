package org.glavo.oruto.core.host;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.external.External3DFrame;
import org.glavo.oruto.spi.external.External3DProducer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalPlanarYUVFrame;
import org.glavo.oruto.spi.external.ExternalSharedFrame;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.surface.DropEffect;
import org.glavo.oruto.spi.surface.DropTargetCapability;
import org.glavo.oruto.spi.surface.DropTargetHandler;
import org.glavo.oruto.spi.surface.PopupSurface;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceMetrics;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates live web mirroring, surface replication observers, native and remote drop targets,
/// remote controller attachment, embedding hooks, and external surface channels.
@NotNullByDefault
final class SessionMirrorCoordinator implements WindowHostSession.External3DResources {
    /// Surface associated with this session.
    private final Surface surface;
    /// Controller selection policy shared with owned popups.
    private final ControllerSelectionPolicy controllerPolicy;
    /// Shared hardware controller subscription.
    private final ControllerSubscriptions pads;
    /// Owned child popup sessions.
    private final List<PopupSession> popups;
    /// Executes guarded input callbacks on the UI writer.
    private final Consumer<Runnable> input;
    /// IME coordinator receiving remote IME adapter updates.
    private final SessionIMECoordinator imeCoordinator;
    /// Reports whether input is currently blocked by an active modal window.
    private final BooleanSupplier isModalBlocked;

    /// Optional replication observer shared with owned popups.
    private @Nullable WindowHostSession.SurfaceObserver observer;
    /// Optional native drop registration owned by this session.
    private @Nullable DropTargetCapability dropTarget;
    /// Remote drop forwarding enabled only while explicitly attached.
    private @Nullable DropTargetCapability remoteDrop;
    /// Shared guarded dispatch for native and browser drops.
    private @Nullable DropTargetHandler dropDispatch;
    /// Optional interactive mirror controller input.
    private @Nullable ControllerCapability remotePads;
    /// Optional geometry-only mirror independent of input permissions.
    private @Nullable NativeViewHostCapability viewMirror;
    /// Commit-time hooks for native placement and focus.
    private final List<Runnable> embeddingHooks = new ArrayList<>();
    /// Render-thread lookups by stable external identity.
    private final Map<ExternalSurfaceId, ExternalSurfaceChannel> externalChannels = new ConcurrentHashMap<>();
    /// Retired 3D producers awaiting device-resource release on the render thread.
    private final ConcurrentLinkedQueue<External3DProducer> retired3D = new ConcurrentLinkedQueue<>();

    /// Creates a mirror, embedding, and external-surface coordinator for one session.
    SessionMirrorCoordinator(Surface surface, ControllerSelectionPolicy controllerPolicy,
                             ControllerSubscriptions pads, List<PopupSession> popups,
                             Consumer<Runnable> input, SessionIMECoordinator imeCoordinator,
                             BooleanSupplier isModalBlocked) {
        this.surface = surface;
        this.controllerPolicy = controllerPolicy;
        this.pads = pads;
        this.popups = popups;
        this.input = input;
        this.imeCoordinator = imeCoordinator;
        this.isModalBlocked = isModalBlocked;
    }

    /// Installs an observer for future geometry and child changes.
    void setSurfaceObserver(@Nullable WindowHostSession.SurfaceObserver observer) {
        this.observer = observer;
    }

    /// Reports surface metric updates to the attached observer if present.
    void notifyMetricsChanged(SurfaceMetrics metrics) {
        if (observer != null) observer.metricsChanged(surface, metrics);
    }

    /// Propagates the observer to a newly opened popup and reports it.
    void propagatePopupOpened(PopupSurface popup, WindowHostSession child, SessionMirrorCoordinator childMirror) {
        if (observer != null) {
            childMirror.observer = observer;
            observer.popupOpened(popup, child);
        }
    }

    /// Retires the observer before closing the native surface.
    void detachObserver() {
        if (observer != null && surface instanceof PopupSurface popup) observer.popupClosed(popup);
        observer = null;
    }

    /// Installs a drop target when supported, forwarding through the guarded input path.
    void setDropHandler(@Nullable DropTargetHandler handler) {
        dropTarget = surface.queryCapability(DropTargetCapability.class);
        dropDispatch = handler == null ? null : event -> {
            if (isModalBlocked.getAsBoolean()) return DropEffect.NONE;
            var result = new DropEffect[] { DropEffect.NONE };
            input.accept(() -> {
                if (!isModalBlocked.getAsBoolean()) result[0] = handler.onDropEvent(event);
            });
            return result[0];
        };
        if (dropTarget != null) dropTarget.setDropHandler(dropDispatch);
        if (remoteDrop != null) remoteDrop.setDropHandler(dropDispatch);
    }

    /// Detaches native and remote drop targets during session teardown.
    void detachDropTargets(boolean surfaceClosed) {
        if (dropTarget != null && !surfaceClosed) dropTarget.setDropHandler(null);
        if (remoteDrop != null) remoteDrop.setDropHandler(null);
    }

    /// Associates a trusted remote input surface without changing the native clipboard or focus owner.
    void setRemoteInputSurface(@Nullable Surface remote, boolean isTopLevel) {
        if (remoteDrop != null) remoteDrop.setDropHandler(null);
        if (isTopLevel && remotePads != null && remotePads != pads.capability) remotePads.setListener(null);
        remotePads = remote == null || controllerPolicy == ControllerSelectionPolicy.disabled()
                ? null : remote.queryCapability(ControllerCapability.class);
        if (remotePads != null && remotePads != pads.capability) {
            remotePads.setListener(new ControllerSubscriptions(pads));
        }
        for (var popup : popups) popup.remoteControllers(remotePads);
        remoteDrop = remote == null ? null : remote.queryCapability(DropTargetCapability.class);
        if (remoteDrop != null) remoteDrop.setDropHandler(dropDispatch);
        imeCoordinator.setRemoteIME(remote == null ? null : remote.queryCapability(
                org.glavo.oruto.spi.ime.IMEInputCapability.class));
    }

    /// Returns the currently attached remote controller capability, if any.
    @Nullable ControllerCapability remotePads() {
        return remotePads;
    }

    /// Borrows the owner's controller stream for a popup session.
    void borrowRemotePads(@Nullable ControllerCapability capability) {
        remotePads = capability;
    }

    /// Detaches the remote controller listener for a top-level session during teardown.
    void detachRemotePads(boolean isTopLevel) {
        if (isTopLevel && remotePads != null && remotePads != pads.capability) remotePads.setListener(null);
    }

    /// Combined local and interactive mirror controller snapshot.
    @Unmodifiable List<ControllerInfo> connectedControllers() {
        var local = pads.capability == null ? List.<ControllerInfo>of() : pads.capability.connectedControllers();
        if (remotePads == null || remotePads == pads.capability) return local;
        return Stream.concat(local.stream(), remotePads.connectedControllers().stream()).toList();
    }

    /// Selects the controller driver owning a feedback request.
    @Nullable ControllerCapability driverFor(long id) {
        if (remotePads != null) {
            for (var pad : remotePads.connectedControllers()) {
                if (pad.id() == id) return remotePads;
            }
        }
        return pads.capability;
    }

    /// Sets the geometry-only mirror destination before mounting child views.
    void setNativeViewMirror(Surface mirror) {
        viewMirror = mirror.queryCapability(NativeViewHostCapability.class);
    }

    /// Returns the geometry-only mirror slot provider.
    @Nullable NativeViewHostCapability nativeViewMirror() {
        return viewMirror;
    }

    /// Registers a post-layout embedding hook and returns its removal action.
    Runnable observeEmbedding(Runnable hook) {
        embeddingHooks.add(hook);
        return () -> embeddingHooks.remove(hook);
    }

    /// Executes all currently registered embedding hooks against a snapshot copy.
    void runEmbeddingHooks() {
        if (!embeddingHooks.isEmpty()) {
            for (var hook : List.copyOf(embeddingHooks)) hook.run();
        }
    }

    /// Registers both external planes for the mount lifetime.
    Runnable registerExternalSurface(ExternalSurfaceChannel channel) {
        if (externalChannels.putIfAbsent(channel.viewId(), channel) != null) {
            throw new IllegalStateException("Surface already mounted");
        }
        externalChannels.put(channel.popupId(), channel);
        return () -> {
            @Nullable var f3d = channel.frame3D();
            if (f3d != null) retired3D.add(f3d.producer());
            externalChannels.remove(channel.viewId(), channel);
            externalChannels.remove(channel.popupId(), channel);
        };
    }

    /// Resolves an immutable view or popup pixel snapshot on a rendering thread.
    @Nullable ExternalPixelFrame resolveExternalPixelFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        if (channel == null) return null;
        if (id.equals(channel.viewId())) return channel.pixelFrame();
        @Nullable var popup = channel.popupFrame();
        return popup == null ? null : popup.asPixels();
    }

    /// Transfers the GPU lease for an accelerated main view.
    @Nullable ExternalSharedFrame resolveExternalSharedFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        return channel != null && id.equals(channel.viewId()) ? channel.sharedFrame() : null;
    }

    /// Resolves an offscreen hardware Z-buffered 3D frame descriptor for an accelerated main view.
    @Nullable External3DFrame resolveExternal3DFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        return channel != null && id.equals(channel.viewId()) ? channel.frame3D() : null;
    }

    /// Resolves a planar YUV (`NV12`/`P010`) frame descriptor for a hardware underlay candidate.
    @Nullable ExternalPlanarYUVFrame resolveExternalPlanarYUVFrame(ExternalSurfaceId id) {
        @Nullable var channel = externalChannels.get(id);
        return channel != null && id.equals(channel.viewId()) ? channel.planarYUVFrame() : null;
    }

    /// Releases cached GPU 3D resources for all retired and currently mounted channels on {@code deviceGeneration}.
    @Override public void releaseExternal3DResources(long deviceGeneration) {
        drainRetiredExternal3D(deviceGeneration);
        for (var entry : externalChannels.entrySet()) {
            var ch = entry.getValue();
            if (!entry.getKey().equals(ch.viewId())) continue;
            @Nullable var f = ch.frame3D();
            if (f != null) f.producer().releaseDeviceResources(deviceGeneration);
        }
    }

    /// Drains any unmounted 3D producers and releases their resources for {@code deviceGeneration}.
    @Override public void drainRetiredExternal3D(long deviceGeneration) {
        @Nullable External3DProducer producer;
        while ((producer = retired3D.poll()) != null) {
            producer.releaseDeviceResources(deviceGeneration);
        }
    }
}
