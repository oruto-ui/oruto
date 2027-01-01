package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.media.MediaTrackKind;
import org.glavo.oruto.media.ffmpeg.internal.FFprobeJSONParser;
import org.glavo.oruto.media.pipeline.MediaInfo;
import org.glavo.oruto.media.pipeline.MediaPipelineException;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies strict pure-Java JSON parsing for ffprobe container/stream outputs and hostile inputs.
@NotNullByDefault
final class FFprobeJSONParserTest {
    /// Parses a representative SDR H.264/AAC MP4 probe output.
    @Test
    void parsesSdrMp4() throws Exception {
        String json = """
                {
                  "streams": [
                    {
                      "index": 0,
                      "codec_type": "video",
                      "codec_name": "h264",
                      "codec_long_name": "H.264 / AVC",
                      "width": 1920,
                      "height": 1080,
                      "pix_fmt": "yuv420p",
                      "r_frame_rate": "30000/1001",
                      "avg_frame_rate": "30000/1001",
                      "bit_rate": "4200000",
                      "color_primaries": "bt709",
                      "color_transfer": "bt709",
                      "color_space": "bt709",
                      "color_range": "tv",
                      "disposition": { "default": 1, "attached_pic": 0 },
                      "tags": { "language": "und", "title": "Main Video" }
                    },
                    {
                      "index": 1,
                      "codec_type": "audio",
                      "codec_name": "aac",
                      "sample_rate": "48000",
                      "channels": 2,
                      "channel_layout": "stereo",
                      "bit_rate": "192000",
                      "disposition": { "default": 1, "attached_pic": 0 },
                      "tags": { "language": "eng" }
                    }
                  ],
                  "format": {
                    "format_name": "mov,mp4,m4a,3gp,3g2,mj2",
                    "duration": "12.500000",
                    "size": "6875000",
                    "bit_rate": "4400000",
                    "tags": { "title": "Sample Clip", "artist": "Oruto" }
                  }
                }
                """;
        MediaInfo info = FFprobeJSONParser.parse(json);
        assertEquals("mov,mp4,m4a,3gp,3g2,mj2", info.containerFormat());
        assertEquals(Duration.ofMillis(12_500), info.duration());
        assertEquals(6_875_000L, info.fileSizeBytes());
        assertEquals("Sample Clip", info.metadata().get("title"));
        assertFalse(info.hasCoverArt());

        var video = info.primaryVideoStream();
        assertNotNull(video);
        assertEquals(MediaTrackKind.VIDEO, video.kind());
        assertEquals("h264", video.codecName());
        assertEquals(1920, video.width());
        assertEquals(1080, video.height());
        assertEquals(29.97, video.frameRate(), 0.01);
        assertNotNull(video.colorInfo());
        assertFalse(video.colorInfo().hdr());
        assertFalse(video.colorInfo().fullRange());

        var audio = info.primaryAudioStream();
        assertNotNull(audio);
        assertEquals("aac", audio.codecName());
        assertEquals(48_000, audio.sampleRate());
        assertEquals(2, audio.channels());
        assertEquals("stereo", audio.channelLayout());
    }

    /// Detects HDR10 metadata (BT.2020 + SMPTE 2084 PQ) and full-range color signaling.
    @Test
    void parsesHdr10Hevc() throws Exception {
        String json = """
                {
                  "streams": [
                    {
                      "index": 0,
                      "codec_type": "video",
                      "codec_name": "hevc",
                      "width": 3840,
                      "height": 2160,
                      "pix_fmt": "yuv420p10le",
                      "r_frame_rate": "60/1",
                      "avg_frame_rate": "0/0",
                      "color_primaries": "bt2020",
                      "color_transfer": "smpte2084",
                      "color_space": "bt2020nc",
                      "color_range": "pc",
                      "disposition": { "default": 1 }
                    }
                  ],
                  "format": { "format_name": "matroska,webm", "duration": "2.0" }
                }
                """;
        var video = FFprobeJSONParser.parse(json).primaryVideoStream();
        assertNotNull(video);
        assertEquals("hevc", video.codecName());
        assertEquals(60.0, video.frameRate(), 0.001);
        assertNotNull(video.colorInfo());
        assertTrue(video.colorInfo().hdr());
        assertTrue(video.colorInfo().fullRange());
    }

    /// Recognizes attached cover artwork in FLAC files without mistaking it for the primary video stream.
    @Test
    void parsesFlacWithAttachedPicture() throws Exception {
        String json = """
                {
                  "streams": [
                    {
                      "index": 0,
                      "codec_type": "audio",
                      "codec_name": "flac",
                      "sample_rate": "96000",
                      "channels": 2,
                      "disposition": { "default": 1 }
                    },
                    {
                      "index": 1,
                      "codec_type": "video",
                      "codec_name": "mjpeg",
                      "width": 600,
                      "height": 600,
                      "disposition": { "default": 0, "attached_pic": 1 }
                    }
                  ],
                  "format": { "format_name": "flac", "duration": "180.25" }
                }
                """;
        MediaInfo info = FFprobeJSONParser.parse(json);
        assertTrue(info.hasCoverArt());
        assertNull(info.primaryVideoStream());
        assertNotNull(info.primaryAudioStream());
        assertEquals("flac", info.primaryAudioStream().codecName());
    }

    /// Rejects malformed, truncated, trailing-garbage, and excessively nested JSON payloads.
    @Test
    void rejectsMalformedAndDeeplyNestedJson() {
        assertThrows(MediaPipelineException.class, () -> FFprobeJSONParser.parse("{"));
        assertThrows(MediaPipelineException.class, () -> FFprobeJSONParser.parse("[]"));
        assertThrows(MediaPipelineException.class, () -> FFprobeJSONParser.parse("{} trailing"));
        assertThrows(MediaPipelineException.class, () -> FFprobeJSONParser.parse("{\"a\":\"unterminated}"));

        String bomb = "[".repeat(FFprobeJSONParser.MAX_DEPTH + 4)
                + "]".repeat(FFprobeJSONParser.MAX_DEPTH + 4);
        assertThrows(MediaPipelineException.class, () -> FFprobeJSONParser.parse(bomb));
    }
}
