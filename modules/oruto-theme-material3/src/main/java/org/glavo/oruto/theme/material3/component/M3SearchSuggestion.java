package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable suggestion row descriptor displayed inside {@link M3SearchView}.
@NotNullByDefault
public record M3SearchSuggestion<T>(
        T value,
        String headline,
        @Nullable String supportingText,
        @Nullable StandardIcon leadingIcon,
        @Nullable String trailingText) {
    /// Rejects null value or headline.
    public M3SearchSuggestion {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(headline, "headline");
    }

    /// Creates a compact suggestion with headline only.
    public static <T> M3SearchSuggestion<T> of(T value, String headline) {
        return new M3SearchSuggestion<>(value, headline, null, StandardIcon.SEARCH, null);
    }

    /// Creates a suggestion with headline, optional supporting copy, leading icon, and trailing text.
    public static <T> M3SearchSuggestion<T> of(T value, String headline, @Nullable String supportingText,
                                               @Nullable StandardIcon leadingIcon, @Nullable String trailingText) {
        return new M3SearchSuggestion<>(value, headline, supportingText, leadingIcon, trailingText);
    }
}
