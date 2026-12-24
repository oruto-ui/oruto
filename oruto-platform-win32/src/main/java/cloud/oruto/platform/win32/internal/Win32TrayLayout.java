package cloud.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// Win64 NOTIFYICONDATAW with legacy callback semantics.
@NotNullByDefault
public final class Win32TrayLayout {
    /// Static layout helpers.
    private Win32TrayLayout() {}

    /// Builds the complete structure without splitting a surrogate pair.
    public static MemorySegment pack(Arena a, MemorySegment owner, int id, int callback, MemorySegment icon, String tip) {
        var p = a.allocate(976,8);
        p.set(JAVA_INT,0,976);
        p.set(ADDRESS,8,owner);
        p.set(JAVA_INT,16,id);
        p.set(JAVA_INT,20,7);
        p.set(JAVA_INT,24,callback);
        p.set(ADDRESS,32,icon);
        int n = Math.min(127,tip.length());
        if (n > 0 && Character.isHighSurrogate(tip.charAt(n-1))) n--;
        p.setString(40,tip.substring(0,n),java.nio.charset.StandardCharsets.UTF_16LE);
        return p;
    }
}
