package org.glavo.oruto.app;

import org.jetbrains.annotations.NotNullByDefault;

/// Opt-in policy governing lazy CPU-to-GPU promotion and hysteresis-gated demotion back to CPU.
@NotNullByDefault
public enum HybridPresentationPolicy {
    /// Disabled (default): preserves explicit {@code --backend=auto|cpu|vulkan|d3d11|metal|gl} selection.
    DISABLED,
    /// Starts on pure CPU with zero GPU initialization and promotes cleanly once a heavy workload trigger fires.
    LAZY_PROMOTE,
    /// Same lazy promotion as {@link #LAZY_PROMOTE}, plus hysteresis-gated demotion back to CPU
    /// releasing GPU resources after sustained idle/light periods or hibernation.
    ADAPTIVE_HYBRID
}
