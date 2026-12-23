package cloud.oruto.gpu.metal;

import cloud.oruto.spi.gpu.*;
import java.lang.foreign.ValueLayout;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

/// Lazy discovery without loading frameworks during service enumeration.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MetalGpuHalProvider implements GpuHalProvider {
    /// Immutable runtime platform probe.
    private static final boolean SUPPORTED = isAvailable(System.getProperty("os.name"), ValueLayout.ADDRESS.byteSize());

    /// ServiceLoader entry point.
    public MetalGpuHalProvider() {}

    /// Platform and ABI gate independent of native access.
    public static boolean isAvailable(String osName, long pointerBytes) {
        return pointerBytes == 8 && osName.toLowerCase(Locale.ROOT).contains("mac");
    }

    /// Stable backend identifier.
    @Override public String id() { return "metal"; }
    /// Native rendering API.
    @Override public GpuBackendKind kind() { return GpuBackendKind.METAL; }
    /// Preferred on macOS.
    @Override public int priority() { return 100; }
    /// Checks only platform compatibility. Device creation can still fail on a GPU-less host.
    @Override public boolean isAvailable() { return SUPPORTED; }
    /// Defers all native calls until device creation.
    @Override public GpuHal create() { return new MetalGpuHal(); }
}
