package org.glavo.oruto.media.pipeline;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.spi.MediaToolAvailability;
import org.glavo.oruto.media.spi.MediaToolProvider;
import org.glavo.oruto.media.spi.MediaToolRegistry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// High-level async facade implementing {@link MediaProbe}, {@link FrameExtractor}, and {@link MediaTranscoder}
/// on top of a pluggable {@link MediaToolProvider}.
@NotNullByDefault
public final class MediaPipeline implements MediaProbe, FrameExtractor, MediaTranscoder {
    /// Default shared virtual-thread executor used when callers do not supply a custom executor.
    private static final Executor DEFAULT_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    /// Backing provider performing offline media operations.
    private final MediaToolProvider provider;
    /// Executor running blocking provider calls off the UI writer thread.
    private final Executor executor;

    /// Wraps {@code provider} with the supplied background {@code executor}.
    private MediaPipeline(MediaToolProvider provider, Executor executor) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    /// Selects the highest-priority available {@link MediaToolProvider} using virtual threads,
    /// or returns {@code null} when no provider is available.
    public static @Nullable MediaPipeline createDefault() {
        @Nullable MediaToolProvider best = MediaToolRegistry.selectBest();
        return best == null ? null : of(best);
    }

    /// Wraps {@code provider} with the default virtual-thread executor.
    public static MediaPipeline of(MediaToolProvider provider) {
        return new MediaPipeline(provider, DEFAULT_EXECUTOR);
    }

    /// Wraps {@code provider} using {@code executor} for background execution.
    public static MediaPipeline of(MediaToolProvider provider, Executor executor) {
        return new MediaPipeline(provider, executor);
    }

    /// Wraps {@code provider} using {@code dispatchers.backgroundExecutor()}.
    public static MediaPipeline of(MediaToolProvider provider, TaskDispatchers dispatchers) {
        Objects.requireNonNull(dispatchers, "dispatchers");
        return new MediaPipeline(provider, dispatchers.backgroundExecutor());
    }

    /// Returns the backing provider.
    public MediaToolProvider provider() {
        return provider;
    }

    /// Probes the backing provider's availability and capabilities.
    public MediaToolAvailability availability() {
        return provider.probeAvailability();
    }

    /// Dispatches a throwing blocking task onto {@link #executor} and captures failures cleanly.
    private <T> CompletableFuture<T> runAsync(IOSupplier<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return task.get();
            } catch (IOException ex) {
                throw new CompletionException(ex);
            }
        }, executor);
    }

    @Override
    public CompletableFuture<MediaInfo> probe(MediaSource source, CancellationToken token) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(token, "token");
        return runAsync(() -> provider.probe(source, token));
    }

    @Override
    public CompletableFuture<@Nullable byte[]> extractCoverArt(MediaSource source, CancellationToken token) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(token, "token");
        return runAsync(() -> provider.extractCoverArt(source, token));
    }

    @Override
    public CompletableFuture<@Unmodifiable List<PixelBuffer>> extractFrames(FrameExtractRequest request,
                                                                            CancellationToken token) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        return runAsync(() -> provider.extractFrames(request, token));
    }

    @Override
    public CompletableFuture<AudioWaveform> extractWaveform(WaveformExtractRequest request, CancellationToken token) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        return runAsync(() -> provider.extractWaveform(request, token));
    }

    @Override
    public CompletableFuture<Void> transcode(TranscodeRequest request,
                                             @Nullable Consumer<TranscodeProgress> progressListener,
                                             CancellationToken token) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        return runAsync(() -> {
            provider.transcode(request, progressListener, token);
            return null;
        });
    }

    @Override
    public VideoExportSession openVideoExport(VideoExportConfig config, CancellationToken token) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(token, "token");
        return provider.openVideoExport(config, token);
    }

    /// Checked supplier helper for bridging IO exceptions into {@link CompletableFuture}.
    @FunctionalInterface
    @NotNullByDefault
    private interface IOSupplier<T> {
        T get() throws IOException;
    }
}
