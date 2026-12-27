package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.media.MediaTrack;
import org.glavo.oruto.media.MediaTrackKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;

/// Copies track-list nodes while their containing event is still borrowed from mpv.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MpvTracks {
    /// An eight-byte union followed by the format tag and native padding.
    private static final int STRIDE = JAVA_LONG.byteAlignment() == 8 ? 16 : 12;
    /// Alignment of values and keys in mpv_node_list.
    private static final long P = ADDRESS.byteSize();

    /// Utility class.
    private MpvTracks() {}

    /// Copies the selected streams and their demuxer metadata.
    static @Unmodifiable List<MediaTrack> read(MemorySegment data) {
        var root = data.reinterpret(STRIDE);
        if (root.get(JAVA_INT, 8) != 7) return List.of();
        var list = root.get(ADDRESS, 0).reinterpret(3 * P);
        int count = list.get(JAVA_INT, 0);
        var nodes = list.get(ADDRESS, P).reinterpret((long) count * STRIDE);
        var result = new ArrayList<MediaTrack>();
        for (int i = 0; i < count; i++) {
            long offset = (long) i * STRIDE;
            if (nodes.get(JAVA_INT, offset + 8) == 8) {
                @Nullable var track = track(nodes.get(ADDRESS, offset).reinterpret(3 * P));
                if (track != null) result.add(track);
            }
        }
        return List.copyOf(result);
    }

    /// Decodes a flat map, ignoring unknown keys and future stream kinds.
    private static @Nullable MediaTrack track(MemorySegment map) {
        int count = map.get(JAVA_INT, 0);
        var nodes = map.get(ADDRESS, P).reinterpret((long) count * STRIDE);
        var keys = map.get(ADDRESS, P * 2).reinterpret(count * P);
        @Nullable String id = null, title = null, language = null, codec = null;
        @Nullable MediaTrackKind kind = null;
        int width = 0, height = 0, rate = 0, channels = 0;
        float fps = 0;
        boolean selected = false;
        for (int i = 0; i < count; i++) {
            String key = keys.getAtIndex(ADDRESS, i).reinterpret(4096).getString(0);
            long offset = (long) i * STRIDE;
            int format = nodes.get(JAVA_INT, offset + 8);
            if (format == 1) {
                String value = nodes.get(ADDRESS, offset).reinterpret(Integer.MAX_VALUE).getString(0);
                switch (key) {
                    case "type" -> kind = switch (value) {
                        case "audio" -> MediaTrackKind.AUDIO;
                        case "video" -> MediaTrackKind.VIDEO;
                        case "sub" -> MediaTrackKind.SUBTITLE;
                        default -> null;
                    };
                    case "title" -> title = value;
                    case "lang" -> language = value;
                    case "codec" -> codec = value;
                }
            } else if (format == 4) {
                long value = nodes.get(JAVA_LONG_UNALIGNED, offset);
                int number = (int) Math.clamp(value, 0L, Integer.MAX_VALUE);
                switch (key) {
                    case "id" -> id = Long.toString(value);
                    case "demux-w" -> width = number;
                    case "demux-h" -> height = number;
                    case "demux-samplerate" -> rate = number;
                    case "demux-channel-count" -> channels = number;
                }
            } else if (format == 3 && key.equals("selected")) {
                selected = nodes.get(JAVA_INT, offset) != 0;
            } else if (format == 5 && key.equals("demux-fps")) {
                float value = (float) nodes.get(JAVA_DOUBLE_UNALIGNED, offset);
                if (Float.isFinite(value) && value > 0) fps = value;
            }
        }
        return id == null || kind == null ? null : new MediaTrack(id, kind, title, language, selected,
                width, height, fps, rate, channels, codec);
    }
}
