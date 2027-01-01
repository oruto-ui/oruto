package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.ffmpeg.FFmpegMediaToolProvider;
import org.glavo.oruto.media.pipeline.FrameExtractRequest;
import org.glavo.oruto.media.pipeline.MediaPipeline;
import org.glavo.oruto.media.pipeline.MediaPreset;
import org.glavo.oruto.media.pipeline.TranscodeProgress;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// End-to-end integration tests auto-skipped when ffmpeg/ffprobe are not installed in the environment.
@NotNullByDefault
final class FFmpegIntegrationTest {
    /// Synthesizes a 1-second 64x64 red video via RawFrameSink, probes it, extracts a frame, and transcodes to GIF.
    @Test
    void exportProbeExtractAndTranscode(@TempDir Path tempDir) throws Exception {
        var provider = new FFmpegMediaToolProvider();
        Assumptions.assumeTrue(provider.probeAvailability().available(), "ffmpeg/ffprobe unavailable");
        var pipeline = MediaPipeline.of(provider);

        Path mp4 = tempDir.resolve("red.mp4");
        int w = 64, h = 64, fps = 10;
        var config = VideoExportConfig.builder(mp4, w, h, fps, MediaPreset.MP4_H264_AAC).overwrite(true).build();
        byte[] solidRed = new byte[w * h * 4];
        for (int i = 0; i < solidRed.length; i += 4) {
            solidRed[i] = (byte) 235;
            solidRed[i + 1] = 20;
            solidRed[i + 2] = 20;
            solidRed[i + 3] = (byte) 255;
        }
        var segment = MemorySegment.ofArray(solidRed);
        try (var session = pipeline.openVideoExport(config)) {
            var sink = session.asRawFrameSink();
            for (int f = 0; f < fps; f++) {
                sink.onFrame(f, w, h, w * 4, false, segment, null);
            }
            assertEquals(fps, session.writtenVideoFrames());
            session.finish();
        }
        assertTrue(Files.size(mp4) > 0L);

        var info = pipeline.probe(MediaSource.of(mp4)).join();
        var video = info.primaryVideoStream();
        assertNotNull(video);
        assertEquals(w, video.width());
        assertEquals(h, video.height());
        assertEquals("h264", video.codecName());
        assertTrue(info.duration().toMillis() >= 800L);

        var frames = pipeline.extractFrames(
                FrameExtractRequest.builder(MediaSource.of(mp4)).timestamps(Duration.ofMillis(200)).build()).join();
        assertEquals(1, frames.size());
        try (var frame = frames.getFirst()) {
            assertEquals(w, frame.width());
            assertEquals(h, frame.height());
            int centerOffset = (h / 2) * frame.strideBytes() + (w / 2) * 4;
            int r = Byte.toUnsignedInt(frame.segment().get(ValueLayout.JAVA_BYTE, centerOffset));
            int g = Byte.toUnsignedInt(frame.segment().get(ValueLayout.JAVA_BYTE, centerOffset + 1));
            int b = Byte.toUnsignedInt(frame.segment().get(ValueLayout.JAVA_BYTE, centerOffset + 2));
            assertTrue(r > 180 && g < 70 && b < 70, "Expected reddish pixel, got (" + r + "," + g + "," + b + ")");
        }

        Path gif = tempDir.resolve("red.gif");
        var progress = new ArrayList<TranscodeProgress>();
        pipeline.transcode(TranscodeRequest.builder(MediaSource.of(mp4), gif, MediaPreset.GIF_ANIMATED)
                .overwrite(true).build(), progress::add, org.glavo.oruto.base.CancellationToken.none()).join();
        assertTrue(Files.size(gif) > 0L);
        assertFalse(progress.isEmpty());
        double prev = 0d;
        for (var p : progress) {
            if (Double.isFinite(p.fraction())) {
                assertTrue(p.fraction() >= prev - 1e-6);
                prev = p.fraction();
            }
        }
    }

    /// Exports video plus synthesized sine PCM audio, verifies both streams, and extracts a non-zero waveform.
    @Test
    void exportWithAudioAndExtractWaveform(@TempDir Path tempDir) throws Exception {
        var provider = new FFmpegMediaToolProvider();
        Assumptions.assumeTrue(provider.probeAvailability().available(), "ffmpeg/ffprobe unavailable");
        var pipeline = MediaPipeline.of(provider);

        Path mp4 = tempDir.resolve("av.mp4");
        int w = 64, h = 64, fps = 10, sampleRate = 16_000, channels = 1;
        var config = VideoExportConfig.builder(mp4, w, h, fps, MediaPreset.MP4_H264_AAC)
                .audio(sampleRate, channels).overwrite(true).build();
        var segment = MemorySegment.ofArray(new byte[w * h * 4]);
        float[] pcm = new float[sampleRate];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (float) Math.sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 0.8f;
        }
        try (var session = pipeline.openVideoExport(config)) {
            for (int f = 0; f < fps; f++) {
                session.writeVideoFrame(segment, w * 4);
            }
            session.writeAudioPCM(pcm, pcm.length);
            session.finish();
        }
        var info = pipeline.probe(MediaSource.of(mp4)).join();
        assertNotNull(info.primaryVideoStream());
        assertNotNull(info.primaryAudioStream());

        var wave = pipeline.extractWaveform(WaveformExtractRequest.of(MediaSource.of(mp4), 32)).join();
        assertEquals(32, wave.bucketCount());
        float maxPeak = 0f;
        for (float v : wave.maxPeaks()) maxPeak = Math.max(maxPeak, v);
        assertTrue(maxPeak > 0.3f, "Expected audible waveform peak, got " + maxPeak);
    }
}
