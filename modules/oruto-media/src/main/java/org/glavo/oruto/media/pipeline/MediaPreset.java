package org.glavo.oruto.media.pipeline;

import org.jetbrains.annotations.NotNullByDefault;

/// Standard output container and codec presets shared across transcoding and video export.
@NotNullByDefault
public enum MediaPreset {
    /// MP4 container with H.264 video and AAC audio.
    MP4_H264_AAC(false, "mp4"),
    /// MP4 container with HEVC (H.265) video and AAC audio.
    MP4_HEVC_AAC(false, "mp4"),
    /// WebM container with VP9 video and Opus audio.
    WEBM_VP9_OPUS(false, "webm"),
    /// WebM container with AV1 video and Opus audio.
    WEBM_AV1_OPUS(false, "webm"),
    /// Audio-only MP3 stream.
    AUDIO_MP3(true, "mp3"),
    /// Lossless audio-only FLAC stream.
    AUDIO_FLAC(true, "flac"),
    /// Audio-only Opus stream in Ogg container.
    AUDIO_OPUS(true, "opus"),
    /// Uncompressed PCM audio in WAV container.
    AUDIO_WAV_PCM(true, "wav"),
    /// Animated GIF image output.
    GIF_ANIMATED(false, "gif");

    /// Whether this preset emits audio only without a video stream.
    private final boolean audioOnly;
    /// Default lowercase file extension without leading dot.
    private final String defaultExtension;

    MediaPreset(boolean audioOnly, String defaultExtension) {
        this.audioOnly = audioOnly;
        this.defaultExtension = defaultExtension;
    }

    /// Reports whether this preset targets audio-only output.
    public boolean isAudioOnly() {
        return audioOnly;
    }

    /// Returns the conventional lowercase file extension without a leading dot.
    public String defaultExtension() {
        return defaultExtension;
    }
}
