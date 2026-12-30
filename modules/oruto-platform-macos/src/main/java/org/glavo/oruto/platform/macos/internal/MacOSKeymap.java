package org.glavo.oruto.platform.macos.internal;

import org.glavo.oruto.spi.surface.HostScrollPhase;
import org.jetbrains.annotations.*;

/// Device-independent translations of AppKit input codes.
@NotNullByDefault
public final class MacOSKeymap {
    /// Static translation only.
    private MacOSKeymap() {}
    /// Virtual keys indexed by Carbon scan code.
    private static final int @Unmodifiable [] KEYS = {
        65,83,68,70,72,71,90,88,67,86,0,66,81,87,69,82,
        89,84,49,50,51,52,54,53,187,57,55,189,56,48,221,79,
        85,219,73,80,13,76,74,222,75,186,220,188,191,78,77,190,
        9,32,192,8,13,27,92,91,16,20,18,17,16,18,17,0,
        128,110,0,106,0,107,0,144,175,174,173,111,13,0,109,129,
        130,187,96,97,98,99,100,101,102,103,131,104,105,0,0,0,
        116,117,118,114,119,120,0,122,0,124,127,125,0,121,0,123,
        0,126,45,36,33,46,115,35,113,34,112,37,39,40,38,0
    };
    /// Returns zero for unknown scan codes.
    public static int key(int code) { return code >= 0 && code < KEYS.length ? KEYS[code] : 0; }
    /// Converts Shift, Control, Option and Command flags.
    public static int modifiers(long flags) { return (int) (flags >>> 17) & 15; }

    /// Terminal bits take precedence in a combined AppKit phase mask.
    public static HostScrollPhase scrollPhase(int phase) {
        if ((phase & 16) != 0) return HostScrollPhase.CANCELLED;
        if ((phase & 8) != 0) return HostScrollPhase.ENDED;
        if ((phase & 1) != 0) return HostScrollPhase.BEGAN;
        if ((phase & 6) != 0) return HostScrollPhase.CHANGED;
        return (phase & 32) != 0 ? HostScrollPhase.MAY_BEGIN : HostScrollPhase.NONE;
    }
}
