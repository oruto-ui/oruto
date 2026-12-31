package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.net.WebServer;
import org.glavo.oruto.spi.host.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Loop-local browser services with access to the endpoint's document and media routes.
@NotNullByDefault
final class WebHostServices {
    /// Transport shared only for publishing and revoking opaque HTTP resources.
    final WebServer server;
    /// Host-local file dialog and download state.
    final WebFiles files;
    /// Optional browser URL history bridge.
    final WebNavigationHistory history;
    /// Latest browser preferences.
    SystemAppearance appearance = SystemAppearance.DEFAULT;
    /// Application preference subscription.
    @Nullable Consumer<SystemAppearance> appearanceListener;
    /// Latest interactive client OS conventions; defaults to {@link PlatformBehavior#WEB}.
    PlatformBehavior behavior = PlatformBehavior.WEB;
    /// Application platform-behavior subscription.
    @Nullable Consumer<PlatformBehavior> behaviorListener;
    /// Capability view exposing {@link #behavior} and {@link #behaviorListener} for standalone sessions.
    final PlatformBehaviorCapability behaviorCapability = new PlatformBehaviorCapability() {
        @Override public PlatformBehavior currentBehavior() { return behavior; }
        @Override public void setListener(@Nullable Consumer<PlatformBehavior> listener) { behaviorListener = listener; }
    };

    /// Publishes changed client behavior snapshots on the host thread.
    void applyBehavior(PlatformBehavior next) {
        if (next.equals(behavior)) return;
        behavior = next;
        if (behaviorListener != null) behaviorListener.accept(next);
    }

    /// Records the client OS from `client_caps` for standalone interactive peers only.
    void recordClientPlatform(Connection peer, WebTab tab, @Nullable String clientPlatform,
                              boolean standalone, boolean isActive) {
        if (!standalone || peer.role() != WebMirrorRole.INTERACTIVE) return;
        if (clientPlatform == null || clientPlatform.isBlank()) return;
        PlatformBehavior resolved = PlatformBehavior.forClientPlatform(clientPlatform);
        tab.clientBehavior = resolved;
        if (isActive) applyBehavior(resolved);
    }

    /// Binds new services to one host.
    WebHostServices(WebSurfaceOwner host, WebServer server) {
        this.server = server;
        files = new WebFiles(host);
        wake = new WakeLockTracker(host.eventLoop(), (_, enabled) -> {
            for (var peer : interactive) peer.text(Wire.message("wake_lock", 0, "enabled", enabled));
        });
        history = new WebNavigationHistory(message -> {
            for (var peer : interactive) peer.text(message);
        });
    }

    /// Dispatches parsed input and replies on the owning loop.
    void receive(Connection peer, WebTab tab, Wire wire) {
        if (wire.type().startsWith("controller_")) tab.pads.receive(peer, wire);
        else switch (wire.type()) {
            case "appearance" -> appearance(wire);
            case "history_state" -> history.receive(wire.text("location", "/"), false);
            case "history_pop" -> history.receive(wire.text("location", "/"), true);
            case "file_dialog_result" -> files.result(peer, wire);
            case "clipboard_changed" -> tab.clipboard.changed();
            case "clipboard_data" -> tab.clipboard.receive(wire);
            default -> {
                if (tab.window != null) tab.window.route(peer, wire);
            }
        }
    }

    /// Publishes changed snapshots on the host thread.
    private void appearance(Wire wire) {
        float textScale = SystemAppearance.clampTextScale(wire.number("textScale", 1.0f).floatValue());
        var next = new SystemAppearance(ColorScheme.valueOf(wire.text("colorScheme", "LIGHT")),
                wire.flag("highContrast"), wire.flag("reducedMotion"), null, textScale, true, false);
        if (next.equals(appearance)) return;
        appearance = next;
        if (appearanceListener != null) appearanceListener.accept(next);
    }

    /// Leases shared by the host's interactive viewers.
    final WakeLockTracker wake;
    /// Connected interactive clients.
    final java.util.Set<Connection> interactive = new java.util.HashSet<>();

    /// Replays effective inhibition on reconnect.
    void join(Connection peer) {
        if (peer.role() != WebMirrorRole.INTERACTIVE) return;
        interactive.add(peer);
        if (wake.isSystemSleepInhibited()) peer.text(Wire.message("wake_lock", 0, "enabled", true));
    }
}
