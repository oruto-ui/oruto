package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Depth testing and writing state for 3D render passes.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuDepthState(boolean testEnabled, boolean writeEnabled, GpuCompareOp compareOp) {
    /// Disables depth testing and depth writes.
    public static final GpuDepthState DISABLED = new GpuDepthState(false, false, GpuCompareOp.ALWAYS);
    /// Standard opaque depth test with writes enabled using {@link GpuCompareOp#LESS}.
    public static final GpuDepthState READ_WRITE_LESS = new GpuDepthState(true, true, GpuCompareOp.LESS);
    /// Translucent overlay depth test without depth writes using {@link GpuCompareOp#LESS_EQUAL}.
    public static final GpuDepthState READ_ONLY_LESS_EQUAL = new GpuDepthState(true, false, GpuCompareOp.LESS_EQUAL);

    /// Validates non-null comparison operator.
    public GpuDepthState {
        Objects.requireNonNull(compareOp);
    }
}
