package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.Unmodifiable;
import java.util.Objects;

/// Immutable terminal defaults and ANSI base palette. Extended xterm colors are scheme independent.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalColorScheme(Color foreground, Color background, Color cursor, Color selectionBackground,
                                  Color @Unmodifiable [] ansi16) {
    /// Traditional dark terminal.
    public static final TerminalColorScheme DARK = preset(0xe5e8ef, 0x11151c, 0x35567d);
    /// Light surface with dark ink.
    public static final TerminalColorScheme LIGHT = preset(0x182032, 0xfafafa, 0xb0d4ff);
    /// Pure black and white defaults.
    public static final TerminalColorScheme HIGH_CONTRAST = preset(0xffffff, 0, 0x0037cc);

    /// Snapshots all sixteen entries.
    public TerminalColorScheme {
        if (ansi16.length != 16) throw new IllegalArgumentException("Expected 16 ANSI colors");
        ansi16 = ansi16.clone();
        for (var color : ansi16) Objects.requireNonNull(color);
    }

    /// Returns an independent palette copy.
    @Override public Color @Unmodifiable [] ansi16() { return ansi16.clone(); }

    /// Creates a preset with the standard console palette.
    private static TerminalColorScheme preset(int fg, int bg, int highlight) {
        int[] values = {0x000000, 0xcd3131, 0x0dbc79, 0xe5e510, 0x2472c8, 0xbc3fbc, 0x11a8cd, 0xe5e5e5,
                0x666666, 0xf14c4c, 0x23d18b, 0xf5f543, 0x3b8eea, 0xd670d6, 0x29b8db, 0xffffff};
        var palette = new Color[16];
        for (int i = 0; i < palette.length; i++) palette[i] = rgb(values[i]);
        return new TerminalColorScheme(rgb(fg), rgb(bg), rgb(fg), rgb(highlight), palette);
    }

    /// Opaque sRGB.
    private static Color rgb(int value) { return Color.argb8(0xff000000 | value); }

    /// Maps a six-level xterm cube coordinate.
    private static int level(int n) { return n == 0 ? 0 : 55 + n * 40; }

    /// Resolves a tagged palette index or packed true color.
    Color resolve(long mode, int value, Color fallback) {
        if ((mode & 3) == 0) return fallback;
        if ((mode & 3) == 2) return rgb(value);
        if (value < 16) return ansi16[value];
        if (value >= 232) return rgb((8 + (value - 232) * 10) * 0x010101);
        int n = value - 16;
        return Color.srgb8(level(n / 36), level(n / 6 % 6), level(n % 6), 255);
    }
}
