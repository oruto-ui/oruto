package org.glavo.oruto.example.common;

import org.glavo.oruto.i18n.LocaleMatcher;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared locale catalog, directionality, and writing-mode helpers for standalone Oruto examples.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ExampleLocales {
    /// Supported locales in menu display order: English, Simplified Chinese, Japanese, Arabic, and Traditional Mongolian.
    public static final @Unmodifiable List<Locale> SUPPORTED = List.of(
            Locale.ENGLISH,
            Locale.SIMPLIFIED_CHINESE,
            Locale.JAPANESE,
            Locale.forLanguageTag("ar"),
            Locale.forLanguageTag("mn-Mong"));

    /// Utility container only.
    private ExampleLocales() {}

    /// Resolves `requested` (or the JVM display locale when null) against `SUPPORTED`, falling back to English.
    public static Locale resolve(@Nullable Locale requested) {
        var target = requested == null ? Locale.getDefault(Locale.Category.DISPLAY) : requested;
        return LocaleMatcher.resolve(target, SUPPORTED, Locale.ENGLISH);
    }

    /// Resolves a CLI `--locale` BCP 47 tag (`system`, null, or blank uses the JVM display locale).
    public static Locale resolveTag(@Nullable String tag) {
        if (tag == null || tag.isBlank() || tag.equalsIgnoreCase("system")) return resolve(null);
        return resolve(Locale.forLanguageTag(tag));
    }

    /// Returns the natural writing mode for `locale` (`VERTICAL_LR` for Traditional Mongolian).
    public static WritingMode writingModeFor(Locale locale) {
        return "Mong".equals(locale.getScript()) ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB;
    }

    /// Returns the base bidirectional text direction for `locale` (`RTL` for Arabic and other RTL scripts).
    public static TextDirection textDirectionFor(Locale locale) {
        return LocaleMatcher.isRightToLeft(locale) ? TextDirection.RTL : TextDirection.LTR;
    }

    /// Returns true when `locale` uses a vertical writing mode.
    public static boolean isVertical(Locale locale) {
        return writingModeFor(locale).isVertical();
    }

    /// Returns the native self-name displayed in language switchers.
    public static String nativeLabel(Locale locale) {
        return switch (locale.getLanguage()) {
            case "zh" -> "简体中文";
            case "ja" -> "日本語";
            case "ar" -> "العربية";
            case "mn" -> "ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ";
            default -> "English";
        };
    }
}
