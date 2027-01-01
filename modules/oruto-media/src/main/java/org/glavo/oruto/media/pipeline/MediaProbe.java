package org.glavo.oruto.media.pipeline;

import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.media.MediaSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Asynchronous container inspection and embedded cover-art extraction contract.
@NotNullByDefault
public interface MediaProbe {
    /// Inspects container metadata and all streams asynchronously.
    CompletableFuture<MediaInfo> probe(MediaSource source, CancellationToken token);

    /// Inspects container metadata without cancellation.
    default CompletableFuture<MediaInfo> probe(MediaSource source) {
        return probe(source, CancellationToken.none());
    }

    /// Extracts embedded cover artwork bytes asynchronously, yielding {@code null} when none is present.
    CompletableFuture<@Nullable byte[]> extractCoverArt(MediaSource source, CancellationToken token);

    /// Extracts embedded cover artwork bytes without cancellation.
    default CompletableFuture<@Nullable byte[]> extractCoverArt(MediaSource source) {
        return extractCoverArt(source, CancellationToken.none());
    }
}
