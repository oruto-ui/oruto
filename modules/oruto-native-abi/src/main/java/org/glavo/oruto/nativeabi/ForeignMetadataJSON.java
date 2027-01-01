package org.glavo.oruto.nativeabi;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;

/// Formats GraalVM foreign signatures without loading a native library.
@NotNullByDefault
public final class ForeignMetadataJSON {
    /// Static formatting only.
    private ForeignMetadataJSON() {}

    /// Additional downcall conventions registered by the platform bridges.
    @NotNullByDefault
    public enum Options {
        /// Fixed arguments with no captured state.
        NONE(""),
        /// Capture the platform error state immediately after the call.
        CAPTURE_CALL_STATE(", \"options\": {\"captureCallState\": true}"),
        /// The first two parameters are fixed.
        VARIADIC_AFTER_TWO(", \"options\": {\"firstVariadicArg\": 2}");

        /// Optional JSON property following the parameter types.
        private final String suffix;

        /// Stores the canonical spelling for this convention.
        Options(String suffix) {
            this.suffix = suffix;
        }
    }

    /// Returns one indented entry for a fixed native call.
    public static String formatDowncall(FunctionDescriptor descriptor) {
        return formatDowncall(descriptor, Options.NONE);
    }

    /// Returns one indented entry with the supplied calling convention.
    public static String formatDowncall(FunctionDescriptor descriptor, Options options) {
        String result = descriptor.returnLayout().map(ForeignMetadataJSON::type).orElse("void");
        String args = descriptor.argumentLayouts().stream()
                .map(layout -> "\"" + type(layout) + "\"").collect(Collectors.joining(", "));
        return "      {\"returnType\": \"" + result + "\", \"parameterTypes\": [" + args + "]" + options.suffix + "}";
    }

    /// Returns one indented callback entry.
    public static String formatUpcall(FunctionDescriptor descriptor) {
        return formatDowncall(descriptor);
    }

    /// Emits a complete document in the caller's signature order.
    public static String document(Iterable<String> downcalls, Iterable<String> upcalls) {
        return "{\n" + foreign(downcalls, upcalls) + "\n}\n";
    }

    /// Emits a downcall-only document.
    public static String document(Iterable<String> downcalls) {
        return document(downcalls, List.of());
    }

    /// Emits the foreign property for manifests that also register resources.
    public static String foreign(Iterable<String> downcalls, Iterable<String> upcalls) {
        String callbacks = String.join(",\n", upcalls);
        return "  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", downcalls) + "\n    ]"
                + (callbacks.isEmpty() ? "" : ",\n    \"upcalls\": [\n" + callbacks + "\n    ]") + "\n  }";
    }

    /// Maps layouts by carrier, including named members and nested structures.
    private static String type(MemoryLayout layout) {
        return switch (layout) {
            case AddressLayout _ -> "void*";
            case ValueLayout.OfByte _ -> "char";
            case ValueLayout.OfShort _ -> "short";
            case ValueLayout.OfInt _ -> "int";
            case ValueLayout.OfLong _ -> "long long";
            case ValueLayout.OfFloat _ -> "float";
            case ValueLayout.OfDouble _ -> "double";
            case StructLayout group -> group.memberLayouts().stream().map(ForeignMetadataJSON::type)
                    .collect(Collectors.joining(", ", "struct(", ")"));
            default -> throw new IllegalArgumentException("Unsupported C ABI layout: " + layout);
        };
    }
}
