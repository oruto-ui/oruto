package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import java.util.Locale;

/// AppKit key equivalent and NSEvent modifier mask.
@NotNullByDefault
public record MacosMenuShortcut(String key, long modifiers) {
    /// Treats the portable Ctrl accelerator as Command.
    public static MacosMenuShortcut parse(String shortcut) {
        String[] tokens = shortcut.toLowerCase(Locale.ROOT).split("[+]", -1);
        long mask = 0;
        for (int i = 0; i < tokens.length - 1; i++) {
            mask |= switch (tokens[i].strip()) {
                case "cmd", "command", "ctrl", "meta" -> 1L << 20;
                case "control" -> 1L << 18;
                case "alt", "option" -> 1L << 19;
                case "shift" -> 1L << 17;
                default -> 0;
            };
        }
        String key = tokens[tokens.length - 1].strip();
        key = switch (key) {
            case "enter", "return" -> "\r";
            case "escape", "esc" -> "\033";
            case "space" -> " ";
            case "tab" -> "\t";
            case "backspace" -> "\b";
            case "delete" -> "\177";
            default -> key.length() == 1 ? key : "";
        };
        return new MacosMenuShortcut(key, mask);
    }
}
