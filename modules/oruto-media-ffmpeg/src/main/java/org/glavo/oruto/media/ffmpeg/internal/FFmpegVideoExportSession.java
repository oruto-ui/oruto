package org.glavo.oruto.media.ffmpeg.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.media.pipeline.MediaPipelineException;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.VideoExportSession;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Streaming {@link VideoExportSession} writing raw RGBA8 frames directly into {@code ffmpeg} {@code pipe:0}
/// with zero intermediate PNG temp files.
@NotNullByDefault
public final class FFmpegVideoExportSession implements VideoExportSession {
    /// Resolved {@code ffmpeg} executable path.
    private final Path ffmpeg;
    /// Export configuration.
    private final VideoExportConfig config;
    /// Cooperative cancellation token monitored across writes and shutdown.
    private final CancellationToken token;
    /// Grace timeout before forcing subprocess kill on cancel.
    private final Duration shutdownGraceTimeout;
    /// Active {@code ffmpeg} video encoder process.
    private final Process process;
    /// Buffered stdin pipe receiving raw RGBA8 video frames.
    private final OutputStream stdin;
    /// Bounded diagnostic output tail.
    private final BoundedTailBuffer stderrTail = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
    /// Drainer draining stderr concurrently to prevent pipe deadlocks.
    private final Thread stderrDrainer;
    /// Drainer discarding any unexpected stdout bytes.
    private final Thread stdoutDrainer;
    /// Watcher terminating the encoder promptly when {@link #token} is cancelled.
    private final Thread cancelWatcher;
    /// Reused row/frame conversion buffer for strided or BGRA8 frames.
    private final byte[] frameBytes;
    /// Optional temporary encoded video file used only when {@code config.hasAudio()} requires final muxing.
    private final @Nullable Path tempVideoFile;
    /// Optional temporary raw `f32le` PCM sidecar file used only when {@code config.hasAudio()} is enabled.
    private final @Nullable Path tempAudioFile;
    /// Stream appending interleaved float PCM samples when {@link #tempAudioFile} is active.
    private final @Nullable OutputStream audioOut;
    /// Reused scratch buffer converting float PCM samples to little-endian bytes.
    private byte @Nullable [] pcmScratch;
    /// Marks session completion or cancellation.
    private final AtomicBoolean closed = new AtomicBoolean();
    /// Whether {@link #finish()} completed successfully.
    private final AtomicBoolean finished = new AtomicBoolean();
    /// Count of successfully written video frames.
    private long writtenFrames;

    /// Spawns {@code ffmpeg} ready to consume raw RGBA8 frames on {@code pipe:0}.
    public FFmpegVideoExportSession(Path ffmpeg, VideoExportConfig config, CancellationToken token,
                                    Duration shutdownGraceTimeout) throws IOException {
        token.throwIfCancelled();
        this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
        this.config = Objects.requireNonNull(config, "config");
        this.token = Objects.requireNonNull(token, "token");
        this.shutdownGraceTimeout = Objects.requireNonNull(shutdownGraceTimeout, "shutdownGraceTimeout");
        long frameSizeLong = (long) config.width() * config.height() * 4L;
        if (frameSizeLong > Integer.MAX_VALUE - 8) {
            throw new IllegalArgumentException("Frame size exceeds maximum array capacity: " + frameSizeLong);
        }
        this.frameBytes = new byte[(int) frameSizeLong];

        @Nullable Path tmpVideo = null;
        @Nullable Path tmpAudio = null;
        @Nullable OutputStream tmpAudioOut = null;
        Path targetOutput = config.output();
        if (config.hasAudio()) {
            String ext = "." + config.preset().defaultExtension();
            tmpVideo = Files.createTempFile("oruto-export-video-", ext);
            try {
                tmpAudio = Files.createTempFile("oruto-export-audio-", ".f32");
                tmpAudioOut = Files.newOutputStream(tmpAudio);
            } catch (IOException | RuntimeException failure) {
                deleteQuietly(tmpAudio);
                deleteQuietly(tmpVideo);
                throw failure;
            }
            targetOutput = tmpVideo;
        }
        this.tempVideoFile = tmpVideo;
        this.tempAudioFile = tmpAudio;
        this.audioOut = tmpAudioOut;

        List<String> command = FFmpegCommandBuilder.videoExport(ffmpeg,
                config.hasAudio() ? withOverwrite(config) : config, targetOutput);
        try {
            this.process = new ProcessBuilder(command).start();
        } catch (IOException | RuntimeException failure) {
            cleanupAudioTemp();
            deleteQuietly(tempVideoFile);
            throw failure;
        }
        this.stdin = process.getOutputStream();
        this.stderrDrainer = ProcessRunner.startStderrDrainer(process.getErrorStream(), stderrTail);
        this.stdoutDrainer = Thread.ofVirtual().name("oruto-ffmpeg-export-out").start(() -> {
            byte[] discard = new byte[4096];
            try (InputStream in = process.getInputStream()) {
                while (in.read(discard) >= 0) {
                    // Drain stdout so full OS pipes cannot block ffmpeg.
                }
            } catch (IOException ignored) {
                // Closed on process exit.
            }
        });
        this.cancelWatcher = Thread.ofVirtual().name("oruto-ffmpeg-export-watch").start(() -> {
            while (!closed.get() && process.isAlive()) {
                if (token.isCancelled()) {
                    cancel();
                    return;
                }
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        });
    }

    /// Creates a copy of {@code config} allowing overwrite of the freshly created temporary video file.
    private static VideoExportConfig withOverwrite(VideoExportConfig config) {
        return new VideoExportConfig(config.output(), config.width(), config.height(), config.frameRate(),
                config.preset(), config.hasAudio(), config.audioSampleRate(), config.audioChannels(), true);
    }

    @Override
    public synchronized void writeVideoFrame(PixelBuffer frame) throws IOException {
        Objects.requireNonNull(frame, "frame");
        if (frame.width() != config.width() || frame.height() != config.height()) {
            throw new IllegalArgumentException("Expected frame " + config.width() + "x" + config.height()
                    + ", got " + frame.width() + "x" + frame.height());
        }
        boolean bgra = switch (frame.pixelFormat()) {
            case RGBA8_UNORM -> false;
            case BGRA8_UNORM -> true;
            default -> throw new IllegalArgumentException(
                    "VideoExportSession supports RGBA8_UNORM and BGRA8_UNORM, got " + frame.pixelFormat());
        };
        writeVideoFrame(frame.segment(), frame.strideBytes(), bgra);
    }

    @Override
    public synchronized void writeVideoFrame(MemorySegment rgbaPixels, int strideBytes) throws IOException {
        writeVideoFrame(rgbaPixels, strideBytes, false);
    }

    @Override
    public synchronized void writeVideoFrame(MemorySegment pixels, int strideBytes, boolean bgraOrder) throws IOException {
        Objects.requireNonNull(pixels, "pixels");
        token.throwIfCancelled();
        if (closed.get()) throw new IllegalStateException("VideoExportSession is already closed");
        int w = config.width();
        int h = config.height();
        int minRowBytes = w * 4;
        if (strideBytes < minRowBytes) {
            throw new IllegalArgumentException("strideBytes must be >= " + minRowBytes + ", got " + strideBytes);
        }
        long requiredBytes = (long) (h - 1) * strideBytes + minRowBytes;
        if (pixels.byteSize() < requiredBytes) {
            throw new IllegalArgumentException("Pixel segment too small: " + pixels.byteSize() + " < " + requiredBytes);
        }
        if (strideBytes == minRowBytes && !bgraOrder) {
            MemorySegment.copy(pixels, ValueLayout.JAVA_BYTE, 0L, frameBytes, 0, frameBytes.length);
        } else {
            int dst = 0;
            for (int y = 0; y < h; y++) {
                long rowOffset = (long) y * strideBytes;
                MemorySegment.copy(pixels, ValueLayout.JAVA_BYTE, rowOffset, frameBytes, dst, minRowBytes);
                if (bgraOrder) {
                    for (int i = dst; i < dst + minRowBytes; i += 4) {
                        byte b = frameBytes[i];
                        frameBytes[i] = frameBytes[i + 2];
                        frameBytes[i + 2] = b;
                    }
                }
                dst += minRowBytes;
            }
        }
        try {
            stdin.write(frameBytes);
        } catch (IOException ex) {
            if (token.isCancelled()) throw new OperationCancelledException();
            throw new MediaPipelineException("Failed writing video frame to ffmpeg", -1, stderrTail.asString(), ex);
        }
        writtenFrames++;
    }

    @Override
    public synchronized void writeAudioPCM(float[] interleavedSamples, int frameCount) throws IOException {
        Objects.requireNonNull(interleavedSamples, "interleavedSamples");
        token.throwIfCancelled();
        if (closed.get()) throw new IllegalStateException("VideoExportSession is already closed");
        if (!config.hasAudio() || audioOut == null) {
            throw new IllegalStateException("Audio export is not enabled for this session");
        }
        if (frameCount < 0) throw new IllegalArgumentException("frameCount must be >= 0");
        int sampleCount = Math.multiplyExact(frameCount, config.audioChannels());
        if (interleavedSamples.length < sampleCount) {
            throw new IllegalArgumentException("Expected at least " + sampleCount + " samples, got "
                    + interleavedSamples.length);
        }
        if (sampleCount == 0) return;
        int byteCount = Math.multiplyExact(sampleCount, 4);
        if (pcmScratch == null || pcmScratch.length < byteCount) {
            pcmScratch = new byte[byteCount];
        }
        byte[] out = pcmScratch;
        for (int i = 0; i < sampleCount; i++) {
            float sample = Float.isFinite(interleavedSamples[i])
                    ? Math.clamp(interleavedSamples[i], -1f, 1f) : 0f;
            int bits = Float.floatToRawIntBits(sample);
            int p = i * 4;
            out[p] = (byte) bits;
            out[p + 1] = (byte) (bits >>> 8);
            out[p + 2] = (byte) (bits >>> 16);
            out[p + 3] = (byte) (bits >>> 24);
        }
        audioOut.write(out, 0, byteCount);
    }

    @Override
    public synchronized void finish() throws IOException {
        if (finished.get()) return;
        if (!closed.compareAndSet(false, true)) {
            throw new IllegalStateException("VideoExportSession was already cancelled");
        }
        cancelWatcher.interrupt();
        try {
            try {
                stdin.flush();
            } catch (IOException ignored) {
                // Process may have failed while reading final frames.
            }
            try {
                stdin.close();
            } catch (IOException ignored) {
                // Best-effort close to signal EOF.
            }
            int exitCode;
            try {
                exitCode = process.waitFor();
            } catch (InterruptedException ex) {
                ProcessRunner.terminateProcess(process, shutdownGraceTimeout);
                Thread.currentThread().interrupt();
                throw new MediaPipelineException("Interrupted waiting for ffmpeg export", -1, stderrTail.asString(), ex);
            }
            ProcessRunner.joinQuietly(stderrDrainer, 2_000L);
            ProcessRunner.joinQuietly(stdoutDrainer, 2_000L);
            if (token.isCancelled()) {
                throw new OperationCancelledException();
            }
            if (exitCode != 0) {
                throw new MediaPipelineException("ffmpeg export failed with exit code " + exitCode,
                        exitCode, stderrTail.asString());
            }
            if (config.hasAudio() && tempVideoFile != null && tempAudioFile != null && audioOut != null) {
                audioOut.close();
                var muxStderr = new BoundedTailBuffer(BoundedTailBuffer.DEFAULT_CAPACITY);
                var muxCmd = FFmpegCommandBuilder.muxVideoAndPCM(ffmpeg, tempVideoFile, tempAudioFile, config);
                int muxExit = ProcessRunner.run(muxCmd, null, stdout -> {
                    byte[] discard = new byte[4096];
                    while (stdout.read(discard) >= 0) {
                        // Discard stdout.
                    }
                }, token, shutdownGraceTimeout, null, muxStderr);
                if (muxExit != 0) {
                    throw new MediaPipelineException("ffmpeg audio mux failed with exit code " + muxExit,
                            muxExit, muxStderr.asString());
                }
            }
            finished.set(true);
        } finally {
            cleanupAudioTemp();
            deleteQuietly(tempVideoFile);
        }
    }

    @Override
    public void cancel() {
        if (!closed.compareAndSet(false, true)) return;
        cancelWatcher.interrupt();
        try {
            stdin.close();
        } catch (IOException ignored) {
            // Best-effort shutdown.
        }
        ProcessRunner.terminateProcess(process, shutdownGraceTimeout);
        ProcessRunner.joinQuietly(stderrDrainer, 2_000L);
        ProcessRunner.joinQuietly(stdoutDrainer, 2_000L);
        cleanupAudioTemp();
        deleteQuietly(tempVideoFile);
    }

    @Override
    public synchronized long writtenVideoFrames() {
        return writtenFrames;
    }

    private void cleanupAudioTemp() {
        if (audioOut != null) {
            try {
                audioOut.close();
            } catch (IOException ignored) {
                // Best-effort cleanup.
            }
        }
        deleteQuietly(tempAudioFile);
    }

    private static void deleteQuietly(@Nullable Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}
