package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.ffmpeg.internal.FFmpegCommandBuilder;
import org.glavo.oruto.media.pipeline.MediaPreset;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies deterministic shell-free ProcessBuilder argument lists for all sources and presets.
@NotNullByDefault
final class FFmpegCommandBuilderTest {
    /// Checks probe argument lists for FileSource, URISource with headers, and BytesSource.
    @Test
    void buildsProbeCommandsAndBlocksHeaderInjection() {
        Path ffprobe = Path.of("ffprobe");
        var fileCmd = FFmpegCommandBuilder.probe(ffprobe, MediaSource.of(Path.of("a b/video & clip.mp4")));
        assertEquals(List.of("ffprobe", "-v", "error", "-print_format", "json", "-show_format", "-show_streams",
                "-i", Path.of("a b/video & clip.mp4").toString()), fileCmd);

        var uriCmd = FFmpegCommandBuilder.probe(ffprobe,
                MediaSource.of(URI.create("https://example.com/v.mp4"), Map.of("Authorization", "Bearer tok")));
        assertTrue(uriCmd.contains("-headers"));
        assertTrue(uriCmd.contains("Authorization: Bearer tok\r\n"));
        assertTrue(uriCmd.contains("https://example.com/v.mp4"));

        var bytesCmd = FFmpegCommandBuilder.probe(ffprobe, MediaSource.ofBytes(new byte[]{1, 2, 3}, "video/mp4"));
        assertEquals("pipe:0", bytesCmd.getLast());

        assertThrows(IllegalArgumentException.class, () -> FFmpegCommandBuilder.probe(ffprobe,
                MediaSource.of(URI.create("https://example.com/v.mp4"), Map.of("X-Bad", "a\r\nInjected: b"))));
    }

    /// Checks fast vs exact seek placement and RGBA8 rawvideo frame extraction arguments.
    @Test
    void buildsFrameAndWaveformCommands() {
        Path ffmpeg = Path.of("ffmpeg");
        var src = MediaSource.of(Path.of("input.mp4"));

        var fast = FFmpegCommandBuilder.extractFrame(ffmpeg, src, Duration.ofMillis(2500), 320, 180, false);
        assertTrue(fast.indexOf("-ss") < fast.indexOf("-i"));
        assertTrue(fast.contains("scale=320:180"));
        assertTrue(fast.contains("rgba"));
        assertEquals("pipe:1", fast.getLast());

        var exact = FFmpegCommandBuilder.extractFrame(ffmpeg, src, Duration.ofMillis(2500), 320, 180, true);
        assertTrue(exact.indexOf("-ss") > exact.indexOf("-i"));

        var wave = FFmpegCommandBuilder.extractWaveform(ffmpeg,
                new WaveformExtractRequest(src, 128, Duration.ofSeconds(1), Duration.ofSeconds(5)), 8_000);
        assertTrue(wave.contains("f32le"));
        assertTrue(wave.contains("8000"));
        assertTrue(wave.contains("1"));
        assertTrue(wave.contains("5"));
    }

    /// Checks aspect-preserving target dimensions with and without even-dimension rounding.
    @Test
    void computesAspectPreservingTargetSizes() {
        assertArrayEquals(new int[]{320, 180}, FFmpegCommandBuilder.computeTargetSize(1920, 1080, 320, 320, false));
        assertArrayEquals(new int[]{100, 50}, FFmpegCommandBuilder.computeTargetSize(100, 50, 400, 400, false));
        assertArrayEquals(new int[]{160, 90}, FFmpegCommandBuilder.computeTargetSize(1920, 1080, 0, 90, false));
        assertArrayEquals(new int[]{64, 64}, FFmpegCommandBuilder.computeTargetSize(65, 65, 65, 65, true));
    }

    /// Checks all MediaPreset transcode flags and streaming video export flags.
    @Test
    void buildsTranscodeAndExportCommandsForAllPresets() {
        Path ffmpeg = Path.of("ffmpeg");
        var input = MediaSource.of(Path.of("in.mkv"));
        for (MediaPreset preset : MediaPreset.values()) {
            Path out = Path.of("out." + preset.defaultExtension());
            var req = TranscodeRequest.builder(input, out, preset)
                    .startTime(Duration.ofSeconds(2))
                    .duration(Duration.ofSeconds(10))
                    .maxSize(1280, 720)
                    .videoBitrateKbps(preset.isAudioOnly() ? null : 2500)
                    .audioBitrateKbps(preset == MediaPreset.GIF_ANIMATED ? null : 128)
                    .overwrite(true)
                    .build();
            var cmd = FFmpegCommandBuilder.transcode(ffmpeg, req);
            assertEquals("-y", cmd.get(1));
            assertTrue(cmd.contains("-progress"));
            assertTrue(cmd.contains("pipe:1"));
            assertEquals(out.toString(), cmd.getLast());
            if (preset.isAudioOnly()) {
                assertTrue(cmd.contains("-vn"));
            }
        }

        var exportCfg = VideoExportConfig.builder(Path.of("cap.mp4"), 640, 360, 30.0, MediaPreset.MP4_H264_AAC)
                .overwrite(true)
                .build();
        var exportCmd = FFmpegCommandBuilder.videoExport(ffmpeg, exportCfg, exportCfg.output());
        assertTrue(exportCmd.contains("rawvideo"));
        assertTrue(exportCmd.contains("rgba"));
        assertTrue(exportCmd.contains("640x360"));
        assertTrue(exportCmd.contains("30"));
        assertTrue(exportCmd.contains("pipe:0"));
        assertEquals("cap.mp4", exportCmd.getLast());

        var audioCfg = VideoExportConfig.builder(Path.of("cap.mp4"), 640, 360, 30.0, MediaPreset.MP4_H264_AAC)
                .audio(48_000, 2).overwrite(true).build();
        var muxCmd = FFmpegCommandBuilder.muxVideoAndPCM(ffmpeg, Path.of("v.mp4"), Path.of("a.f32"), audioCfg);
        assertTrue(muxCmd.contains("copy"));
        assertTrue(muxCmd.contains("aac"));
        assertTrue(muxCmd.contains("f32le"));
    }
}
