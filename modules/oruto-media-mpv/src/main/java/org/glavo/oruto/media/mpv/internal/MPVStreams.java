package org.glavo.oruto.media.mpv.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static org.glavo.oruto.media.mpv.internal.MPVNativeABI.*;

/// Seekable, read-only media streams. Each open retains an independent cursor until native close.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MPVStreams {
    /// Media still available for new opens.
    private final ConcurrentHashMap<String, byte @Unmodifiable []> sources = new ConcurrentHashMap<>();
    /// Cookies retained by the demuxer, including outstanding reads during replacement.
    private final ConcurrentHashMap<Long, Cursor> cursors = new ConcurrentHashMap<>();
    /// Zero is reserved for a null cookie.
    private final AtomicLong nextCookie = new AtomicLong();
    /// Read callback shared by all cursors.
    private final MemorySegment read;
    /// Absolute seek callback.
    private final MemorySegment seek;
    /// Byte length callback.
    private final MemorySegment size;
    /// Cursor release callback.
    private final MemorySegment close;

    /// A single mpv stream serializes its read and seek operations.
    @NotNullByDefault
    private static final class Cursor {
        /// Private bytes borrowed from the registry.
        final MemorySegment bytes;
        /// Next byte to read.
        long offset;

        /// Keeps the source alive independently of subsequent loads.
        Cursor(byte @Unmodifiable [] data) { bytes = MemorySegment.ofArray(data); }
    }

    /// Installs the protocol for this client's lifetime.
    MPVStreams(MPVClient client, Arena arena) {
        try {
            var linker = Linker.nativeLinker();
            var lookup = MethodHandles.lookup();
            read = linker.upcallStub(lookup.findVirtual(MPVStreams.class, "read", READ.descriptor.toMethodType())
                    .bindTo(this), READ.descriptor, arena);
            seek = linker.upcallStub(lookup.findVirtual(MPVStreams.class, "seek", SEEK.descriptor.toMethodType())
                    .bindTo(this), SEEK.descriptor, arena);
            size = linker.upcallStub(lookup.findVirtual(MPVStreams.class, "size", SIZE.descriptor.toMethodType())
                    .bindTo(this), SIZE.descriptor, arena);
            close = linker.upcallStub(lookup.findVirtual(MPVStreams.class, "close", NOTIFY.descriptor.toMethodType())
                    .bindTo(this), NOTIFY.descriptor, arena);
            var open = linker.upcallStub(lookup.findVirtual(MPVStreams.class, "open", OPEN.descriptor.toMethodType())
                    .bindTo(this), OPEN.descriptor, arena);
            client.check(client.api.stream(client.handle, arena.allocateFrom("oruto-bytes"), MemorySegment.NULL, open),
                    "Register memory streams");
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    /// Exposes a new immutable snapshot to mpv.
    String register(long generation, byte @Unmodifiable [] data) {
        String uri = "oruto-bytes://" + generation;
        sources.put(uri, data);
        return uri;
    }

    /// Forgets replaced sources without invalidating reads in progress.
    void clear() { sources.clear(); }

    /// Fills the common prefix of mpv_stream_cb_info, leaving optional cancellation unset.
    private int open(MemorySegment opaque, MemorySegment uri, MemorySegment info) {
        try {
            byte @Nullable @Unmodifiable [] data = sources.get(uri.reinterpret(128).getString(0));
            if (data == null) return -13;
            long id = nextCookie.incrementAndGet();
            var fields = info.reinterpret(5 * ADDRESS.byteSize());
            fields.setAtIndex(ADDRESS, 0, MemorySegment.ofAddress(id));
            fields.setAtIndex(ADDRESS, 1, read);
            fields.setAtIndex(ADDRESS, 2, seek);
            fields.setAtIndex(ADDRESS, 3, size);
            fields.setAtIndex(ADDRESS, 4, close);
            cursors.put(id, new Cursor(data));
            return 0;
        } catch (Throwable ignored) {
            return -13;
        }
    }

    /// Copies at most the requested number of bytes, returning zero at EOF.
    private long read(MemorySegment cookie, MemorySegment buffer, long requested) {
        try {
            var cursor = cursors.get(cookie.address());
            if (requested < 0) return -1;
            long count = Math.min(requested, cursor.bytes.byteSize() - cursor.offset);
            if (count > 0) MemorySegment.copy(cursor.bytes, cursor.offset, buffer.reinterpret(count), 0, count);
            cursor.offset += count;
            return count;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /// Rejects out-of-range offsets without moving the cursor.
    private long seek(MemorySegment cookie, long offset) {
        try {
            var cursor = cursors.get(cookie.address());
            if (offset < 0 || offset > cursor.bytes.byteSize()) return -1;
            cursor.offset = offset;
            return offset;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /// Returns the encoded byte length.
    private long size(MemorySegment cookie) {
        try {
            return cursors.get(cookie.address()).bytes.byteSize();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /// Releases the last reference held for this stream.
    private void close(MemorySegment cookie) {
        try {
            cursors.remove(cookie.address());
        } catch (Throwable ignored) {
            // Exceptions must never cross the native callback boundary.
        }
    }
}
