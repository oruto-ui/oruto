package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.WindowSurface;
import java.lang.foreign.Arena;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns one DRM file and its dependent resources in reverse acquisition order.
@NotNullByDefault
public final class KMSPlatformHost implements PlatformHost {
    /// Native cleanup stack, also used on partial initialization failure.
    private final Deque<Runnable> cleanup = new ArrayDeque<>();
    /// Platform dispatcher.
    private final KMSEventLoop loop;
    /// Optional evdev rotary encoder and remote control reader.
    private final KMSRotaryAndRemoteInput controllers;
    /// Console restoration hook kept alive until teardown is complete.
    private final Thread restore;
    /// Whether the sole window has been claimed.
    private boolean claimed;

    /// Discovery does not request a seat or become DRM master.
    public static boolean available() {
        return KMSOperatingSystem.current() != null && KMSSession.cards().stream().anyMatch(path -> Files.exists(Path.of(path)))
                && KMSCall.available();
    }

    /// Opens a standalone console session for an optional named output.
    public KMSPlatformHost(@Nullable String connector) {
        if (!available()) throw new UnsupportedOperationException("No KMS device");
        try {
            var arena = Arena.ofShared();
            cleanup.push(arena::close);
            var session = new KMSSession(arena);
            cleanup.push(session::close);
            var display = session.connect(arena, connector);
            var scanout = new KMSScanout(arena, display);
            cleanup.push(scanout::close);
            var input = new KMSInput(arena, session, scanout);
            cleanup.push(input::close);
            controllers = new KMSRotaryAndRemoteInput(arena, session);
            cleanup.push(controllers::close);
            loop = new KMSEventLoop(arena, session, scanout, input, controllers);
            cleanup.push(loop::close);
            cleanup.push(loop.window::close);
            // Only restore the controller during VM shutdown. EGL may still own borrowed native handles.
            restore = new Thread(scanout::pause, "Oruto KMS console restore");
            Runtime.getRuntime().addShutdownHook(restore);
        } catch (RuntimeException | Error failure) {
            release();
            throw failure;
        }
    }

    /// Stable native host name.
    @Override public String name() { return "kms"; }
    /// Single platform dispatcher.
    @Override public HostEventLoop eventLoop() { return loop; }
    /// Monotonic event clock.
    @Override public long nanoTime() { return System.nanoTime(); }
    /// Immutable host-OS platform behavior capability.
    private static final org.glavo.oruto.spi.host.PlatformBehaviorCapability BEHAVIOR =
            new org.glavo.oruto.spi.host.PlatformBehaviorCapability() {
                @Override public org.glavo.oruto.spi.host.PlatformBehavior currentBehavior() {
                    return org.glavo.oruto.spi.host.PlatformBehavior.current();
                }
                @Override public void setListener(@Nullable java.util.function.Consumer<org.glavo.oruto.spi.host.PlatformBehavior> listener) {}
            };

    /// Reports the selected output, platform behavior, and optional evdev rotary/remote capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.oruto.spi.host.PlatformBehaviorCapability.class) return type.cast(BEHAVIOR);
        if (type == DisplayTopologyCapability.class) return type.cast(loop.window);
        if (type == org.glavo.oruto.spi.controller.ControllerCapability.class) return type.cast(controllers);
        return null;
    }
    /// Claims the full display for a single window.
    @Override public WindowSurface createWindow(WindowDescriptor descriptor) {
        if (claimed || cleanup.isEmpty()) throw new IllegalStateException("KMS requires one window per host");
        claimed = true;
        return loop.window;
    }

    /// Runs all cleanup actions even if a prior release failed.
    private void release() {
        if (cleanup.isEmpty()) return;
        try { cleanup.pop().run(); } finally { release(); }
    }

    /// Restores scanout before destroying native resources and unregistering the safety hook.
    @Override public synchronized void close() {
        if (cleanup.isEmpty() || loop.stop(this::dispose)) return;
        dispose();
    }

    /// Runs after native dispatch has returned.
    private synchronized void dispose() {
        if (cleanup.isEmpty()) return;
        try {
            release();
        } finally {
            try { Runtime.getRuntime().removeShutdownHook(restore); }
            catch (IllegalStateException ignored) { /* Shutdown already started. */ }
        }
    }
}
