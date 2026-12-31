package org.glavo.oruto.core.input;

import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;

/// Layout-independent keyboard positions aligned with W3C {@code KeyboardEvent.code} and USB HID usages.
///
/// Printable text travels separately on {@link KeyEvent#text()}, and layout-resolved symbols travel
/// on {@link KeyEvent#logicalKey()} and {@link KeyEvent#shiftedLogicalKey()}.
@NotNullByDefault
public enum PhysicalKey {
    // --- Alphanumeric (A..Z and DIGIT_0..DIGIT_9 kept contiguous) ---
    /// A key position.
    A(0x04),
    /// B key position.
    B(0x05),
    /// C key position.
    C(0x06),
    /// D key position.
    D(0x07),
    /// E key position.
    E(0x08),
    /// F key position.
    F(0x09),
    /// G key position.
    G(0x0A),
    /// H key position.
    H(0x0B),
    /// I key position.
    I(0x0C),
    /// J key position.
    J(0x0D),
    /// K key position.
    K(0x0E),
    /// L key position.
    L(0x0F),
    /// M key position.
    M(0x10),
    /// N key position.
    N(0x11),
    /// O key position.
    O(0x12),
    /// P key position.
    P(0x13),
    /// Q key position.
    Q(0x14),
    /// R key position.
    R(0x15),
    /// S key position.
    S(0x16),
    /// T key position.
    T(0x17),
    /// U key position.
    U(0x18),
    /// V key position.
    V(0x19),
    /// W key position.
    W(0x1A),
    /// X key position.
    X(0x1B),
    /// Y key position.
    Y(0x1C),
    /// Z key position.
    Z(0x1D),
    /// Digit 0 key position.
    DIGIT_0(0x27),
    /// Digit 1 key position.
    DIGIT_1(0x1E),
    /// Digit 2 key position.
    DIGIT_2(0x1F),
    /// Digit 3 key position.
    DIGIT_3(0x20),
    /// Digit 4 key position.
    DIGIT_4(0x21),
    /// Digit 5 key position.
    DIGIT_5(0x22),
    /// Digit 6 key position.
    DIGIT_6(0x23),
    /// Digit 7 key position.
    DIGIT_7(0x24),
    /// Digit 8 key position.
    DIGIT_8(0x25),
    /// Digit 9 key position.
    DIGIT_9(0x26),

    // --- Main punctuation & ISO/JIS international keys ---
    /// Backquote / grave accent key position.
    BACKQUOTE(0x35),
    /// Minus / hyphen key position.
    MINUS(0x2D),
    /// Equal / plus key position.
    EQUAL(0x2E),
    /// Left bracket key position.
    BRACKET_LEFT(0x2F),
    /// Right bracket key position.
    BRACKET_RIGHT(0x30),
    /// Backslash key position.
    BACKSLASH(0x31),
    /// Semicolon key position.
    SEMICOLON(0x33),
    /// Quote / apostrophe key position.
    QUOTE(0x34),
    /// Comma key position.
    COMMA(0x36),
    /// Period key position.
    PERIOD(0x37),
    /// Forward slash key position.
    SLASH(0x38),
    /// ISO non-US backslash key position.
    INTL_BACKSLASH(0x64),
    /// JIS Ro (underscore / backslash) key position.
    INTL_RO(0x87),
    /// JIS Yen key position.
    INTL_YEN(0x89),

    // --- Editing & navigation ---
    /// Enter key position.
    ENTER(0x28),
    /// Escape key position.
    ESCAPE(0x29),
    /// Space bar key position.
    SPACE(0x2C),
    /// Tab key position.
    TAB(0x2B),
    /// Backspace key position.
    BACKSPACE(0x2A),
    /// Delete key position.
    DELETE(0x4C),
    /// Insert key position.
    INSERT(0x49),
    /// Home key position.
    HOME(0x4A),
    /// End key position.
    END(0x4D),
    /// Page Up key position.
    PAGE_UP(0x4B),
    /// Page Down key position.
    PAGE_DOWN(0x4E),
    /// Left arrow key position.
    LEFT(0x50),
    /// Right arrow key position.
    RIGHT(0x4F),
    /// Up arrow key position.
    UP(0x52),
    /// Down arrow key position.
    DOWN(0x51),

    // --- Positional left/right modifiers ---
    /// Left Shift modifier key position.
    SHIFT_LEFT(0xE1),
    /// Right Shift modifier key position.
    SHIFT_RIGHT(0xE5),
    /// Left Control modifier key position.
    CONTROL_LEFT(0xE0),
    /// Right Control modifier key position.
    CONTROL_RIGHT(0xE4),
    /// Left Alt / Option modifier key position.
    ALT_LEFT(0xE2),
    /// Right Alt / Option / AltGr modifier key position.
    ALT_RIGHT(0xE6),
    /// Left Meta / Super / Command modifier key position.
    META_LEFT(0xE3),
    /// Right Meta / Super / Command modifier key position.
    META_RIGHT(0xE7),

    // --- System, lock, & menu keys ---
    /// Caps Lock key position.
    CAPS_LOCK(0x39),
    /// Num Lock key position.
    NUM_LOCK(0x53),
    /// Scroll Lock key position.
    SCROLL_LOCK(0x47),
    /// Print Screen key position.
    PRINT_SCREEN(0x46),
    /// Pause / Break key position.
    PAUSE(0x48),
    /// Context Menu / Application key position.
    CONTEXT_MENU(0x65),
    /// Help key position.
    HELP(0x75),

    // --- Function keys F1-F24 ---
    /// F1 key position.
    F1(0x3A),
    /// F2 key position.
    F2(0x3B),
    /// F3 key position.
    F3(0x3C),
    /// F4 key position.
    F4(0x3D),
    /// F5 key position.
    F5(0x3E),
    /// F6 key position.
    F6(0x3F),
    /// F7 key position.
    F7(0x40),
    /// F8 key position.
    F8(0x41),
    /// F9 key position.
    F9(0x42),
    /// F10 key position.
    F10(0x43),
    /// F11 key position.
    F11(0x44),
    /// F12 key position.
    F12(0x45),
    /// F13 key position.
    F13(0x68),
    /// F14 key position.
    F14(0x69),
    /// F15 key position.
    F15(0x6A),
    /// F16 key position.
    F16(0x6B),
    /// F17 key position.
    F17(0x6C),
    /// F18 key position.
    F18(0x6D),
    /// F19 key position.
    F19(0x6E),
    /// F20 key position.
    F20(0x6F),
    /// F21 key position.
    F21(0x70),
    /// F22 key position.
    F22(0x71),
    /// F23 key position.
    F23(0x72),
    /// F24 key position.
    F24(0x73),

    // --- Standalone Numpad ---
    /// Numpad 0 key position.
    NUMPAD_0(0x62),
    /// Numpad 1 key position.
    NUMPAD_1(0x59),
    /// Numpad 2 key position.
    NUMPAD_2(0x5A),
    /// Numpad 3 key position.
    NUMPAD_3(0x5B),
    /// Numpad 4 key position.
    NUMPAD_4(0x5C),
    /// Numpad 5 key position.
    NUMPAD_5(0x5D),
    /// Numpad 6 key position.
    NUMPAD_6(0x5E),
    /// Numpad 7 key position.
    NUMPAD_7(0x5F),
    /// Numpad 8 key position.
    NUMPAD_8(0x60),
    /// Numpad 9 key position.
    NUMPAD_9(0x61),
    /// Numpad decimal point key position.
    NUMPAD_DECIMAL(0x63),
    /// Numpad comma key position.
    NUMPAD_COMMA(0x85),
    /// Numpad add key position.
    NUMPAD_ADD(0x57),
    /// Numpad subtract key position.
    NUMPAD_SUBTRACT(0x56),
    /// Numpad multiply key position.
    NUMPAD_MULTIPLY(0x55),
    /// Numpad divide key position.
    NUMPAD_DIVIDE(0x54),
    /// Numpad enter key position.
    NUMPAD_ENTER(0x58),
    /// Numpad equal key position.
    NUMPAD_EQUAL(0x67),

    // --- Browser / navigation keys (USB HID Consumer Page 0x0C encoded with 0x0C0000 prefix) ---
    /// Browser back key position.
    BROWSER_BACK(0x0C0224),
    /// Browser forward key position.
    BROWSER_FORWARD(0x0C0225),
    /// Browser refresh key position.
    BROWSER_REFRESH(0x0C0227),
    /// Browser stop key position.
    BROWSER_STOP(0x0C0226),
    /// Browser search key position.
    BROWSER_SEARCH(0x0C0221),
    /// Browser favorites key position.
    BROWSER_FAVORITES(0x0C022A),
    /// Browser home key position.
    BROWSER_HOME(0x0C0223),

    // --- Multimedia & audio keys (USB HID Consumer Page 0x0C encoded with 0x0C0000 prefix) ---
    /// Media play/pause key position.
    MEDIA_PLAY_PAUSE(0x0C00CD),
    /// Media stop key position.
    MEDIA_STOP(0x0C00B7),
    /// Media next track key position.
    MEDIA_TRACK_NEXT(0x0C00B5),
    /// Media previous track key position.
    MEDIA_TRACK_PREVIOUS(0x0C00B6),
    /// Audio volume up key position.
    AUDIO_VOLUME_UP(0x0C00E9),
    /// Audio volume down key position.
    AUDIO_VOLUME_DOWN(0x0C00EA),
    /// Audio volume mute key position.
    AUDIO_VOLUME_MUTE(0x0C00E2),

    // --- CJK hardware keys ---
    /// Japanese Kana mode key position.
    KANA_MODE(0x88),
    /// Japanese Convert (Henkan) key position.
    CONVERT(0x8A),
    /// Japanese Non-Convert (Muhenkan) key position.
    NON_CONVERT(0x8B),
    /// Language 1 (Hangul / Kana) key position.
    LANG_1(0x90),
    /// Language 2 (Hanja / Eisu) key position.
    LANG_2(0x91),

    /// Unmapped or unknown physical key position.
    UNKNOWN(0);

    /// Reverse lookup table from normalized USB HID usage code to {@link PhysicalKey}.
    private static final Map<Integer, PhysicalKey> BY_HID = buildHIDTable();

    /// Normalized USB HID usage code (Page 0x07 or 0x0C0000-prefixed Consumer Page 0x0C).
    private final int hidUsageCode;

    PhysicalKey(int hidUsageCode) {
        this.hidUsageCode = hidUsageCode;
    }

    private static Map<Integer, PhysicalKey> buildHIDTable() {
        var map = new HashMap<Integer, PhysicalKey>(values().length * 2);
        for (var key : values()) {
            if (key.hidUsageCode != 0) map.put(key.hidUsageCode, key);
        }
        return Map.copyOf(map);
    }

    /// Returns the normalized USB HID usage code for this key, or {@code 0} for {@link #UNKNOWN}.
    public int hidUsageCode() {
        return hidUsageCode;
    }

    /// Looks up a {@link PhysicalKey} by normalized USB HID usage code, returning {@link #UNKNOWN} if absent.
    public static PhysicalKey fromHIDUsageCode(int usageCode) {
        return usageCode == 0 ? UNKNOWN : BY_HID.getOrDefault(usageCode, UNKNOWN);
    }

    /// Reports whether this key is either left or right Shift.
    public boolean isShift() {
        return this == SHIFT_LEFT || this == SHIFT_RIGHT;
    }

    /// Reports whether this key is either left or right Control.
    public boolean isControl() {
        return this == CONTROL_LEFT || this == CONTROL_RIGHT;
    }

    /// Reports whether this key is either left or right Alt / Option.
    public boolean isAlt() {
        return this == ALT_LEFT || this == ALT_RIGHT;
    }

    /// Reports whether this key is either left or right Meta / Super / Command.
    public boolean isMeta() {
        return this == META_LEFT || this == META_RIGHT;
    }

    /// Reports whether this key is a modifier or lock key that should not interrupt multi-step key sequences.
    public boolean isModifier() {
        return isShift() || isControl() || isAlt() || isMeta()
                || this == CAPS_LOCK || this == NUM_LOCK || this == SCROLL_LOCK;
    }

    /// Reports whether this key is a function key ({@code F1}–{@code F24}).
    public boolean isFunctionKey() {
        return ordinal() >= F1.ordinal() && ordinal() <= F24.ordinal();
    }

    /// Reports whether this key belongs to the standalone numeric keypad.
    public boolean isNumpad() {
        return ordinal() >= NUMPAD_0.ordinal() && ordinal() <= NUMPAD_EQUAL.ordinal();
    }

    /// Reports whether this key is a multimedia or volume key.
    public boolean isMediaKey() {
        return ordinal() >= MEDIA_PLAY_PAUSE.ordinal() && ordinal() <= AUDIO_VOLUME_MUTE.ordinal();
    }

    /// Reports whether this key is a browser navigation key.
    public boolean isBrowserKey() {
        return ordinal() >= BROWSER_BACK.ordinal() && ordinal() <= BROWSER_HOME.ordinal();
    }

    /// Returns the W3C keyboard zone for this physical position.
    public KeyLocation location() {
        return switch (this) {
            case SHIFT_LEFT, CONTROL_LEFT, ALT_LEFT, META_LEFT -> KeyLocation.LEFT;
            case SHIFT_RIGHT, CONTROL_RIGHT, ALT_RIGHT, META_RIGHT -> KeyLocation.RIGHT;
            case NUMPAD_0, NUMPAD_1, NUMPAD_2, NUMPAD_3, NUMPAD_4, NUMPAD_5, NUMPAD_6, NUMPAD_7,
                    NUMPAD_8, NUMPAD_9, NUMPAD_DECIMAL, NUMPAD_COMMA, NUMPAD_ADD, NUMPAD_SUBTRACT,
                    NUMPAD_MULTIPLY, NUMPAD_DIVIDE, NUMPAD_ENTER, NUMPAD_EQUAL -> KeyLocation.NUMPAD;
            default -> KeyLocation.STANDARD;
        };
    }
}
