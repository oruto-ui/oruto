package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.util.*;
import static java.lang.foreign.ValueLayout.*;

/// Win32 Raw Input identity and HID logical ranges.
@NotNullByDefault
public final class Win32HidMapper {
    /// Shared immutable mappings.
    private static final GameControllerDb DB = GameControllerDb.withBuiltins();
    /// Standard DirectInput axis order, indexed by Generic Desktop usage minus X.
    private static final GameControllerDb.Mapping GENERIC = Objects.requireNonNull(new GameControllerDb()
            .load("00000000000000000000000000000000,HID Gamepad,a:b0,b:b1,x:b2,y:b3,leftshoulder:b4,"
                    + "rightshoulder:b5,back:b6,start:b7,leftstick:b8,rightstick:b9,guide:b10,misc1:b11,"
                    + "paddle1:b12,paddle2:b13,leftx:a0,lefty:a1,rightx:a3,righty:a4,lefttrigger:a2,righttrigger:a5,"
                    + "dpup:h0.1,dpright:h0.2,dpdown:h0.4,dpleft:h0.8").find("0".repeat(32), "Windows"));

    /// Static codecs only.
    private Win32HidMapper() {}

    /// Filtered HID identity.
    @NotNullByDefault public record Device(int vendor, int product, int version) {
        /// Selects positional control bindings.
        public GameControllerDb.Mapping mapping() {
            @Nullable var row = DB.findByIds(3, vendor, product, version, "Windows");
            return row == null ? GENERIC : row;
        }
    }

    /// Rejects non-controller collections and duplicate input paths.
    public static @Nullable Device device(MemorySegment info, String path, @Nullable String hints) {
        if (info.byteSize() < 32 || info.get(JAVA_INT_UNALIGNED, 4) != 2
                || info.get(JAVA_SHORT_UNALIGNED, 20) != 1) return null;
        int usage = info.get(JAVA_SHORT_UNALIGNED, 22);
        int vendor = info.get(JAVA_INT_UNALIGNED, 8), product = info.get(JAVA_INT_UNALIGNED, 12);
        if ((usage != 4 && usage != 5) || SteamVirtualGamepadDetector.isXInputDevicePath(path)
                || SteamVirtualGamepadDetector.isValveVirtualGamepad(vendor, product)
                || SteamVirtualGamepadDetector.isHiddenBySteamInput(vendor, product, hints)) return null;
        return new Device(vendor, product, info.get(JAVA_INT_UNALIGNED, 16));
    }

    /// One Generic Desktop value capability.
    @NotNullByDefault public record Value(short usage, short link, int bits, int min, int max) {
        /// Sign-extends the logical HID field before scaling.
        public float normalize(int raw) {
            if (min < 0 && bits > 0 && bits < 32) raw = raw << (32 - bits) >> (32 - bits);
            return max <= min ? 0 : (float) Math.clamp(2d * (raw - (double) min) / (max - (double) min) - 1, -1, 1);
        }
    }

    /// Expands individual and ranged HIDP_VALUE_CAPS entries.
    public static @Unmodifiable List<Value> values(MemorySegment caps) {
        var result = new ArrayList<Value>();
        for (long p = 0; p + 72 <= caps.byteSize(); p += 72) {
            if (caps.get(JAVA_SHORT_UNALIGNED, p) != 1) continue;
            int first = Short.toUnsignedInt(caps.get(JAVA_SHORT_UNALIGNED, p + 56));
            int last = caps.get(JAVA_BYTE, p + 12) == 0 ? first : Short.toUnsignedInt(caps.get(JAVA_SHORT_UNALIGNED, p + 58));
            for (int u = Math.max(48, first); u <= Math.min(57, last); u++) {
                if (u != 56) result.add(new Value((short) u, caps.get(JAVA_SHORT_UNALIGNED, p + 6),
                        caps.get(JAVA_SHORT_UNALIGNED, p + 18), caps.get(JAVA_INT_UNALIGNED, p + 40),
                        caps.get(JAVA_INT_UNALIGNED, p + 44)));
            }
        }
        return List.copyOf(result);
    }

    /// Converts compass positions to SDL direction bits.
    public static int hat(int raw, int min, int max) {
        if (raw < min || raw > max) return 0;
        return switch (raw - min) {
            case 0 -> 1; case 1 -> 3; case 2 -> 2; case 3 -> 6;
            case 4 -> 4; case 5 -> 12; case 6 -> 8; case 7 -> 9;
            default -> 0;
        };
    }
}
