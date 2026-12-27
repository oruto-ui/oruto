package org.glavo.oruto.media.mpv.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;

import static java.lang.foreign.ValueLayout.*;

/// Owns one client handle and copies all borrowed strings before releasing them.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MpvClient implements AutoCloseable {
    /// Library shared by all sessions at this path.
    final MpvBindings api;
    /// Native client until shutdown.
    final MemorySegment handle;

    /// Creates an uninitialized client.
    MpvClient(MpvBindings api) {
        this.api = api;
        handle = api.create();
        if (handle.address() == 0) throw new IllegalStateException("mpv_create failed. Check LC_NUMERIC=C");
    }

    /// Completes configuration without changing the process locale.
    void initialize() {
        int result = api.initialize(handle);
        if (result < 0) throw new IllegalStateException("mpv_initialize failed: " + message(result) + ". Check LC_NUMERIC=C");
    }

    /// Converts a native error code to a stable message.
    String message(int error) { return api.errorString(error).reinterpret(4096).getString(0); }

    /// Reports command and initialization failures with context.
    void check(int result, String operation) {
        if (result < 0) throw new IllegalStateException(operation + ": " + message(result));
    }

    /// Configures a startup option.
    void option(String key, String value) {
        try (var arena = Arena.ofConfined()) {
            check(api.option(handle, arena.allocateFrom(key), arena.allocateFrom(value)), key);
        }
    }

    /// Changes a live property.
    void set(String key, String value) {
        try (var arena = Arena.ofConfined()) {
            check(api.setString(handle, arena.allocateFrom(key), arena.allocateFrom(value)), key);
        }
    }

    /// Copies a property owned by mpv, returning null for absent metadata.
    @Nullable String string(String key) {
        try (var arena = Arena.ofConfined()) {
            var value = api.getString(handle, arena.allocateFrom(key));
            if (value.address() == 0) return null;
            try {
                return value.reinterpret(Integer.MAX_VALUE).getString(0);
            } finally {
                api.free(value);
            }
        }
    }

    /// Observes a typed property until the client is destroyed.
    void observe(long id, String key, int format) {
        try (var arena = Arena.ofConfined()) {
            check(api.observe(handle, id, arena.allocateFrom(key), format), key);
        }
    }

    /// Requests a snapshot without blocking the render thread.
    void request(long id, String key, int format) {
        try (var arena = Arena.ofConfined()) {
            check(api.request(handle, id, arena.allocateFrom(key), format), key);
        }
    }

    /// Passes a null-terminated argument vector without shell parsing.
    int command(String @Unmodifiable ... args) { return command(0, args); }

    /// Nonzero IDs request asynchronous completion on the event queue.
    int command(long id, String @Unmodifiable ... args) {
        try (var arena = Arena.ofConfined()) {
            var vector = arena.allocate(ADDRESS, args.length + 1L);
            for (int i = 0; i < args.length; i++) vector.setAtIndex(ADDRESS, i, arena.allocateFrom(args[i]));
            return id == 0 ? api.command(handle, vector) : api.commandAsync(handle, id, vector);
        }
    }

    /// Destroys all client threads before callback storage is retired.
    @Override public void close() { api.destroy(handle); }
}
