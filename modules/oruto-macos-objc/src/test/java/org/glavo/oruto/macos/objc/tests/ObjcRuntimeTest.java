package org.glavo.oruto.macos.objc.tests;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.macos.objc.ObjcRuntime;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises the message ABI and runtime lifetime rules without loading Apple frameworks.
@NotNullByDefault
final class ObjcRuntimeTest {
    /// Records simulated function names and their arguments.
    private final List<String> events = new ArrayList<>();

    /// Stand-in for the name-based runtime functions.
    private MemorySegment resolve(String function, MemorySegment name) {
        events.add(function + " " + name.getString(0));
        return MemorySegment.ofAddress(42);
    }

    /// Records the token or retained object received by a void function.
    private void consume(String function, MemorySegment value) {
        events.add(function + " " + value.address());
    }

    /// Binds Java methods with the same carriers as the fixed Objective-C calls.
    private ObjcRuntime runtime() throws ReflectiveOperationException {
        var lookup = MethodHandles.lookup();
        var resolve = lookup.findVirtual(ObjcRuntimeTest.class, "resolve",
                MethodType.methodType(MemorySegment.class, String.class, MemorySegment.class)).bindTo(this);
        var consume = lookup.findVirtual(ObjcRuntimeTest.class, "consume",
                MethodType.methodType(void.class, String.class, MemorySegment.class)).bindTo(this);
        return new ObjcRuntime((name, descriptor) -> {
            var method = switch (name) {
                case "objc_getClass", "sel_registerName" -> resolve.bindTo(name);
                case "objc_autoreleasePoolPush" -> MethodHandles.constant(MemorySegment.class, MemorySegment.ofAddress(17));
                case "objc_autoreleasePoolPop", "CFRelease" -> consume.bindTo(name);
                default -> throw new AssertionError(name);
            };
            assertEquals(descriptor.toMethodType(), method.type());
            return method;
        });
    }

    /// Only Intel Macs use a dedicated entry point for results larger than 16 bytes.
    @Test void messageDispatch() {
        for (var arch : List.of("amd64", "x86_64")) {
            assertEquals("objc_msgSend", ObjcRuntime.messageSymbol(arch, 16));
            assertEquals("objc_msgSend_stret", ObjcRuntime.messageSymbol(arch, 17));
        }
        assertEquals("objc_msgSend", ObjcRuntime.messageSymbol("aarch64", 32));
    }

    /// Selectors are cached while pool draining and CF ownership are balanced explicitly.
    @SuppressWarnings("try")
    @Test void lifetime() throws ReflectiveOperationException {
        var runtime = runtime();
        try (var pool = runtime.pool()) {
            assertSame(runtime.selector("init"), runtime.selector("init"));
            runtime.cfRelease(runtime.cls("Example"));
        }
        assertEquals(List.of("sel_registerName init", "objc_getClass Example", "CFRelease 42",
                "objc_autoreleasePoolPop 17"), events);
    }

    @Test void frameworkPathAndDescriptor() {
        assertEquals("/System/Library/Frameworks/WebKit.framework/WebKit", ObjcRuntime.frameworkPath("WebKit"));
        var msg = ObjcRuntime.descriptor("vpl", true, c -> {
            throw new AssertionError("unexpected " + c);
        });
        assertTrue(msg.returnLayout().isEmpty());
        assertEquals(4, msg.argumentLayouts().size());
        var fn = ObjcRuntime.descriptor("pp", false, c -> {
            throw new AssertionError("unexpected " + c);
        });
        assertTrue(fn.returnLayout().isPresent());
        assertEquals(1, fn.argumentLayouts().size());
    }
}
