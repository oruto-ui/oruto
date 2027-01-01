package org.glavo.oruto.nativeabi.tests;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.glavo.oruto.nativeabi.ForeignCalls;
import org.glavo.oruto.nativeabi.ForeignMetadataJSON;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies descriptor formatting and invocation without linking a native library.
@NotNullByDefault
final class ForeignMetadataTest {
    /// Nested structures retain field order independently of member names.
    @Test void nestedStructures() {
        var point = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"), JAVA_DOUBLE.withName("y"));
        var rect = MemoryLayout.structLayout(point, point);
        var fd = FunctionDescriptor.of(rect, ADDRESS, JAVA_SHORT);
        assertEquals("      {\"returnType\": \"struct(struct(double, double), struct(double, double))\", "
                + "\"parameterTypes\": [\"void*\", \"short\"]}", ForeignMetadataJSON.formatUpcall(fd));
        assertThrows(IllegalArgumentException.class, () -> ForeignMetadataJSON.formatDowncall(
                FunctionDescriptor.ofVoid(MemoryLayout.sequenceLayout(2, JAVA_LONG))));
    }

    /// A shared descriptor may require distinct registrations for distinct native options.
    @Test void conventions() {
        var fd = FunctionDescriptor.ofVoid(JAVA_INT, ADDRESS, JAVA_LONG);
        assertTrue(ForeignMetadataJSON.formatDowncall(fd, ForeignMetadataJSON.Options.CAPTURE_CALL_STATE)
                .endsWith("\"options\": {\"captureCallState\": true}}"));
        assertTrue(ForeignMetadataJSON.formatDowncall(fd, ForeignMetadataJSON.Options.VARIADIC_AFTER_TWO)
                .endsWith("\"options\": {\"firstVariadicArg\": 2}}"));
    }

    /// Fixed arities spread into a single array even for void and zero-argument methods.
    @Test void adapters() throws Throwable {
        var identity = ForeignCalls.adapt(MethodHandles.identity(int.class));
        assertEquals(42, (Object) identity.invokeExact(new Object[] {42}));
        var noop = ForeignCalls.adapt(MethodHandles.empty(MethodType.methodType(void.class)));
        assertNull((Object) noop.invokeExact(new Object[0]));
    }
}
