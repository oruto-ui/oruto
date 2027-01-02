package org.glavo.oruto.render.cpu.internal.kernel;

import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Discovers and caches the highest-priority {@link TileKernelProvider}, honoring the
/// {@code -Doruto.cpu.simd=false} runtime kill switch for deterministic A/B benchmarking.
@NotNullByDefault
public final class TileKernels {
    /// Highest-priority non-scalar provider discovered on the module path, or {@code null}.
    private static final @Nullable TileKernelProvider ACCELERATED = discoverAccelerated();

    /// Static utility container only.
    private TileKernels() {}

    /// Loads optional kernel providers with a constant {@link Class} literal for AOT compatibility.
    private static @Nullable TileKernelProvider discoverAccelerated() {
        TileKernelProvider best = null;
        for (var provider : ServiceLoader.load(TileKernelProvider.class)) {
            if (provider.priority() > (best == null ? 0 : best.priority())) {
                best = provider;
            }
        }
        return best;
    }

    /// Returns whether SIMD acceleration is currently enabled (not killed by {@code -Doruto.cpu.simd=false}).
    public static boolean isSIMDEnabled() {
        return !"false".equalsIgnoreCase(System.getProperty("oruto.cpu.simd"));
    }

    /// Returns whether an accelerated non-scalar provider is loaded and enabled.
    public static boolean isSIMDActive() {
        return ACCELERATED != null && isSIMDEnabled();
    }

    /// Returns the portable scalar reference implementation.
    public static TileKernelProvider scalar() {
        return ScalarTileKernelProvider.INSTANCE;
    }

    /// Returns the highest-priority discovered accelerated provider, or {@code null} when absent.
    public static @Nullable TileKernelProvider accelerated() {
        return ACCELERATED;
    }

    /// Returns the currently active kernel provider, honoring {@code -Doruto.cpu.simd=false}.
    public static TileKernelProvider active() {
        return (ACCELERATED != null && isSIMDEnabled()) ? ACCELERATED : ScalarTileKernelProvider.INSTANCE;
    }

    /// Returns the name of the currently active kernel provider.
    public static String activeProviderName() {
        return active().name();
    }
}
