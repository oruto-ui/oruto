package org.glavo.oruto.platform.web;

import org.jetbrains.annotations.NotNullByDefault;

/// Codec selection policy for software raster updates sent over the unified Opcode 1 protocol.
@NotNullByDefault
public enum WebRasterCompressionMode {
    /// Defaults to low-latency {@code PLANAR_LZ4} and switches large rects to {@code PLANAR_DEFLATE}
    /// when a viewer sustains low throughput or repeated ACK backlogs and advertises {@code deflateRaw}.
    AUTO,
    /// Always encodes compressible rects with {@code PLANAR_LZ4} for lowest CPU and decode latency.
    FAST,
    /// Always encodes compressible rects with {@code PLANAR_DEFLATE} when the viewer advertises
    /// {@code deflateRaw}, falling back to {@code PLANAR_LZ4} otherwise.
    COMPACT
}
