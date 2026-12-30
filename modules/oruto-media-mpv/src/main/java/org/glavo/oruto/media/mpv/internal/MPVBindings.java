package org.glavo.oruto.media.mpv.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;

import static org.glavo.oruto.media.mpv.internal.MPVNativeABI.*;

/// Strongly typed dispatch table linked once per successfully loaded library.
@NotNullByDefault
@SuppressWarnings("restricted")
final class MPVBindings {
    /// Cached function handles in ABI declaration order.
    private final @Nullable MethodHandle @Unmodifiable [] functions;

    /// Resolves every required entry point before a client is opened.
    MPVBindings(SymbolLookup library) {
        var linker = Linker.nativeLinker();
        @Nullable MethodHandle[] handles = new MethodHandle[MPVNativeABI.values().length];
        for (var api : MPVNativeABI.values()) {
            if (!api.name().startsWith("mpv_")) continue;
            var address = library.find(api.name()).orElseThrow(() ->
                    new UnsupportedOperationException("Missing libmpv symbol " + api.name()));
            handles[api.ordinal()] = linker.downcallHandle(address, api.descriptor);
        }
        functions = handles;
    }

    /// Calls mpv_client_api_version.
    long version() {
        try {
            if (mpv_client_api_version.descriptor.returnLayout().orElseThrow().byteSize() == 4) {
                return Integer.toUnsignedLong((int) functions[mpv_client_api_version.ordinal()].invokeExact());
            }
            return (long) functions[mpv_client_api_version.ordinal()].invokeExact();
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_client_api_version", errorThrown);
        }
    }

    /// Calls mpv_error_string.
    MemorySegment errorString(int error) {
        try {
            return (MemorySegment) functions[mpv_error_string.ordinal()].invokeExact(error);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_error_string", errorThrown);
        }
    }

    /// Calls mpv_create.
    MemorySegment create() {
        try {
            return (MemorySegment) functions[mpv_create.ordinal()].invokeExact();
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_create", errorThrown);
        }
    }

    /// Calls mpv_initialize.
    int initialize(MemorySegment client) {
        try {
            return (int) functions[mpv_initialize.ordinal()].invokeExact(client);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_initialize", errorThrown);
        }
    }

    /// Calls mpv_terminate_destroy.
    void destroy(MemorySegment client) {
        try {
            functions[mpv_terminate_destroy.ordinal()].invokeExact(client);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_terminate_destroy", errorThrown);
        }
    }

    /// Calls mpv_set_option_string.
    int option(MemorySegment client, MemorySegment key, MemorySegment value) {
        try {
            return (int) functions[mpv_set_option_string.ordinal()].invokeExact(client, key, value);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_set_option_string", errorThrown);
        }
    }

    /// Calls mpv_set_property.
    int setProperty(MemorySegment client, MemorySegment key, int format, MemorySegment data) {
        try {
            return (int) functions[mpv_set_property.ordinal()].invokeExact(client, key, format, data);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_set_property", errorThrown);
        }
    }

    /// Calls mpv_set_property_string.
    int setString(MemorySegment client, MemorySegment key, MemorySegment value) {
        try {
            return (int) functions[mpv_set_property_string.ordinal()].invokeExact(client, key, value);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_set_property_string", errorThrown);
        }
    }

    /// Calls mpv_get_property.
    int property(MemorySegment client, MemorySegment key, int format, MemorySegment data) {
        try {
            return (int) functions[mpv_get_property.ordinal()].invokeExact(client, key, format, data);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_get_property", errorThrown);
        }
    }

    /// Calls mpv_get_property_async.
    int request(MemorySegment client, long id, MemorySegment key, int format) {
        try {
            return (int) functions[mpv_get_property_async.ordinal()].invokeExact(client, id, key, format);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_get_property_async", errorThrown);
        }
    }

    /// Calls mpv_get_property_string.
    MemorySegment getString(MemorySegment client, MemorySegment key) {
        try {
            return (MemorySegment) functions[mpv_get_property_string.ordinal()].invokeExact(client, key);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_get_property_string", errorThrown);
        }
    }

    /// Calls mpv_free.
    void free(MemorySegment data) {
        try {
            functions[mpv_free.ordinal()].invokeExact(data);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_free", errorThrown);
        }
    }

    /// Calls mpv_observe_property.
    int observe(MemorySegment client, long id, MemorySegment key, int format) {
        try {
            return (int) functions[mpv_observe_property.ordinal()].invokeExact(client, id, key, format);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_observe_property", errorThrown);
        }
    }

    /// Calls mpv_command.
    int command(MemorySegment client, MemorySegment args) {
        try {
            return (int) functions[mpv_command.ordinal()].invokeExact(client, args);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_command", errorThrown);
        }
    }

    /// Calls mpv_command_async.
    int commandAsync(MemorySegment client, long id, MemorySegment args) {
        try {
            return (int) functions[mpv_command_async.ordinal()].invokeExact(client, id, args);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_command_async", errorThrown);
        }
    }

    /// Calls mpv_wait_event.
    MemorySegment waitEvent(MemorySegment client, double timeout) {
        try {
            return (MemorySegment) functions[mpv_wait_event.ordinal()].invokeExact(client, timeout);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_wait_event", errorThrown);
        }
    }

    /// Calls mpv_set_wakeup_callback.
    void wakeup(MemorySegment client, MemorySegment callback, MemorySegment data) {
        try {
            functions[mpv_set_wakeup_callback.ordinal()].invokeExact(client, callback, data);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_set_wakeup_callback", errorThrown);
        }
    }

    /// Calls mpv_stream_cb_add_ro.
    int stream(MemorySegment client, MemorySegment protocol, MemorySegment data, MemorySegment callback) {
        try {
            return (int) functions[mpv_stream_cb_add_ro.ordinal()].invokeExact(client, protocol, data, callback);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_stream_cb_add_ro", errorThrown);
        }
    }

    /// Calls mpv_render_context_create.
    int createContext(MemorySegment out, MemorySegment client, MemorySegment params) {
        try {
            return (int) functions[mpv_render_context_create.ordinal()].invokeExact(out, client, params);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_create", errorThrown);
        }
    }

    /// Calls mpv_render_context_set_update_callback.
    void onUpdate(MemorySegment context, MemorySegment callback, MemorySegment data) {
        try {
            functions[mpv_render_context_set_update_callback.ordinal()].invokeExact(context, callback, data);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_set_update_callback", errorThrown);
        }
    }

    /// Calls mpv_render_context_update.
    long update(MemorySegment context) {
        try {
            return (long) functions[mpv_render_context_update.ordinal()].invokeExact(context);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_update", errorThrown);
        }
    }

    /// Calls mpv_render_context_render.
    int render(MemorySegment context, MemorySegment params) {
        try {
            return (int) functions[mpv_render_context_render.ordinal()].invokeExact(context, params);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_render", errorThrown);
        }
    }

    /// Calls mpv_render_context_report_swap.
    void swap(MemorySegment context) {
        try {
            functions[mpv_render_context_report_swap.ordinal()].invokeExact(context);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_report_swap", errorThrown);
        }
    }

    /// Calls mpv_render_context_free.
    void freeContext(MemorySegment context) {
        try {
            functions[mpv_render_context_free.ordinal()].invokeExact(context);
        } catch (Throwable errorThrown) {
            throw new IllegalStateException("mpv_render_context_free", errorThrown);
        }
    }
}
