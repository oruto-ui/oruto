package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.*;
/// Non-modifier desktop shortcut keys with the same codes as host key events.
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
    PRINT_SCREEN(44);

    /// Host virtual key.
    private final int code;
    /// Associates a key with its host event code.
    ShortcutKey(int code) { this.code = code; }
    /// Portable host event code.
    public int virtualKey() { return code; }
}
