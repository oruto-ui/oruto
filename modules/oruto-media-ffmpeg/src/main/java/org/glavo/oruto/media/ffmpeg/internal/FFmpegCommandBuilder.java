package org.glavo.oruto.media.ffmpeg.internal;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.pipeline.MediaPreset;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure, deterministic {@code ProcessBuilder} argument builders with zero shell interpolation.
@NotNullByDefault
public final class FFmpegCommandBuilder {
    /// Utility class only.
    private FFmpegCommandBuilder() {}

    /// Builds an {@code ffprobe} JSON inspection command for any {@link MediaSource}.
    public static @Unmodifiable List<String> probe(Path ffprobe, MediaSource source) {
        var args = new ArrayList<String>();
        args.add(ffprobe.toString());
        args.add("-v");
        args.add("error");
        args.add("-print_format");
        args.add("json");
        args.add("-show_format");
        args.add("-show_streams");
        appendInput(args, source);
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} command extracting the first attached picture stream to {@code pipe:1}.
    public static @Unmodifiable List<String> extractCoverArt(Path ffmpeg, MediaSource source) {
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        appendInput(args, source);
        args.add("-map");
        args.add("0:v:m:attached_pic");
        args.add("-frames:v");
        args.add("1");
        args.add("-f");
        args.add("image2pipe");
        args.add("pipe:1");
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} command extracting a single RGBA8 frame at {@code timestamp} to {@code pipe:1}.
    public static @Unmodifiable List<String> extractFrame(
            Path ffmpeg,
            MediaSource source,
            Duration timestamp,
            int targetWidth,
            int targetHeight,
            boolean exactSeek
    ) {
        if (targetWidth <= 0 || targetHeight <= 0) {
            throw new IllegalArgumentException("targetWidth and targetHeight must be > 0");
        }
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        if (!exactSeek && !timestamp.isZero()) {
            args.add("-ss");
            args.add(formatDuration(timestamp));
        }
        appendInput(args, source);
        if (exactSeek && !timestamp.isZero()) {
            args.add("-ss");
            args.add(formatDuration(timestamp));
        }
        args.add("-frames:v");
        args.add("1");
        args.add("-vf");
        args.add("scale=" + targetWidth + ":" + targetHeight);
        args.add("-f");
        args.add("rawvideo");
        args.add("-pix_fmt");
        args.add("rgba");
        args.add("pipe:1");
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} command decoding mono 32-bit float PCM to {@code pipe:1} for waveform extraction.
    public static @Unmodifiable List<String> extractWaveform(Path ffmpeg, WaveformExtractRequest request, int sampleRate) {
        if (sampleRate <= 0) throw new IllegalArgumentException("sampleRate must be > 0");
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        if (request.startTime() != null && !request.startTime().isZero()) {
            args.add("-ss");
            args.add(formatDuration(request.startTime()));
        }
        if (request.duration() != null) {
            args.add("-t");
            args.add(formatDuration(request.duration()));
        }
        appendInput(args, request.source());
        args.add("-vn");
        args.add("-ac");
        args.add("1");
        args.add("-ar");
        args.add(Integer.toString(sampleRate));
        args.add("-f");
        args.add("f32le");
        args.add("pipe:1");
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} transcode/remux command emitting machine-readable progress on {@code pipe:1}.
    public static @Unmodifiable List<String> transcode(Path ffmpeg, TranscodeRequest request) {
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add(request.overwrite() ? "-y" : "-n");
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        args.add("-nostats");
        args.add("-progress");
        args.add("pipe:1");
        if (request.startTime() != null && !request.startTime().isZero()) {
            args.add("-ss");
            args.add(formatDuration(request.startTime()));
        }
        appendInput(args, request.input());
        if (request.duration() != null) {
            args.add("-t");
            args.add(formatDuration(request.duration()));
        }
        boolean audioOnly = request.preset().isAudioOnly() || request.stripVideo();
        boolean dropAudio = request.stripAudio() || request.preset() == MediaPreset.GIF_ANIMATED;
        if (audioOnly) {
            args.add("-vn");
        } else if (request.maxWidth() > 0 || request.maxHeight() > 0) {
            args.add("-vf");
            args.add(buildScaleFilter(request.maxWidth(), request.maxHeight(),
                    request.preset() == MediaPreset.MP4_H264_AAC || request.preset() == MediaPreset.MP4_HEVC_AAC));
        }
        if (dropAudio) {
            args.add("-an");
        }
        appendPresetFlags(args, request.preset(), audioOnly, dropAudio,
                request.videoBitrateKbps(), request.audioBitrateKbps());
        args.add(request.output().toString());
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} command consuming raw RGBA8 video frames from {@code pipe:0}.
    public static @Unmodifiable List<String> videoExport(Path ffmpeg, VideoExportConfig config, Path targetOutput) {
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add(config.overwrite() ? "-y" : "-n");
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        args.add("-f");
        args.add("rawvideo");
        args.add("-pix_fmt");
        args.add("rgba");
        args.add("-s");
        args.add(config.width() + "x" + config.height());
        args.add("-r");
        args.add(formatDecimal(config.frameRate()));
        args.add("-i");
        args.add("pipe:0");
        args.add("-an");
        appendPresetFlags(args, config.preset(), false, true, null, null);
        args.add(targetOutput.toString());
        return List.copyOf(args);
    }

    /// Builds an {@code ffmpeg} command muxing an encoded video file with a raw interleaved {@code f32le} PCM track.
    public static @Unmodifiable List<String> muxVideoAndPCM(Path ffmpeg, Path encodedVideo, Path rawPCM,
                                                            VideoExportConfig config) {
        var args = new ArrayList<String>();
        args.add(ffmpeg.toString());
        args.add(config.overwrite() ? "-y" : "-n");
        args.add("-v");
        args.add("error");
        args.add("-hide_banner");
        args.add("-i");
        args.add(encodedVideo.toString());
        args.add("-f");
        args.add("f32le");
        args.add("-ar");
        args.add(Integer.toString(config.audioSampleRate()));
        args.add("-ac");
        args.add(Integer.toString(config.audioChannels()));
        args.add("-i");
        args.add(rawPCM.toString());
        args.add("-c:v");
        args.add("copy");
        args.add("-c:a");
        args.add(switch (config.preset()) {
            case WEBM_VP9_OPUS, WEBM_AV1_OPUS -> "libopus";
            default -> "aac";
        });
        args.add("-shortest");
        if (config.preset() == MediaPreset.MP4_H264_AAC || config.preset() == MediaPreset.MP4_HEVC_AAC) {
            args.add("-movflags");
            args.add("+faststart");
        }
        args.add(config.output().toString());
        return List.copyOf(args);
    }

    /// Computes aspect-preserving target dimensions without upscaling above the source resolution.
    public static int[] computeTargetSize(int srcW, int srcH, int maxW, int maxH, boolean even) {
        if (srcW <= 0 || srcH <= 0) {
            throw new IllegalArgumentException("Source dimensions must be > 0");
        }
        double scale = 1d;
        if (maxW > 0) scale = Math.min(scale, (double) maxW / srcW);
        if (maxH > 0) scale = Math.min(scale, (double) maxH / srcH);
        int outW = Math.max(1, (int) Math.round(srcW * scale));
        int outH = Math.max(1, (int) Math.round(srcH * scale));
        if (even) {
            outW = Math.max(2, outW & ~1);
            outH = Math.max(2, outH & ~1);
        }
        return new int[]{outW, outH};
    }

    /// Appends `-headers` (when needed) and `-i <source>` for any {@link MediaSource}.
    private static void appendInput(List<String> args, MediaSource source) {
        Objects.requireNonNull(source, "source");
        switch (source) {
            case MediaSource.FileSource file -> {
                args.add("-i");
                args.add(file.path().toString());
            }
            case MediaSource.URISource uri -> {
                if (!uri.headers().isEmpty()) {
                    args.add("-headers");
                    args.add(formatHeaders(uri.headers()));
                }
                args.add("-i");
                args.add(uri.uri().toString());
            }
            case MediaSource.BytesSource _ -> {
                args.add("-i");
                args.add("pipe:0");
            }
        }
    }

    /// Formats HTTP request headers for FFmpeg while rejecting CRLF header injection.
    private static String formatHeaders(Map<String, String> headers) {
        var sb = new StringBuilder();
        for (var entry : headers.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (containsCRLF(key) || containsCRLF(value)) {
                throw new IllegalArgumentException("HTTP header name or value must not contain CR/LF");
            }
            sb.append(key).append(": ").append(value).append("\r\n");
        }
        return sb.toString();
    }

    private static boolean containsCRLF(String s) {
        return s.indexOf('\r') >= 0 || s.indexOf('\n') >= 0;
    }

    /// Builds an aspect-preserving FFmpeg scale expression clamped against upscaling.
    private static String buildScaleFilter(int maxW, int maxH, boolean even) {
        String wExpr = maxW > 0 ? "min(" + maxW + "\\,iw)" : "-2";
        String hExpr = maxH > 0 ? "min(" + maxH + "\\,ih)" : "-2";
        if (maxW > 0 && maxH > 0) {
            return "scale=" + maxW + ":" + maxH + ":force_original_aspect_ratio=decrease"
                    + (even ? ":force_divisible_by=2" : "");
        }
        return "scale=" + wExpr + ":" + hExpr + (even ? ":force_divisible_by=2" : "");
    }

    /// Appends container, codec, pixel format, and optional bitrate flags for {@code preset}.
    private static void appendPresetFlags(List<String> args, MediaPreset preset, boolean stripVideo,
                                          boolean stripAudio, @Nullable Integer videoKbps, @Nullable Integer audioKbps) {
        switch (preset) {
            case MP4_H264_AAC -> {
                if (!stripVideo) {
                    args.add("-c:v");
                    args.add("libx264");
                    args.add("-pix_fmt");
                    args.add("yuv420p");
                    if (videoKbps != null) {
                        args.add("-b:v");
                        args.add(videoKbps + "k");
                    }
                }
                if (!stripAudio) {
                    args.add("-c:a");
                    args.add("aac");
                    if (audioKbps != null) {
                        args.add("-b:a");
                        args.add(audioKbps + "k");
                    }
                }
                args.add("-movflags");
                args.add("+faststart");
            }
            case MP4_HEVC_AAC -> {
                if (!stripVideo) {
                    args.add("-c:v");
                    args.add("libx265");
                    args.add("-pix_fmt");
                    args.add("yuv420p");
                    if (videoKbps != null) {
                        args.add("-b:v");
                        args.add(videoKbps + "k");
                    }
                }
                if (!stripAudio) {
                    args.add("-c:a");
                    args.add("aac");
                    if (audioKbps != null) {
                        args.add("-b:a");
                        args.add(audioKbps + "k");
                    }
                }
                args.add("-movflags");
                args.add("+faststart");
            }
            case WEBM_VP9_OPUS -> {
                if (!stripVideo) {
                    args.add("-c:v");
                    args.add("libvpx-vp9");
                    if (videoKbps != null) {
                        args.add("-b:v");
                        args.add(videoKbps + "k");
                    } else {
                        args.add("-b:v");
                        args.add("0");
                    }
                }
                if (!stripAudio) {
                    args.add("-c:a");
                    args.add("libopus");
                    if (audioKbps != null) {
                        args.add("-b:a");
                        args.add(audioKbps + "k");
                    }
                }
            }
            case WEBM_AV1_OPUS -> {
                if (!stripVideo) {
                    args.add("-c:v");
                    args.add("libaom-av1");
                    if (videoKbps != null) {
                        args.add("-b:v");
                        args.add(videoKbps + "k");
                    } else {
                        args.add("-b:v");
                        args.add("0");
                    }
                }
                if (!stripAudio) {
                    args.add("-c:a");
                    args.add("libopus");
                    if (audioKbps != null) {
                        args.add("-b:a");
                        args.add(audioKbps + "k");
                    }
                }
            }
            case AUDIO_MP3 -> {
                args.add("-c:a");
                args.add("libmp3lame");
                if (audioKbps != null) {
                    args.add("-b:a");
                    args.add(audioKbps + "k");
                }
            }
            case AUDIO_FLAC -> {
                args.add("-c:a");
                args.add("flac");
            }
            case AUDIO_OPUS -> {
                args.add("-c:a");
                args.add("libopus");
                if (audioKbps != null) {
                    args.add("-b:a");
                    args.add(audioKbps + "k");
                }
            }
            case AUDIO_WAV_PCM -> {
                args.add("-c:a");
                args.add("pcm_s16le");
            }
            case GIF_ANIMATED -> {
                args.add("-f");
                args.add("gif");
            }
        }
    }

    /// Formats a non-negative duration as decimal seconds using `Locale.ROOT`.
    static String formatDuration(Duration duration) {
        long seconds = duration.getSeconds();
        int nanos = duration.getNano();
        if (nanos == 0) return Long.toString(seconds);
        return String.format(Locale.ROOT, "%d.%06d", seconds, nanos / 1_000);
    }

    /// Formats a finite positive floating-point number cleanly using `Locale.ROOT`.
    private static String formatDecimal(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
