package org.glavo.oruto.nativeabi;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import org.jetbrains.annotations.NotNullByDefault;

/// Adapters for prelinked foreign methods.
@NotNullByDefault
public final class ForeignCalls {
    /// Static adapters only.
    private ForeignCalls() {}

    /// Spreads a single argument array and boxes the result, returning null for void calls.
    public static MethodHandle adapt(MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(MethodType.methodType(Object.class, Object[].class));
    }
}
