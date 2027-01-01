package org.glavo.oruto.media.pipeline;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.glavo.oruto.base.CancellationToken;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Asynchronous transcoding/remuxing and streaming frame-to-video export contract.
@NotNullByDefault
public interface MediaTranscoder {
    /// Transcodes or remuxes {@code request} asynchronously, emitting optional progress snapshots.
    CompletableFuture<Void> transcode(TranscodeRequest request,
                                      @Nullable Consumer<TranscodeProgress> progressListener,
                                      CancellationToken token);

    /// Transcodes or remuxes {@code request} without progress callbacks or cancellation.
    default CompletableFuture<Void> transcode(TranscodeRequest request) {
        return transcode(request, null, CancellationToken.none());
    }

    /// Opens a streaming frame-to-video export session accepting live RGBA8/BGRA8 frames.
    VideoExportSession openVideoExport(VideoExportConfig config, CancellationToken token) throws IOException;

    /// Opens a streaming frame-to-video export session without cancellation.
    default VideoExportSession openVideoExport(VideoExportConfig config) throws IOException {
        return openVideoExport(config, CancellationToken.none());
    }
}
