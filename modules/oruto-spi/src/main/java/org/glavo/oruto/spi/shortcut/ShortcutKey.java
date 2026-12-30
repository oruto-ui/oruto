package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.NotNullByDefault;

/// Non-modifier desktop shortcut keys aligned with portable virtual key codes.
@NotNullByDefault
public enum ShortcutKey {
    /// A.
    A(65),
    /// B.
    B(66),
    /// C.
    C(67),
    /// D.
    D(68),
    /// E.
    E(69),
    /// F.
    F(70),
    /// G.
    G(71),
    /// H.
    H(72),
    /// I.
    I(73),
    /// J.
    J(74),
    /// K.
    K(75),
    /// L.
    L(76),
    /// M.
    M(77),
    /// N.
    N(78),
    /// O.
    O(79),
    /// P.
    P(80),
    /// Q.
    Q(81),
    /// R.
    R(82),
    /// S.
    S(83),
    /// T.
    T(84),
    /// U.
    U(85),
    /// V.
    V(86),
    /// W.
    W(87),
    /// X.
    X(88),
    /// Y.
    Y(89),
    /// Z.
    Z(90),
    /// Digit 0.
    DIGIT_0(48),
    /// Digit 1.
    DIGIT_1(49),
    /// Digit 2.
    DIGIT_2(50),
    /// Digit 3.
    DIGIT_3(51),
    /// Digit 4.
    DIGIT_4(52),
    /// Digit 5.
    DIGIT_5(53),
    /// Digit 6.
    DIGIT_6(54),
    /// Digit 7.
    DIGIT_7(55),
    /// Digit 8.
    DIGIT_8(56),
    /// Digit 9.
    DIGIT_9(57),
    /// F1.
    F1(112),
    /// F2.
    F2(113),
    /// F3.
    F3(114),
    /// F4.
    F4(115),
    /// F5.
    F5(116),
    /// F6.
    F6(117),
    /// F7.
    F7(118),
    /// F8.
    F8(119),
    /// F9.
    F9(120),
    /// F10.
    F10(121),
    /// F11.
    F11(122),
    /// F12.
    F12(123),
    /// F13.
    F13(124),
    /// F14.
    F14(125),
    /// F15.
    F15(126),
    /// F16.
    F16(127),
    /// F17.
    F17(128),
    /// F18.
    F18(129),
    /// F19.
    F19(130),
    /// F20.
    F20(131),
    /// F21.
    F21(132),
    /// F22.
    F22(133),
    /// F23.
    F23(134),
    /// F24.
    F24(135),
    /// Space.
    SPACE(32),
    /// Enter.
    ENTER(13),
    /// Escape.
    ESCAPE(27),
    /// Tab.
    TAB(9),
    /// Backspace.
    BACKSPACE(8),
    /// Delete.
    DELETE(46),
    /// Insert.
    INSERT(45),
    /// Home.
    HOME(36),
    /// End.
    END(35),
    /// Page Up.
    PAGE_UP(33),
    /// Page Down.
    PAGE_DOWN(34),
    /// Left.
    LEFT(37),
    /// Right.
    RIGHT(39),
    /// Up.
    UP(38),
    /// Down.
    DOWN(40),
    /// Print Screen.
    PRINT_SCREEN(44),
    /// Pause/Break.
    PAUSE(19),
    /// Context menu key.
    CONTEXT_MENU(93),
    /// Minus / hyphen.
    MINUS(189),
    /// Equal / plus.
    EQUAL(187),
    /// Left bracket.
    BRACKET_LEFT(219),
    /// Right bracket.
    BRACKET_RIGHT(221),
    /// Backslash.
    BACKSLASH(220),
    /// Semicolon.
    SEMICOLON(186),
    /// Quote / apostrophe.
    QUOTE(222),
    /// Backquote / grave accent.
    BACKQUOTE(192),
    /// Comma.
    COMMA(188),
    /// Period.
    PERIOD(190),
    /// Forward slash.
    SLASH(191),
    /// Numpad 0.
    NUMPAD_0(96),
    /// Numpad 1.
    NUMPAD_1(97),
    /// Numpad 2.
    NUMPAD_2(98),
    /// Numpad 3.
    NUMPAD_3(99),
    /// Numpad 4.
    NUMPAD_4(100),
    /// Numpad 5.
    NUMPAD_5(101),
    /// Numpad 6.
    NUMPAD_6(102),
    /// Numpad 7.
    NUMPAD_7(103),
    /// Numpad 8.
    NUMPAD_8(104),
    /// Numpad 9.
    NUMPAD_9(105),
    /// Numpad multiply.
    NUMPAD_MULTIPLY(106),
    /// Numpad add.
    NUMPAD_ADD(107),
    /// Numpad subtract.
    NUMPAD_SUBTRACT(109),
    /// Numpad decimal.
    NUMPAD_DECIMAL(110),
    /// Numpad divide.
    NUMPAD_DIVIDE(111),
    /// Media play/pause.
    MEDIA_PLAY_PAUSE(179),
    /// Media stop.
    MEDIA_STOP(178),
    /// Media next track.
    MEDIA_TRACK_NEXT(176),
    /// Media previous track.
    MEDIA_TRACK_PREVIOUS(177),
    /// Audio volume mute.
    AUDIO_VOLUME_MUTE(173),
    /// Audio volume down.
    AUDIO_VOLUME_DOWN(174),
    /// Audio volume up.
    AUDIO_VOLUME_UP(175),
    /// Browser back.
    BROWSER_BACK(166),
    /// Browser forward.
    BROWSER_FORWARD(167);

    /// Host virtual key.
    private final int code;

    /// Associates a key with its host event code.
    ShortcutKey(int code) { this.code = code; }

    /// Portable host event code.
    public int virtualKey() { return code; }
}
