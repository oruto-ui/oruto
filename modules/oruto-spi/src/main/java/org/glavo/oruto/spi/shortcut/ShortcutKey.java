package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.NotNullByDefault;

/// Non-modifier desktop shortcut keys aligned with platform-neutral USB HID usage codes
/// (Page `0x07`, or `0x0C0000`-prefixed Consumer Page `0x0C`).
@NotNullByDefault
public enum ShortcutKey {
    /// A.
    A(0x04),
    /// B.
    B(0x05),
    /// C.
    C(0x06),
    /// D.
    D(0x07),
    /// E.
    E(0x08),
    /// F.
    F(0x09),
    /// G.
    G(0x0A),
    /// H.
    H(0x0B),
    /// I.
    I(0x0C),
    /// J.
    J(0x0D),
    /// K.
    K(0x0E),
    /// L.
    L(0x0F),
    /// M.
    M(0x10),
    /// N.
    N(0x11),
    /// O.
    O(0x12),
    /// P.
    P(0x13),
    /// Q.
    Q(0x14),
    /// R.
    R(0x15),
    /// S.
    S(0x16),
    /// T.
    T(0x17),
    /// U.
    U(0x18),
    /// V.
    V(0x19),
    /// W.
    W(0x1A),
    /// X.
    X(0x1B),
    /// Y.
    Y(0x1C),
    /// Z.
    Z(0x1D),
    /// Digit 0.
    DIGIT_0(0x27),
    /// Digit 1.
    DIGIT_1(0x1E),
    /// Digit 2.
    DIGIT_2(0x1F),
    /// Digit 3.
    DIGIT_3(0x20),
    /// Digit 4.
    DIGIT_4(0x21),
    /// Digit 5.
    DIGIT_5(0x22),
    /// Digit 6.
    DIGIT_6(0x23),
    /// Digit 7.
    DIGIT_7(0x24),
    /// Digit 8.
    DIGIT_8(0x25),
    /// Digit 9.
    DIGIT_9(0x26),
    /// F1.
    F1(0x3A),
    /// F2.
    F2(0x3B),
    /// F3.
    F3(0x3C),
    /// F4.
    F4(0x3D),
    /// F5.
    F5(0x3E),
    /// F6.
    F6(0x3F),
    /// F7.
    F7(0x40),
    /// F8.
    F8(0x41),
    /// F9.
    F9(0x42),
    /// F10.
    F10(0x43),
    /// F11.
    F11(0x44),
    /// F12.
    F12(0x45),
    /// F13.
    F13(0x68),
    /// F14.
    F14(0x69),
    /// F15.
    F15(0x6A),
    /// F16.
    F16(0x6B),
    /// F17.
    F17(0x6C),
    /// F18.
    F18(0x6D),
    /// F19.
    F19(0x6E),
    /// F20.
    F20(0x6F),
    /// F21.
    F21(0x70),
    /// F22.
    F22(0x71),
    /// F23.
    F23(0x72),
    /// F24.
    F24(0x73),
    /// Space.
    SPACE(0x2C),
    /// Enter.
    ENTER(0x28),
    /// Escape.
    ESCAPE(0x29),
    /// Tab.
    TAB(0x2B),
    /// Backspace.
    BACKSPACE(0x2A),
    /// Delete.
    DELETE(0x4C),
    /// Insert.
    INSERT(0x49),
    /// Home.
    HOME(0x4A),
    /// End.
    END(0x4D),
    /// Page Up.
    PAGE_UP(0x4B),
    /// Page Down.
    PAGE_DOWN(0x4E),
    /// Left.
    LEFT(0x50),
    /// Right.
    RIGHT(0x4F),
    /// Up.
    UP(0x52),
    /// Down.
    DOWN(0x51),
    /// Print Screen.
    PRINT_SCREEN(0x46),
    /// Pause/Break.
    PAUSE(0x48),
    /// Context menu key.
    CONTEXT_MENU(0x65),
    /// Minus / hyphen.
    MINUS(0x2D),
    /// Equal / plus.
    EQUAL(0x2E),
    /// Left bracket.
    BRACKET_LEFT(0x2F),
    /// Right bracket.
    BRACKET_RIGHT(0x30),
    /// Backslash.
    BACKSLASH(0x31),
    /// Semicolon.
    SEMICOLON(0x33),
    /// Quote / apostrophe.
    QUOTE(0x34),
    /// Backquote / grave accent.
    BACKQUOTE(0x35),
    /// Comma.
    COMMA(0x36),
    /// Period.
    PERIOD(0x37),
    /// Forward slash.
    SLASH(0x38),
    /// Numpad 0.
    NUMPAD_0(0x62),
    /// Numpad 1.
    NUMPAD_1(0x59),
    /// Numpad 2.
    NUMPAD_2(0x5A),
    /// Numpad 3.
    NUMPAD_3(0x5B),
    /// Numpad 4.
    NUMPAD_4(0x5C),
    /// Numpad 5.
    NUMPAD_5(0x5D),
    /// Numpad 6.
    NUMPAD_6(0x5E),
    /// Numpad 7.
    NUMPAD_7(0x5F),
    /// Numpad 8.
    NUMPAD_8(0x60),
    /// Numpad 9.
    NUMPAD_9(0x61),
    /// Numpad multiply.
    NUMPAD_MULTIPLY(0x55),
    /// Numpad add.
    NUMPAD_ADD(0x57),
    /// Numpad subtract.
    NUMPAD_SUBTRACT(0x56),
    /// Numpad decimal.
    NUMPAD_DECIMAL(0x63),
    /// Numpad divide.
    NUMPAD_DIVIDE(0x54),
    /// Media play/pause.
    MEDIA_PLAY_PAUSE(0x0C00CD),
    /// Media stop.
    MEDIA_STOP(0x0C00B7),
    /// Media next track.
    MEDIA_TRACK_NEXT(0x0C00B5),
    /// Media previous track.
    MEDIA_TRACK_PREVIOUS(0x0C00B6),
    /// Audio volume mute.
    AUDIO_VOLUME_MUTE(0x0C00E2),
    /// Audio volume down.
    AUDIO_VOLUME_DOWN(0x0C00EA),
    /// Audio volume up.
    AUDIO_VOLUME_UP(0x0C00E9),
    /// Browser back.
    BROWSER_BACK(0x0C0224),
    /// Browser forward.
    BROWSER_FORWARD(0x0C0225);

    /// Normalized USB HID usage code (Page `0x07` or `0x0C0000`-prefixed Page `0x0C`).
    private final int hidUsageCode;

    /// Associates a key with its platform-neutral USB HID usage code.
    ShortcutKey(int hidUsageCode) {
        this.hidUsageCode = hidUsageCode;
    }

    /// Normalized USB HID usage code matching {@code PhysicalKey}.
    public int hidUsageCode() {
        return hidUsageCode;
    }
}
