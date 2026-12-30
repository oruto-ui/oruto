package org.glavo.oruto.media.mpv.internal;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.MediaEngineCallbacks;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.media.mpv.internal.MPVLayout.HOST;

/// Event state for one load. The render worker uses asynchronous property reads to avoid blocking mpv.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MPVPlayback {
    /// Client shared across loads.
    private final MPVClient client;
    /// Destination tagged with the original source generation.
    private final MediaEngineCallbacks callbacks;
    /// Player callback generation.
    final long generation;
    /// Private range for command and snapshot replies, distinct from observation IDs.
    private final long base;
    /// Source name used after the stop barrier.
    private final String url;
    /// True after the corresponding load has been submitted.
    private boolean loading;
    /// Ignores end notifications from an earlier playlist entry.
    private boolean started;
    /// Suppresses duplicate terminal errors.
    private boolean failed;
    /// Outstanding initial property replies.
    private int remaining;
    /// A frame may arrive before the asynchronous size snapshot completes.
    boolean redraw;
    /// Whether the first complete snapshot has been sent.
    boolean prepared;
    /// Initial duration, or zero for live or unknown sources.
    private Duration duration = Duration.ZERO;
    /// Current display width.
    int width;
    /// Current display height.
    int height;
    /// Selected and available streams.
    private @Unmodifiable List<MediaTrack> tracks = List.of();
    /// Initial pause is represented by READY.
    private boolean paused = true;
    /// Whether buffering prevents playback.
    private boolean buffering;
    /// Whether play should seek back to zero.
    volatile boolean ended;
    /// Whether EOF is handled by mpv.
    volatile boolean looping;

    /// Associates worker state with one invocation of open.
    MPVPlayback(MPVClient client, MediaEngineCallbacks callbacks, long generation, long base, String url, boolean looping) {
        this.client = client;
        this.callbacks = callbacks;
        this.generation = generation;
        this.base = base;
        this.url = url;
        this.looping = looping;
    }

    /// Monitors properties shared by successive sources and track selection changes.
    static void observe(MPVClient client) {
        client.observe(1, "duration", 5);
        client.observe(2, "time-pos", 5);
        client.observe(3, "demuxer-cache-time", 5);
        client.observe(4, "pause", 3);
        client.observe(5, "paused-for-cache", 3);
        client.observe(6, "eof-reached", 3);
        client.observe(7, "dwidth", 4);
        client.observe(8, "dheight", 4);
        client.observe(9, "track-list/count", 4);
        client.observe(10, "vid", 4);
        client.observe(11, "aid", 4);
        client.observe(12, "sid", 4);
    }

    /// Replies to the stop command separate events from successive loads.
    void event(int type, MemorySegment event) {
        if (failed) return;
        long id = event.get(JAVA_LONG_UNALIGNED, HOST.replyId());
        var data = event.get(ADDRESS, HOST.eventData());
        if (type == 5 && (id == base || id == base + 1)) {
            int result = event.get(JAVA_INT, 4);
            if (result < 0) {
                error(result);
            } else if (id == base) {
                loading = true;
                client.check(client.command(base + 1, "loadfile", url, "replace"), "Load media");
            }
            return;
        }
        if (!loading) return;
        if (type == 6) started = true;
        if (!started) return;
        switch (type) {
            case 7 -> {
                var end = data.reinterpret(8);
                int reason = end.get(JAVA_INT, 0);
                if (reason == 4) error(end.get(JAVA_INT, HOST.endError()));
                else if (reason == 0) eof();
            }
            case 8 -> {
                remaining = 5;
                client.request(base + 2, "duration", 5);
                client.request(base + 3, "dwidth", 4);
                client.request(base + 4, "dheight", 4);
                client.request(base + 5, "track-list", 6);
                client.request(base + 6, "pause", 3);
            }
            case 3 -> {
                if (id < base + 2 || id > base + 7) return;
                int property = switch ((int) (id - base)) {
                    case 2 -> 1;
                    case 3 -> 7;
                    case 4 -> 8;
                    case 6 -> 4;
                    default -> 9;
                };
                if (event.get(JAVA_INT, 4) >= 0) property(property, data);
                if (id != base + 7 && --remaining == 0) {
                    prepared = true;
                    callbacks.onPrepared(generation, duration, new Size(width, height), tracks);
                    if (!paused || buffering) state();
                }
            }
            case 22 -> {
                if (id >= 9 && id <= 12) {
                    if (prepared) client.request(base + 7, "track-list", 6);
                } else {
                    property((int) id, data);
                }
            }
        }
    }

    /// Reads only the value indicated by the returned format. Unavailable properties have format NONE.
    private void property(int id, MemorySegment data) {
        var property = data.reinterpret(3L * HOST.pointerBytes());
        int format = property.get(JAVA_INT, HOST.propertyFormat());
        var pointer = property.get(ADDRESS, HOST.propertyData());
        if (format == 0 || pointer.address() == 0) return;
        var value = pointer.reinterpret(8);
        if (format == 5) {
            double seconds = value.get(JAVA_DOUBLE_UNALIGNED, 0);
            if (!Double.isFinite(seconds)) return;
            var time = Duration.ofNanos(Math.max(0L, (long) (seconds * 1e9)));
            switch (id) {
                case 1 -> duration = time;
                case 2 -> callbacks.onPositionChanged(generation, time);
                case 3 -> callbacks.onBufferedChanged(generation, time);
            }
        } else if (format == 3) {
            boolean flag = value.get(JAVA_INT, 0) != 0;
            if (id == 6) {
                if (flag) eof();
                else if (ended) {
                    // A quick replay can coalesce both pause notifications at EOF.
                    ended = false;
                    if (prepared) state();
                }
            } else if ((id == 4 && flag != paused) || (id == 5 && flag != buffering)) {
                if (id == 4) paused = flag;
                else buffering = flag;
                if (prepared && !ended) state();
            }
        } else if (format == 4 && (id == 7 || id == 8)) {
            int dimension = (int) Math.clamp(value.get(JAVA_LONG_UNALIGNED, 0), 0L, Integer.MAX_VALUE);
            if (id == 7) width = dimension;
            else height = dimension;
            if (prepared) callbacks.onVideoSizeChanged(generation, new Size(width, height));
        } else if (format == 6 && id == 9) {
            var updated = MPVTracks.read(pointer);
            if (prepared && !updated.equals(tracks)) callbacks.onTracksChanged(generation, updated);
            tracks = updated;
        }
    }

    /// Publishes the effective clock state.
    private void state() {
        callbacks.onStateChanged(generation, paused ? MediaState.PAUSED
                : buffering ? MediaState.BUFFERING : MediaState.PLAYING);
    }

    /// Coalesces the EOF property and the final end-file event.
    private void eof() {
        if (!looping && !ended) {
            ended = true;
            callbacks.onEnded(generation);
        }
    }

    /// Converts libmpv client error constants into portable categories.
    private void error(int code) {
        var category = switch (code) {
            case -13 -> MediaErrorCode.IO_ERROR;
            case -17, -18 -> MediaErrorCode.UNSUPPORTED_FORMAT;
            default -> MediaErrorCode.DECODE_FAILED;
        };
        fail(new MediaError(category, client.message(code), null));
    }

    /// Prevents any further frames or callbacks after failure.
    void fail(MediaError error) {
        if (!failed) {
            failed = true;
            prepared = false;
            callbacks.onError(generation, error);
        }
    }
}
