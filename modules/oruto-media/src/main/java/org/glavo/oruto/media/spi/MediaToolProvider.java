package org.glavo.oruto.media.spi;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.pipeline.AudioWaveform;
import org.glavo.oruto.media.pipeline.FrameExtractRequest;
import org.glavo.oruto.media.pipeline.MediaInfo;
import org.glavo.oruto.media.pipeline.TranscodeProgress;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.VideoExportSession;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pluggable SPI backing offline media probing, extraction, transcoding, and streaming frame-to-video export.
@NotNullByDefault
public interface MediaToolProvider {
    /// Unique all-lowercase provider identifier (for example, `"ffmpeg"`).
    String id();

    /// Selection priority (higher values are preferred; ties break by ascending {@link #id()}).
    int priority();

    /// Reports whether this provider's runtime tooling is installed and usable.
    MediaToolAvailability probeAvailability();

    /// Inspects container metadata and all streams synchronously on a worker thread.
    MediaInfo probe(MediaSource source, CancellationToken token) throws IOException;

    /// Extracts embedded cover artwork bytes, returning {@code null} when absent.
    @Nullable byte[] extractCoverArt(MediaSource source, CancellationToken token) throws IOException;

    /// Extracts decoded {@link PixelBuffer} frames matching {@code request}.
    @Unmodifiable List<PixelBuffer> extractFrames(FrameExtractRequest request, CancellationToken token) throws IOException;

    /// Computes normalized audio waveform peak buckets matching {@code request}.
    AudioWaveform extractWaveform(WaveformExtractRequest request, CancellationToken token) throws IOException;

    /// Transcodes or remuxes {@code request}, reporting incremental progress when {@code progressListener} is non-null.
    void transcode(TranscodeRequest request,
                   @Nullable Consumer<TranscodeProgress> progressListener,
                   CancellationToken token) throws IOException;

    /// Opens a streaming frame-to-video export session.
    VideoExportSession openVideoExport(VideoExportConfig config, CancellationToken token) throws IOException;
}
