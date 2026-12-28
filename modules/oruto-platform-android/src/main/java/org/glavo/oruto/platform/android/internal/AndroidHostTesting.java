package org.glavo.oruto.platform.android.internal;

import java.util.function.Supplier;
import org.glavo.oruto.spi.font.SystemFontProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Thread-local injection seam allowing desktop tests to supply fake native ops and fonts
/// without leaking test types into the public module API.
@NotNullByDefault
public final class AndroidHostTesting {
    /// Active native ops override for the current thread.
    private static final ThreadLocal<@Nullable AndroidNativeOps> NATIVE_OPS = new ThreadLocal<>();
    /// Active font provider override for the current thread.
    private static final ThreadLocal<@Nullable SystemFontProvider> FONT_PROVIDER = new ThreadLocal<>();

    /// Static utility only.
    private AndroidHostTesting() {}

    /// Runs [action] with temporary thread-local native operations and optional font provider overrides.
    public static <T> T withOverrides(AndroidNativeOps ops, @Nullable SystemFontProvider fonts, Supplier<T> action) {
        @Nullable var prevOps = NATIVE_OPS.get();
        @Nullable var prevFonts = FONT_PROVIDER.get();
        NATIVE_OPS.set(ops);
        FONT_PROVIDER.set(fonts);
        try {
            return action.get();
        } finally {
            if (prevOps == null) NATIVE_OPS.remove();
            else NATIVE_OPS.set(prevOps);
            if (prevFonts == null) FONT_PROVIDER.remove();
            else FONT_PROVIDER.set(prevFonts);
        }
    }

    /// Returns the thread-local native operations override, or null in production.
    public static @Nullable AndroidNativeOps currentNativeOps() {
        return NATIVE_OPS.get();
    }

    /// Returns the thread-local font provider override, or null in production.
    public static @Nullable SystemFontProvider currentFontProvider() {
        return FONT_PROVIDER.get();
    }
}
