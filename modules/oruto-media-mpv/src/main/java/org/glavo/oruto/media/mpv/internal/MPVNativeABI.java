package org.glavo.oruto.media.mpv.internal;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.*;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static java.lang.foreign.ValueLayout.*;

/// Shared ABI table for cached library calls, callback stubs and native-image metadata.
@NotNullByDefault
public enum MPVNativeABI {
    /// mpv_client_api_version.
    mpv_client_api_version("u", false),
    /// mpv_error_string.
    mpv_error_string("pi", false),
    /// mpv_create.
    mpv_create("p", false),
    /// mpv_initialize.
    mpv_initialize("ip", false),
    /// mpv_terminate_destroy.
    mpv_terminate_destroy("vp", false),
    /// mpv_set_option_string.
    mpv_set_option_string("ippp", false),
    /// mpv_set_property.
    mpv_set_property("ippip", false),
    /// mpv_set_property_string.
    mpv_set_property_string("ippp", false),
    /// mpv_get_property.
    mpv_get_property("ippip", false),
    /// mpv_get_property_async.
    mpv_get_property_async("iplpi", false),
    /// mpv_get_property_string.
    mpv_get_property_string("ppp", false),
    /// mpv_free.
    mpv_free("vp", false),
    /// mpv_observe_property.
    mpv_observe_property("iplpi", false),
    /// mpv_command.
    mpv_command("ipp", false),
    /// mpv_command_async.
    mpv_command_async("iplp", false),
    /// mpv_wait_event.
    mpv_wait_event("ppd", false),
    /// mpv_set_wakeup_callback.
    mpv_set_wakeup_callback("vppp", false),
    /// mpv_stream_cb_add_ro.
    mpv_stream_cb_add_ro("ipppp", false),
    /// mpv_render_context_create.
    mpv_render_context_create("ippp", false),
    /// mpv_render_context_set_update_callback.
    mpv_render_context_set_update_callback("vppp", false),
    /// mpv_render_context_update.
    mpv_render_context_update("lp", false),
    /// mpv_render_context_render.
    mpv_render_context_render("ipp", false),
    /// mpv_render_context_report_swap.
    mpv_render_context_report_swap("vp", false),
    /// mpv_render_context_free.
    mpv_render_context_free("vp", false),
    /// LoadLibraryExW.
    LoadLibraryExW("pppi", false),
    /// GetProcAddress.
    GetProcAddress("ppp", false),
    /// FreeLibrary.
    FreeLibrary("ip", false),
    /// Notify callback signature shared with stream close.
    NOTIFY("vp", true),
    /// Open callback signature.
    OPEN("ippp", true),
    /// Read callback signature.
    READ("lppl", true),
    /// Seek callback signature.
    SEEK("lpl", true),
    /// Size callback signature.
    SIZE("lp", true);

    /// Parameter and return layouts for the current process.
    final FunctionDescriptor descriptor;
    /// Whether the native library calls into Java.
    private final boolean callback;

    /// The first letter specifies the return type.
    MPVNativeABI(String code, boolean callback) {
        this.callback = callback;
        var args = new MemoryLayout[code.length() - 1];
        for (int i = 0; i < args.length; i++) args[i] = layout(code.charAt(i + 1));
        descriptor = code.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// The client version is a C unsigned long, including on Windows LLP64.
    private static MemoryLayout layout(char code) {
        return switch (code) {
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 'u' -> ADDRESS.byteSize() == 4 || System.getProperty("os.name").startsWith("Windows")
                    ? JAVA_INT : JAVA_LONG;
            case 'd' -> JAVA_DOUBLE;
            case 'p' -> ADDRESS;
            default -> throw new IllegalArgumentException("Unknown ABI code " + code);
        };
    }

    /// Canonical reachability metadata type.
    private static String type(MemoryLayout value) {
        if (value.equals(ADDRESS)) return "void*";
        if (value.equals(JAVA_INT)) return "int";
        if (value.equals(JAVA_LONG)) return "long long";
        if (value.equals(JAVA_DOUBLE)) return "double";
        throw new IllegalArgumentException(value.toString());
    }

    /// Generates both client-version widths for a portable module.
    public static String metadata() {
        var down = new TreeSet<String>();
        var up = new TreeSet<String>();
        for (var api : values()) {
            var args = api.descriptor.argumentLayouts().stream().map(MPVNativeABI::type)
                    .map(name -> "\"" + name + "\"").collect(Collectors.joining(", "));
            var result = api.descriptor.returnLayout().map(MPVNativeABI::type).orElse("void");
            var suffix = api == LoadLibraryExW ? ", \"options\": {\"captureCallState\": true}" : "";
            (api.callback ? up : down).add("      {\"returnType\": \"" + result
                    + "\", \"parameterTypes\": [" + args + "]" + suffix + "}");
        }
        down.add("      {\"returnType\": \"int\", \"parameterTypes\": []}");
        down.add("      {\"returnType\": \"long long\", \"parameterTypes\": []}");
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", down)
                + "\n    ],\n    \"upcalls\": [\n" + String.join(",\n", up) + "\n    ]\n  }\n}\n";
    }
}
