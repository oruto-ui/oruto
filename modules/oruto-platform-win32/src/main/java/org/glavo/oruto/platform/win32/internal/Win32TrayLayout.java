package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// Win32 NOTIFYICONDATAW with legacy callback semantics.
@NotNullByDefault
public final class Win32TrayLayout {
    /// Static layout helpers.
    private Win32TrayLayout() {}

    /// Builds the complete structure without splitting a surrogate pair.
    public static MemorySegment pack(Arena a, MemorySegment owner, int id, int callback, MemorySegment icon, String tip) {
        return pack(a, owner, id, callback, icon, tip, true);
    }

    /// XP accepts the V3 prefix without the Vista balloon icon.
    public static MemorySegment pack(Arena a, MemorySegment owner, int id, int callback, MemorySegment icon,
                                     String tip, boolean vistaOrLater) {
        var layout = Win32Abi.CURRENT.notifyIcon;
        var p = a.allocate(layout);
        p.set(JAVA_INT, 0, Win32Abi.CURRENT.traySize(vistaOrLater));
        p.set(ADDRESS, Win32Abi.offset(layout, "hWnd"), owner);
        p.set(JAVA_INT, Win32Abi.offset(layout, "uID"), id);
        p.set(JAVA_INT, Win32Abi.offset(layout, "uFlags"), 7);
        p.set(JAVA_INT, Win32Abi.offset(layout, "uCallbackMessage"), callback);
        p.set(ADDRESS, Win32Abi.offset(layout, "hIcon"), icon);
        int n = Math.min(127,tip.length());
        if (n > 0 && Character.isHighSurrogate(tip.charAt(n-1))) n--;
        p.setString(Win32Abi.offset(layout, "szTip"), tip.substring(0,n),java.nio.charset.StandardCharsets.UTF_16LE);
        return p;
    }
}
