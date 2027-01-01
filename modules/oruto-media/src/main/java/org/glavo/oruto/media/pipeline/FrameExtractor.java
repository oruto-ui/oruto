package org.glavo.oruto.media.pipeline;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.PixelBuffer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Asynchronous decoded video frame and audio waveform peak extraction contract.
@NotNullByDefault
public interface FrameExtractor {
    /// Extracts one or more decoded {@link PixelBuffer} frames matching {@code request}.
    CompletableFuture<@Unmodifiable List<PixelBuffer>> extractFrames(FrameExtractRequest request,
                                                                     CancellationToken token);

    /// Extracts decoded frames without cancellation.
    default CompletableFuture<@Unmodifiable List<PixelBuffer>> extractFrames(FrameExtractRequest request) {
        return extractFrames(request, CancellationToken.none());
    }

    /// Computes normalized audio waveform peak buckets matching {@code request}.
    CompletableFuture<AudioWaveform> extractWaveform(WaveformExtractRequest request, CancellationToken token);

    /// Computes normalized audio waveform peaks without cancellation.
    default CompletableFuture<AudioWaveform> extractWaveform(WaveformExtractRequest request) {
        return extractWaveform(request, CancellationToken.none());
    }
}
