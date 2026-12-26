package org.glavo.oruto.i18n;

import org.jetbrains.annotations.*;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Currency;
import java.util.Locale;

/// Locale-explicit formatting with no shared mutable formatter state.
@NotNullByDefault
@SuppressWarnings("exports")
public final class LocaleFormatter {
    private LocaleFormatter() {}

    /// Groups an integer according to the locale.
    public static String formatInteger(Locale locale, long value) {
        return NumberFormat.getIntegerInstance(locale).format(value);
    }

    /// Formats a decimal with bounded fraction precision.
    public static String formatNumber(Locale locale, double value, int min, int max) {
        if (min < 0 || max < min || max > 340) throw new IllegalArgumentException("Invalid precision");
        var format = NumberFormat.getNumberInstance(locale);
        format.setMinimumFractionDigits(min);
        format.setMaximumFractionDigits(max);
        return format.format(value);
    }

    /// Formats a ratio as a percentage.
    public static String formatPercent(Locale locale, double value, int max) {
        if (max < 0 || max > 340) throw new IllegalArgumentException("Invalid precision");
        var format = NumberFormat.getPercentInstance(locale);
        format.setMaximumFractionDigits(max);
        return format.format(value);
    }

    /// Uses the specified currency's minor units even outside its home region.
    public static String formatCurrency(Locale locale, double value, String isoCurrencyCode) {
        var currency = Currency.getInstance(isoCurrencyCode);
        var format = NumberFormat.getCurrencyInstance(locale);
        format.setCurrency(currency);
        int digits = currency.getDefaultFractionDigits();
        if (digits >= 0) {
            format.setMinimumFractionDigits(digits);
            format.setMaximumFractionDigits(digits);
        }
        return format.format(value);
    }

    /// Formats a calendar date.
    public static String formatDate(Locale locale, LocalDate date, FormatStyle style) {
        return DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).format(date);
    }

    /// Formats a timestamp in its own time zone.
    public static String formatDateTime(Locale locale, ZonedDateTime time, FormatStyle dateStyle, FormatStyle timeStyle) {
        return DateTimeFormatter.ofLocalizedDateTime(dateStyle, timeStyle).withLocale(locale).format(time);
    }

    /// Uses binary IEC units and localized digits.
    public static String formatByteSize(Locale locale, long bytes) {
        double value = bytes;
        int unit = 0;
        // Promote before formatting so values rounding to 1024.0 display as 1 of the next unit.
        while (unit < 6 && (Math.abs(value) >= 1024 || Math.rint(Math.abs(value) * 10) / 10 >= 1024)) {
            value /= 1024;
            unit++;
        }
        return formatNumber(locale, value, 0, 1) + " " + switch (unit) {
            case 0 -> "B"; case 1 -> "KiB"; case 2 -> "MiB"; case 3 -> "GiB";
            case 4 -> "TiB"; case 5 -> "PiB"; default -> "EiB";
        };
    }
}
