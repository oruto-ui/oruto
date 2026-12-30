package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Depth testing and writing state for 3D render passes.
@NotNullByDefault
public record GPUDepthState(boolean testEnabled, boolean writeEnabled, GPUCompareOp compareOp) {
    /// Disables depth testing and depth writes.
    public static final GPUDepthState DISABLED = new GPUDepthState(false, false, GPUCompareOp.ALWAYS);
    /// Standard opaque depth test with writes enabled using {@link GPUCompareOp#LESS}.
    public static final GPUDepthState READ_WRITE_LESS = new GPUDepthState(true, true, GPUCompareOp.LESS);
    /// Translucent overlay depth test without depth writes using {@link GPUCompareOp#LESS_EQUAL}.
    public static final GPUDepthState READ_ONLY_LESS_EQUAL = new GPUDepthState(true, false, GPUCompareOp.LESS_EQUAL);

    /// Validates non-null comparison operator.
    public GPUDepthState {
        Objects.requireNonNull(compareOp);
    }
}
