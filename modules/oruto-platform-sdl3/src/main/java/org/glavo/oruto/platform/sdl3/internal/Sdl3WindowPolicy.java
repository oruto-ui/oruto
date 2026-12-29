package org.glavo.oruto.platform.sdl3.internal;

import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// SDL window flag and notification mappings.
@NotNullByDefault
public final class Sdl3WindowPolicy {
    /// Static mappings.
    private Sdl3WindowPolicy() {}

    /// SDL_FlashOperation, including cancellation.
    public static int flash(@Nullable AttentionUrgency urgency) {
        return urgency == null ? 0 : urgency == AttentionUrgency.CRITICAL ? 2 : 1;
    }

    /// Minimized windows may still carry the maximized or fullscreen flag.
    public static WindowState state(long flags) {
        if ((flags & WINDOW_MINIMIZED) != 0) return WindowState.MINIMIZED;
        if ((flags & WINDOW_FULLSCREEN) != 0) return WindowState.FULLSCREEN;
        return (flags & WINDOW_MAXIMIZED) != 0 ? WindowState.MAXIMIZED : WindowState.NORMAL;
    }
}
