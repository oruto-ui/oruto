package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.surface.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Browser-local input and application ownership shared by both threading policies.
@NotNullByDefault
final class WebTab {
    /// Stable remote input identities until contact ends.
    final Map<Integer, Integer> pointers = new HashMap<>();
    /// Gesture captures requiring cancellation on disconnect.
    private final Map<Integer, Capture> captures = new HashMap<>();
    /// Clipboard shared with the window session.
    final WebClipboard clipboard;
    /// Input stream for this session.
    final WebControllers pads;
    /// Surface joined by this tab, if already available.
    @Nullable WebWindowSurface window;
    /// Application resources owned by an independent tab.
    @Nullable AutoCloseable scope;
    /// Client OS behavior reported by this peer's `client_caps`, if provided.
    @Nullable PlatformBehavior clientBehavior;

    /// Associates a tab with its clipboard before the window opens.
    WebTab(WebClipboard clipboard, WebControllers pads) { this.clipboard = clipboard; this.pads = pads; }

    /// Pending pointer capture tied to its owning surface so closing a popup drops stale cancellation callbacks.
    @NotNullByDefault
    private record Capture(WebSurface surface, Runnable cancel) {}

    /// Cancels unfinished remote gestures without affecting native pointers.
    void track(WebSurface surface, HostPointerEvent event) {
        int id = event.pointerId();
        switch (event.action()) {
            case DOWN -> captures.put(id, new Capture(surface, () -> {
                if (surface.closed()) return;
                @Nullable var current = surface.currentListener();
                if (current == null) return;
                current.onPointerEvent(new HostPointerEvent(id, event.kind(),
                        HostPointerAction.CANCEL, event.logicalX(), event.logicalY(), 0, 0, 0, 0, 0, surface.host.nanoTime()));
            }));
            case CANCEL -> captures.remove(id);
            case UP -> { if (event.buttonsMask() == 0) captures.remove(id); }
            default -> {}
        }
    }

    /// Drops cancellation callbacks for retired windows or popups.
    void release(WebSurface surface) {
        captures.values().removeIf(c -> c.surface() == surface);
    }

    /// Listeners may close surfaces while handling cancellation.
    void cancelCaptures() {
        for (var capture : List.copyOf(captures.values())) capture.cancel().run();
        captures.clear();
    }
}
