package org.glavo.oruto.widgets.osk;

import java.util.List;
import org.glavo.oruto.spi.ime.IMEInputMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Built-in compact keyboard layouts for text, symbols, numeric, decimal, email, and URL entry.
@NotNullByDefault
public final class OSKLayouts {
    /// Standard English QWERTY layout with primary and secondary symbol layers.
    private static final OSKLayout QWERTY = new OSKLayout(
            "qwerty",
            "alpha",
            List.of(alphaLayer((OSKRowSpec[]) null), symbolsLayer(), symbols2Layer())
    );

    /// Pure numeric keypad layout.
    private static final OSKLayout NUMERIC = new OSKLayout(
            "numeric",
            "numeric",
            List.of(OSKLayerSpec.of(
                    "numeric",
                    OSKRowSpec.of(
                            OSKKeySpec.text("1", null),
                            OSKKeySpec.text("2", null),
                            OSKKeySpec.text("3", null),
                            OSKKeySpec.action("\u232b", OSKKeyAction.BACKSPACE, 1.25f, true, "Backspace")
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.text("4", null),
                            OSKKeySpec.text("5", null),
                            OSKKeySpec.text("6", null),
                            OSKKeySpec.action("\u21b5", OSKKeyAction.ENTER, 1.25f, false, "Enter")
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.text("7", null),
                            OSKKeySpec.text("8", null),
                            OSKKeySpec.text("9", null),
                            OSKKeySpec.action("\u2304", OSKKeyAction.DISMISS, 1.25f, false, "Dismiss")
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.action("\u25c0", OSKKeyAction.MOVE_LEFT, 1f, true, "Move Left"),
                            OSKKeySpec.text("0", null),
                            OSKKeySpec.action("\u25b6", OSKKeyAction.MOVE_RIGHT, 1f, true, "Move Right"),
                            OSKKeySpec.action("ABC", new OSKKeyAction.SwitchLayer("numeric"), 1.25f, false, "Numeric")
                    )
            ))
    );

    /// Decimal keypad layout with decimal point and minus sign.
    private static final OSKLayout DECIMAL = new OSKLayout(
            "decimal",
            "decimal",
            List.of(OSKLayerSpec.of(
                    "decimal",
                    OSKRowSpec.of(
                            OSKKeySpec.text("1", null),
                            OSKKeySpec.text("2", null),
                            OSKKeySpec.text("3", null),
                            OSKKeySpec.action("\u232b", OSKKeyAction.BACKSPACE, 1.25f, true, "Backspace")
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.text("4", null),
                            OSKKeySpec.text("5", null),
                            OSKKeySpec.text("6", null),
                            OSKKeySpec.text("-", null)
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.text("7", null),
                            OSKKeySpec.text("8", null),
                            OSKKeySpec.text("9", null),
                            OSKKeySpec.action("\u21b5", OSKKeyAction.ENTER, 1.25f, false, "Enter")
                    ),
                    OSKRowSpec.of(
                            OSKKeySpec.text(".", null),
                            OSKKeySpec.text("0", null),
                            OSKKeySpec.action("\u25c0", OSKKeyAction.MOVE_LEFT, 1f, true, "Move Left"),
                            OSKKeySpec.action("\u2304", OSKKeyAction.DISMISS, 1.25f, false, "Dismiss")
                    )
            ))
    );

    /// QWERTY layout augmented with a quick-insert row for email addresses and URLs.
    private static final OSKLayout EMAIL_AND_URL = new OSKLayout(
            "email-url",
            "alpha",
            List.of(
                    alphaLayer(OSKRowSpec.of(
                            OSKKeySpec.text("@", 1f),
                            OSKKeySpec.text(".", 1f),
                            OSKKeySpec.text("/", 1f),
                            OSKKeySpec.text("-", 1f),
                            OSKKeySpec.text("_", 1f),
                            OSKKeySpec.text(".com", 1.5f)
                    )),
                    symbolsLayer(),
                    symbols2Layer()
            )
    );

    /// Utility class.
    private OSKLayouts() {}

    /// Standard three-layer English QWERTY layout (`alpha`, `symbols`, `symbols2`).
    public static OSKLayout qwerty() {
        return QWERTY;
    }

    /// Numeric keypad layout (`0`-`9`, backspace, enter, cursor arrows, dismiss).
    public static OSKLayout numeric() {
        return NUMERIC;
    }

    /// Decimal keypad layout (`0`-`9`, `.`, `-`, backspace, enter, dismiss).
    public static OSKLayout decimal() {
        return DECIMAL;
    }

    /// QWERTY layout with a dedicated quick row for email addresses and URLs.
    public static OSKLayout emailAndURL() {
        return EMAIL_AND_URL;
    }

    /// Selects the most appropriate built-in layout for the requested {@link IMEInputMode}.
    public static OSKLayout forInputMode(IMEInputMode mode) {
        return switch (mode) {
            case NUMERIC -> NUMERIC;
            case EMAIL, URL -> EMAIL_AND_URL;
            case TEXT, SEARCH, PASSWORD -> QWERTY;
        };
    }

    /// Builds the primary alphabetic layer with an optional extra quick row at the top.
    private static OSKLayerSpec alphaLayer(OSKRowSpec @org.jetbrains.annotations.Nullable ... extraTop) {
        var rows = new java.util.ArrayList<OSKRowSpec>();
        if (extraTop != null) {
            for (var row : extraTop) {
                if (row != null) {
                    rows.add(row);
                }
            }
        }
        rows.add(letterRow("qwertyuiop"));
        rows.add(letterRow("asdfghjkl"));
        var third = new java.util.ArrayList<OSKKeySpec>();
        third.add(OSKKeySpec.action("\u21e7", OSKKeyAction.SHIFT, 1.5f, false, "Shift"));
        for (int i = 0; i < 7; i++) {
            String ch = String.valueOf("zxcvbnm".charAt(i));
            third.add(OSKKeySpec.text(ch, ch.toUpperCase(java.util.Locale.ROOT)));
        }
        third.add(OSKKeySpec.action("\u232b", OSKKeyAction.BACKSPACE, 1.5f, true, "Backspace"));
        rows.add(new OSKRowSpec(third));
        rows.add(bottomRow("?123", "symbols"));
        return new OSKLayerSpec("alpha", rows);
    }

    /// Builds the primary symbols and digits layer.
    private static OSKLayerSpec symbolsLayer() {
        return OSKLayerSpec.of(
                "symbols",
                OSKRowSpec.of(
                        OSKKeySpec.text("1", null), OSKKeySpec.text("2", null), OSKKeySpec.text("3", null),
                        OSKKeySpec.text("4", null), OSKKeySpec.text("5", null), OSKKeySpec.text("6", null),
                        OSKKeySpec.text("7", null), OSKKeySpec.text("8", null), OSKKeySpec.text("9", null),
                        OSKKeySpec.text("0", null)
                ),
                OSKRowSpec.of(
                        OSKKeySpec.text("@", null), OSKKeySpec.text("#", null), OSKKeySpec.text("$", null),
                        OSKKeySpec.text("_", null), OSKKeySpec.text("&", null), OSKKeySpec.text("-", null),
                        OSKKeySpec.text("+", null), OSKKeySpec.text("(", null), OSKKeySpec.text(")", null),
                        OSKKeySpec.text("/", null)
                ),
                OSKRowSpec.of(
                        OSKKeySpec.action("=\\<", new OSKKeyAction.SwitchLayer("symbols2"), 1.5f, false, "More Symbols"),
                        OSKKeySpec.text("*", null), OSKKeySpec.text("\"", null), OSKKeySpec.text("'", null),
                        OSKKeySpec.text(":", null), OSKKeySpec.text(";", null), OSKKeySpec.text("!", null),
                        OSKKeySpec.text("?", null),
                        OSKKeySpec.action("\u232b", OSKKeyAction.BACKSPACE, 1.5f, true, "Backspace")
                ),
                bottomRow("ABC", "alpha")
        );
    }

    /// Builds the secondary punctuation layer.
    private static OSKLayerSpec symbols2Layer() {
        return OSKLayerSpec.of(
                "symbols2",
                OSKRowSpec.of(
                        OSKKeySpec.text("~", null), OSKKeySpec.text("`", null), OSKKeySpec.text("|", null),
                        OSKKeySpec.text("\u2022", null), OSKKeySpec.text("\u221a", null), OSKKeySpec.text("\u03c0", null),
                        OSKKeySpec.text("\u00f7", null), OSKKeySpec.text("\u00d7", null), OSKKeySpec.text("\u00b6", null),
                        OSKKeySpec.text("\u0394", null)
                ),
                OSKRowSpec.of(
                        OSKKeySpec.text("\u00a3", null), OSKKeySpec.text("\u00a2", null), OSKKeySpec.text("\u20ac", null),
                        OSKKeySpec.text("\u00a5", null), OSKKeySpec.text("^", null), OSKKeySpec.text("\u00b0", null),
                        OSKKeySpec.text("=", null), OSKKeySpec.text("{", null), OSKKeySpec.text("}", null),
                        OSKKeySpec.text("\\", null)
                ),
                OSKRowSpec.of(
                        OSKKeySpec.action("?123", new OSKKeyAction.SwitchLayer("symbols"), 1.5f, false, "Symbols"),
                        OSKKeySpec.text("%", null), OSKKeySpec.text("\u00a9", null), OSKKeySpec.text("\u00ae", null),
                        OSKKeySpec.text("\u2122", null), OSKKeySpec.text("[", null), OSKKeySpec.text("]", null),
                        OSKKeySpec.text("<", null),
                        OSKKeySpec.action("\u232b", OSKKeyAction.BACKSPACE, 1.5f, true, "Backspace")
                ),
                bottomRow("ABC", "alpha")
        );
    }

    /// Builds a lowercase/uppercase alphabetic row from a character sequence.
    private static OSKRowSpec letterRow(String letters) {
        var keys = new java.util.ArrayList<OSKKeySpec>(letters.length());
        for (int i = 0; i < letters.length(); i++) {
            String ch = String.valueOf(letters.charAt(i));
            keys.add(OSKKeySpec.text(ch, ch.toUpperCase(java.util.Locale.ROOT)));
        }
        return new OSKRowSpec(keys);
    }

    /// Builds the shared bottom action row with layer switch, IME cycle, space, arrows, enter, and dismiss.
    private static OSKRowSpec bottomRow(String switchLabel, String targetLayer) {
        return OSKRowSpec.of(
                OSKKeySpec.action(switchLabel, new OSKKeyAction.SwitchLayer(targetLayer), 1.4f, false, switchLabel),
                OSKKeySpec.action("\ud83c\udf10", OSKKeyAction.CYCLE_INPUT_METHOD, 1.0f, false, "Switch Input Method"),
                OSKKeySpec.action("Space", OSKKeyAction.SPACE, 3.8f, false, "Space"),
                OSKKeySpec.action("\u25c0", OSKKeyAction.MOVE_LEFT, 0.9f, true, "Move Left"),
                OSKKeySpec.action("\u25b6", OSKKeyAction.MOVE_RIGHT, 0.9f, true, "Move Right"),
                OSKKeySpec.action("\u21b5", OSKKeyAction.ENTER, 1.2f, false, "Enter"),
                OSKKeySpec.action("\u2304", OSKKeyAction.DISMISS, 0.9f, false, "Dismiss")
        );
    }
}
