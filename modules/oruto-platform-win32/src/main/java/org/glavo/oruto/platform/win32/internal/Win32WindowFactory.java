package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.spi.nativeview.NativeViewSlotConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.win32.internal.Call.*;
import static org.glavo.oruto.platform.win32.internal.Win32ABI.*;

/// Owns the registered window classes and creates HWNDs for one message pump.
@NotNullByDefault
final class Win32WindowFactory implements AutoCloseable {
    /// Disambiguates classes registered in the same process.
    private static final AtomicLong CLASS_IDS = new AtomicLong();
    /// Retains native descriptors for the lifetime of the callback.
    private final Arena arena;
    /// Native application instance.
    private final MemorySegment instance;
    /// Registered UTF-16 class name.
    private final MemorySegment className;
    /// Windows system color index for the default window background.
    private static final int COLOR_WINDOW = 5;
    /// Window class descriptor retained for registering the opaque slot variant.
    private final MemorySegment windowClass;
    /// Separate class for opaque slots, registered only on first use.
    private @Nullable MemorySegment opaqueSlotClass;

    /// Registers the shared WNDCLASSEXW for ordinary and transparent windows.
    Win32WindowFactory(Arena arena, MemorySegment stub) {
        this.arena = arena;
        instance = GetModuleHandleW.handle(NULL);
        className = arena.allocateFrom("Oruto-" + CLASS_IDS.incrementAndGet(), StandardCharsets.UTF_16LE);
        var layout = CURRENT.wndClass;
        var wc = arena.allocate(layout);
        wc.set(JAVA_INT, 0, (int) layout.byteSize());
        wc.set(ADDRESS, offset(layout, "lpfnWndProc"), stub);
        wc.set(ADDRESS, offset(layout, "hInstance"), instance);
        wc.set(ADDRESS, offset(layout, "hCursor"), LoadCursorW.handle(NULL, MemorySegment.ofAddress(32512)));
        wc.set(ADDRESS, offset(layout, "lpszClassName"), className);
        RegisterClassExW.check(wc);
        windowClass = wc;
    }

    /// Creates the pump's message-only window, rolling back registration on failure.
    MemorySegment createMailbox() {
        try {
            return createHandle(0, 0, "", 0, 0, 0, 0, MemorySegment.ofAddress(-3));
        } catch (Throwable failure) {
            close();
            throw failure;
        }
    }

    /// Lets Windows erase an opaque slot while its embedded view starts asynchronously.
    private MemorySegment opaqueSlotClass() {
        if (opaqueSlotClass == null) {
            var name = arena.allocateFrom("Oruto-Slot-" + CLASS_IDS.incrementAndGet(), StandardCharsets.UTF_16LE);
            var wc = arena.allocate(CURRENT.wndClass).copyFrom(windowClass);
            wc.set(ADDRESS, offset(CURRENT.wndClass, "lpszClassName"), name);
            wc.set(ADDRESS, offset(CURRENT.wndClass, "hbrBackground"), MemorySegment.ofAddress(COLOR_WINDOW + 1));
            RegisterClassExW.check(wc);
            opaqueSlotClass = name;
        }
        return opaqueSlotClass;
    }

    /// Creates a hidden native child with the requested background policy.
    MemorySegment createNativeSlot(NativeViewSlotConfig config, MemorySegment parent) {
        var name = config.transparentBackground() ? className : opaqueSlotClass();
        return createHandle(name, 0, 0x46000000, config.label(), 0, 0, 0, 0, parent);
    }

    /// Creates the owner or popup HWND without showing it.
    MemorySegment createHandle(int extended, int style, String title, int x, int y,
                               int width, int height, MemorySegment parent) {
        return createHandle(className, extended, style, title, x, y, width, height, parent);
    }

    /// Creates an HWND using a class registered by this pump.
    private MemorySegment createHandle(MemorySegment name, int extended, int style, String title, int x, int y,
                                       int width, int height, MemorySegment parent) {
        try (var temp = Arena.ofConfined()) {
            return CreateWindowExW.handle(extended, name, temp.allocateFrom(title, StandardCharsets.UTF_16LE),
                    style, x, y, width, height, parent, NULL, instance, NULL);
        }
    }

    /// Unregisters both classes after the last HWND is destroyed.
    @Override
    public void close() {
        if (opaqueSlotClass != null) UnregisterClassW.check(opaqueSlotClass, instance);
        UnregisterClassW.check(className, instance);
    }
}
