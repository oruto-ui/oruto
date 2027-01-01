package org.glavo.oruto.macos.objc;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.IntFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// Objective-C runtime bindings. The owning bridge supplies its framework lookup and native access.
@NotNullByDefault
public final class ObjcRuntime {
    /// LP64 signatures required by every bridge, keyed by their compact ABI codes.
    public static final @Unmodifiable Map<String, FunctionDescriptor> SIGNATURES = Map.of(
            "p", FunctionDescriptor.of(ADDRESS),
            "pp", FunctionDescriptor.of(ADDRESS, ADDRESS),
            "vp", FunctionDescriptor.ofVoid(ADDRESS));

    /// Interned selectors remain valid throughout the process.
    private final Map<String, MemorySegment> selectors = new ConcurrentHashMap<>();
    /// Resolves a class or returns nil if it is not registered.
    private final MethodHandle getClassHandle;
    /// Interns a selector in the Objective-C runtime.
    private final MethodHandle registerName;
    /// Starts a thread-local autorelease scope.
    private final MethodHandle push;
    /// Drains a thread-local autorelease scope.
    private final MethodHandle pop;
    /// Balances an owned Core Foundation reference.
    private final MethodHandle release;

    /// Binds the fixed runtime functions using the caller's native loader.
    public ObjcRuntime(BiFunction<String, FunctionDescriptor, MethodHandle> bind) {
        getClassHandle = bind.apply("objc_getClass", SIGNATURES.get("pp"));
        registerName = bind.apply("sel_registerName", SIGNATURES.get("pp"));
        push = bind.apply("objc_autoreleasePoolPush", SIGNATURES.get("p"));
        pop = bind.apply("objc_autoreleasePoolPop", SIGNATURES.get("vp"));
        release = bind.apply("CFRelease", SIGNATURES.get("vp"));
    }

    /// Resolves the canonical macOS system framework binary path.
    public static String frameworkPath(String frameworkName) {
        Objects.requireNonNull(frameworkName, "frameworkName");
        return "/System/Library/Frameworks/" + frameworkName + ".framework/" + frameworkName;
    }

    /// Decodes a compact ABI signature into a {@link FunctionDescriptor}, optionally prepending
    /// the implicit Objective-C receiver ({@code self}) and selector ({@code _cmd}) pointer parameters.
    public static FunctionDescriptor descriptor(
            String code, boolean message, IntFunction<MemoryLayout> extraLayout) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(extraLayout, "extraLayout");
        if (code.isEmpty()) {
            throw new IllegalArgumentException("Empty Objective-C signature");
        }
        int prefix = message ? 2 : 0;
        var args = new MemoryLayout[prefix + code.length() - 1];
        if (message) {
            args[0] = ADDRESS;
            args[1] = ADDRESS;
        }
        for (int i = 1; i < code.length(); i++) {
            args[i - 1 + prefix] = resolveLayout(code.charAt(i), extraLayout);
        }
        char ret = code.charAt(0);
        return ret == 'v'
                ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(resolveLayout(ret, extraLayout), args);
    }

    /// Maps primitive Objective-C ABI codes and delegates aggregate codes to {@code extraLayout}.
    private static MemoryLayout resolveLayout(char c, IntFunction<MemoryLayout> extraLayout) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'b' -> JAVA_BYTE;
            case 's' -> JAVA_SHORT;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            default -> extraLayout.apply(c);
        };
    }

    /// Selects the message entry point ({@code objc_msgSend} vs {@code objc_msgSend_stret}) for {@code descriptor}.
    public static String messageSymbol(FunctionDescriptor descriptor) {
        return messageSymbol(descriptor.returnLayout().orElse(ADDRESS).byteSize());
    }

    /// Selects the message entry point for the current ABI and native result size in bytes.
    public static String messageSymbol(long resultBytes) {
        return messageSymbol(System.getProperty("os.arch"), resultBytes);
    }

    /// Reports whether the caller must pass explicit structure result storage.
    public static boolean usesStret(long resultBytes) {
        return usesStret(System.getProperty("os.arch"), resultBytes);
    }

    /// Only Intel LP64 dispatches aggregates larger than two registers through the stret entry point.
    public static String messageSymbol(String architecture, long resultBytes) {
        return usesStret(architecture, resultBytes) ? "objc_msgSend_stret" : "objc_msgSend";
    }

    /// Tests the native aggregate result convention for a specific target.
    private static boolean usesStret(String architecture, long resultBytes) {
        boolean intel = architecture.equals("amd64") || architecture.equals("x86_64");
        return intel && resultBytes > 16;
    }

    /// Resolves a UTF-8 runtime name whose storage need only survive the call.
    private static MemorySegment lookup(MethodHandle function, String name) {
        try (var arena = Arena.ofConfined()) {
            return (MemorySegment) function.invokeExact(arena.allocateFrom(name));
        } catch (Throwable failure) {
            throw new IllegalStateException("Objective-C lookup failed for " + name, failure);
        }
    }

    /// Returns nil for a class that has not yet been registered.
    public MemorySegment cls(String name) {
        return lookup(getClassHandle, name);
    }

    /// Returns the interned selector for a method name.
    public MemorySegment selector(String name) {
        return selectors.computeIfAbsent(name, key -> lookup(registerName, key));
    }

    /// Opens an autorelease pool on the current thread.
    public AutoreleasePool pool() {
        try {
            return new AutoreleasePool((MemorySegment) push.invokeExact());
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot open autorelease pool", failure);
        }
    }

    /// Must be closed in reverse creation order on the creating thread.
    @NotNullByDefault
    public final class AutoreleasePool implements AutoCloseable {
        /// Runtime token identifying this scope.
        private final MemorySegment token;

        /// Retains the token until close.
        private AutoreleasePool(MemorySegment token) {
            this.token = token;
        }

        /// Drains the objects autoreleased within this scope.
        @Override public void close() {
            try {
                pop.invokeExact(token);
            } catch (Throwable failure) {
                throw new IllegalStateException("Cannot drain autorelease pool", failure);
            }
        }
    }

    /// Releases one owned Core Foundation reference.
    public void cfRelease(MemorySegment reference) {
        try {
            release.invokeExact(reference);
        } catch (Throwable failure) {
            throw new IllegalStateException("CFRelease failed", failure);
        }
    }
}
