package org.glavo.oruto.media.ffmpeg;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.ffmpeg.internal.BoundedTailBuffer;
import org.glavo.oruto.media.ffmpeg.internal.FFmpegCommandBuilder;
import org.glavo.oruto.media.ffmpeg.internal.FFmpegProgressParser;
import org.glavo.oruto.media.ffmpeg.internal.FFmpegVideoExportSession;
import org.glavo.oruto.media.ffmpeg.internal.FFprobeJSONParser;
import org.glavo.oruto.media.ffmpeg.internal.ProcessRunner;
import org.glavo.oruto.media.ffmpeg.internal.WaveformAccumulator;
import org.glavo.oruto.media.pipeline.AudioWaveform;
import org.glavo.oruto.media.pipeline.FrameExtractRequest;
import org.glavo.oruto.media.pipeline.MediaInfo;
import org.glavo.oruto.media.pipeline.MediaPipelineException;
import org.glavo.oruto.media.pipeline.MediaStreamInfo;
import org.glavo.oruto.media.pipeline.TranscodeProgress;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.VideoExportSession;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.glavo.oruto.media.spi.MediaToolAvailability;
import org.glavo.oruto.media.spi.MediaToolCapabilities;
import org.glavo.oruto.media.spi.MediaToolProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java, {@code Linker}-free {@link MediaToolProvider} invoking installed {@code ffmpeg} and {@code ffprobe}
/// binaries through {@link ProcessBuilder} with strict argument arrays and bounded diagnostic buffers.
@NotNullByDefault
public final class FFmpegMediaToolProvider implements MediaToolProvider {
    /// Canonical provider identifier.
    public static final String ID = "ffmpeg";
    /// Default provider priority (below future native hardware providers).
    public static final int PRIORITY = 100;
    /// Default sample rate used when decoding mono audio waveforms.
    private static final int WAVEFORM_SAMPLE_RATE = 8_000;
    /// Maximum embedded cover-art payload retained in memory (16 MiB).
    private static final int MAX_COVER_ART_BYTES = 16 * 1024 * 1024;

    /// Tool discovery and timeout configuration.
    private final FFmpegToolOptions options;

    /// Creates a provider using default environment and {@code PATH} discovery (required for {@link java.util.ServiceLoader}).
    public FFmpegMediaToolProvider() {
        this(FFmpegToolOptions.defaults());
    }

    /// Creates a provider with explicit executable overrides and timeouts.
    public FFmpegMediaToolProvider(FFmpegToolOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int priority() {
        return PRIORITY;
    }

    /// Returns the configured executable and timeout options.
    public FFmpegToolOptions options() {
        return options;
    }

    @Override
    public MediaToolAvailability probeAvailability() {
        @Nullable Path ffmpeg = options.resolveFFmpeg();
        @Nullable Path ffprobe = options.resolveFFprobe();
        if (ffmpeg == null || ffprobe == null) {
            return MediaToolAvailability.unavailable(
                    "Missing required executable(s): " + (ffmpeg == null ? "ffmpeg " : "") + (ffprobe == null ? "ffprobe" : ""));
        }
        try {
            @Nullable String version = queryVersion(ffmpeg);
            return new MediaToolAvailability(true, version, null, MediaToolCapabilities.ALL);
        } catch (IOException ex) {
            return MediaToolAvailability.unavailable("Failed to probe ffmpeg: " + ex.getMessage());
        }
    }

    /// Queries the first line of {@code ffmpeg -version}.
    private @Nullable String queryVersion(Path ffmpeg) throws IOException {
        var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
        var out = new ByteArrayOutputStream();
        int exit = ProcessRunner.run(List.of(ffmpeg.toString(), "-version"), null, stdout -> {
            byte[] buf = new byte[4096];
            int read;
            while ((read = stdout.read(buf)) >= 0) {
                if (out.size() < 4096) {
                    out.write(buf, 0, Math.min(read, 4096 - out.size()));
                }
            }
        }, CancellationToken.none(), options.shutdownGraceTimeout(), options.probeTimeout(), stderr);
        if (exit != 0) {
            throw new MediaPipelineException("ffmpeg -version exited with code " + exit, exit, stderr.asString());
        }
        String text = out.toString(StandardCharsets.UTF_8);
        int newline = text.indexOf('\n');
        String first = (newline >= 0 ? text.substring(0, newline) : text).trim();
        return first.isEmpty() ? null : first;
    }

    @Override
    public MediaInfo probe(MediaSource source, CancellationToken token) throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(token, "token");
        Path ffprobe = requireExecutable(options.resolveFFprobe(), "ffprobe");
        var command = FFmpegCommandBuilder.probe(ffprobe, source);
        var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
        var jsonBytes = new ByteArrayOutputStream();
        byte @Nullable [] stdin = source instanceof MediaSource.BytesSource bs ? bs.data() : null;
        int exit = ProcessRunner.run(command, stdin, stdout -> {
            byte[] buf = new byte[8192];
            int read;
            while ((read = stdout.read(buf)) >= 0) {
                if (jsonBytes.size() + read > FFprobeJSONParser.MAX_BYTES) {
                    throw new MediaPipelineException("ffprobe JSON output exceeds " + FFprobeJSONParser.MAX_BYTES + " bytes");
                }
                jsonBytes.write(buf, 0, read);
            }
        }, token, options.shutdownGraceTimeout(), null, stderr);
        if (exit != 0) {
            throw new MediaPipelineException("ffprobe failed with exit code " + exit, exit, stderr.asString());
        }
        return FFprobeJSONParser.parse(jsonBytes.toByteArray());
    }

    @Override
    public @Nullable byte[] extractCoverArt(MediaSource source, CancellationToken token) throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(token, "token");
        Path ffmpeg = requireExecutable(options.resolveFFmpeg(), "ffmpeg");
        var command = FFmpegCommandBuilder.extractCoverArt(ffmpeg, source);
        var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
        var out = new ByteArrayOutputStream();
        byte @Nullable [] stdin = source instanceof MediaSource.BytesSource bs ? bs.data() : null;
        int exit = ProcessRunner.run(command, stdin, stdout -> {
            byte[] buf = new byte[8192];
            int read;
            while ((read = stdout.read(buf)) >= 0) {
                if (out.size() + read > MAX_COVER_ART_BYTES) {
                    throw new MediaPipelineException("Cover art exceeds " + MAX_COVER_ART_BYTES + " bytes");
                }
                out.write(buf, 0, read);
            }
        }, token, options.shutdownGraceTimeout(), null, stderr);
        if (exit != 0 || out.size() == 0) {
            return null;
        }
        return out.toByteArray();
    }

    @Override
    public @Unmodifiable List<PixelBuffer> extractFrames(FrameExtractRequest request, CancellationToken token)
            throws IOException {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        Path ffmpeg = requireExecutable(options.resolveFFmpeg(), "ffmpeg");
        MediaInfo info = probe(request.source(), token);
        @Nullable MediaStreamInfo video = info.primaryVideoStream();
        if (video == null || video.width() <= 0 || video.height() <= 0) {
            throw new MediaPipelineException("Media source does not contain a video stream");
        }
        int[] dims = FFmpegCommandBuilder.computeTargetSize(
                video.width(), video.height(), request.maxWidth(), request.maxHeight(), false);
        int outW = dims[0];
        int outH = dims[1];
        long expectedLong = (long) outW * outH * 4L;
        if (expectedLong > Integer.MAX_VALUE - 8) {
            throw new MediaPipelineException("Decoded frame exceeds maximum array size: " + expectedLong);
        }
        int expectedBytes = (int) expectedLong;
        byte @Nullable [] stdin = request.source() instanceof MediaSource.BytesSource bs ? bs.data() : null;
        var frames = new ArrayList<PixelBuffer>(request.timestamps().size());
        try {
            for (Duration ts : request.timestamps()) {
                token.throwIfCancelled();
                var command = FFmpegCommandBuilder.extractFrame(
                        ffmpeg, request.source(), ts, outW, outH, request.exactSeek());
                var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
                byte[] pixels = new byte[expectedBytes];
                int[] readTotal = {0};
                int exit = ProcessRunner.run(command, stdin, stdout -> {
                    int offset = 0;
                    while (offset < expectedBytes) {
                        int n = stdout.read(pixels, offset, expectedBytes - offset);
                        if (n < 0) break;
                        offset += n;
                    }
                    readTotal[0] = offset;
                }, token, options.shutdownGraceTimeout(), null, stderr);
                if (exit != 0) {
                    throw new MediaPipelineException("ffmpeg frame extraction failed with exit code " + exit,
                            exit, stderr.asString());
                }
                if (readTotal[0] < expectedBytes) {
                    throw new MediaPipelineException(
                            "Incomplete raw frame from ffmpeg: got " + readTotal[0] + " of " + expectedBytes + " bytes",
                            exit, stderr.asString());
                }
                var buffer = PixelBuffer.allocateHeap(outW, outH, PixelFormat.RGBA8_UNORM,
                        AlphaMode.STRAIGHT, ColorSpace.SRGB);
                java.lang.foreign.MemorySegment.copy(pixels, 0, buffer.segment(),
                        java.lang.foreign.ValueLayout.JAVA_BYTE, 0L, expectedBytes);
                frames.add(buffer);
            }
            return List.copyOf(frames);
        } catch (IOException | RuntimeException failure) {
            for (var frame : frames) frame.close();
            throw failure;
        }
    }

    @Override
    public AudioWaveform extractWaveform(WaveformExtractRequest request, CancellationToken token) throws IOException {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        Path ffmpeg = requireExecutable(options.resolveFFmpeg(), "ffmpeg");
        MediaInfo info = probe(request.source(), token);
        @Nullable MediaStreamInfo audio = info.primaryAudioStream();
        if (audio == null) {
            throw new MediaPipelineException("Media source does not contain an audio stream");
        }
        Duration effectiveDuration = request.duration() != null ? request.duration()
                : request.startTime() != null && !info.duration().isZero()
                ? (info.duration().compareTo(request.startTime()) > 0
                    ? info.duration().minus(request.startTime()) : Duration.ZERO)
                : info.duration();
        long expectedSamples = !effectiveDuration.isZero()
                ? (long) Math.ceil(effectiveDuration.toNanos() * (WAVEFORM_SAMPLE_RATE / 1_000_000_000d)) : -1L;
        var accumulator = new WaveformAccumulator(request.bucketCount(), WAVEFORM_SAMPLE_RATE, expectedSamples);
        var command = FFmpegCommandBuilder.extractWaveform(ffmpeg, request, WAVEFORM_SAMPLE_RATE);
        var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
        byte @Nullable [] stdin = request.source() instanceof MediaSource.BytesSource bs ? bs.data() : null;
        int exit = ProcessRunner.run(command, stdin,
                stdout -> accumulator.consumeStream(stdout, token),
                token, options.shutdownGraceTimeout(), null, stderr);
        if (exit != 0) {
            throw new MediaPipelineException("ffmpeg waveform extraction failed with exit code " + exit,
                    exit, stderr.asString());
        }
        return accumulator.build(effectiveDuration, audio.channels());
    }

    @Override
    public void transcode(TranscodeRequest request,
                          @Nullable Consumer<TranscodeProgress> progressListener,
                          CancellationToken token) throws IOException {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(token, "token");
        Path ffmpeg = requireExecutable(options.resolveFFmpeg(), "ffmpeg");
        @Nullable Duration expectedDuration = request.duration();
        if (expectedDuration == null && progressListener != null) {
            try {
                Duration probed = probe(request.input(), token).duration();
                if (!probed.isZero()) {
                    expectedDuration = request.startTime() != null && probed.compareTo(request.startTime()) > 0
                            ? probed.minus(request.startTime()) : probed;
                }
            } catch (MediaPipelineException ignored) {
                // Proceed with indeterminate progress if pre-probe fails.
            }
        }
        var progressParser = new FFmpegProgressParser(expectedDuration);
        var command = FFmpegCommandBuilder.transcode(ffmpeg, request);
        var stderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
        byte @Nullable [] stdin = request.input() instanceof MediaSource.BytesSource bs ? bs.data() : null;
        int exit = ProcessRunner.run(command, stdin, stdout -> {
            try (var reader = new BufferedReader(new InputStreamReader(stdout, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    @Nullable var snapshot = progressParser.acceptLine(line);
                    if (snapshot != null && progressListener != null) {
                        progressListener.accept(snapshot);
                    }
                }
            }
        }, token, options.shutdownGraceTimeout(), null, stderr);
        if (exit != 0) {
            throw new MediaPipelineException("ffmpeg transcode failed with exit code " + exit,
                    exit, stderr.asString());
        }
    }

    @Override
    public VideoExportSession openVideoExport(VideoExportConfig config, CancellationToken token) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(token, "token");
        Path ffmpeg = requireExecutable(options.resolveFFmpeg(), "ffmpeg");
        return new FFmpegVideoExportSession(ffmpeg, config, token, options.shutdownGraceTimeout());
    }

    /// Returns the resolved executable or throws a descriptive {@link MediaPipelineException}.
    private static Path requireExecutable(@Nullable Path resolved, String name) throws MediaPipelineException {
        if (resolved == null) {
            throw new MediaPipelineException("Required executable '" + name + "' was not found");
        }
        return resolved;
    }
}
