package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link BadgeWidget}.
@NotNullByDefault
public final class Badge extends AbstractWidgetSpec<Badge> {
    /// Badge kind discriminator.
    private enum Kind { TEXT, REACTIVE_TEXT, COUNT, REACTIVE_COUNT, DOT }

    /// Badge kind.
    private final Kind kind;
    /// Static text label.
    private final String text;
    /// Optional reactive text source.
    private final @Nullable ReadableSignal<String> textSignal;
    /// Static count or max cap.
    private final int count;
    /// Max display cap for count badges.
    private final int maxCount;
    /// Optional reactive count source.
    private final @Nullable ReadableIntSignal countSignal;
    /// Semantic tone.
    private final Tone tone;
    /// Optional visual treatment variant.
    private final @Nullable BadgeVariant variant;
    /// Optional leading icon.
    private final @Nullable StandardIcon icon;
    /// Optional control size override.
    private final @Nullable ControlSize size;
    /// Optional zero-display flag.
    private final @Nullable Boolean showZero;

    /// Full immutable constructor.
    private Badge(WidgetModifiers modifiers, Kind kind, String text,
                  @Nullable ReadableSignal<String> textSignal, int count, int maxCount,
                  @Nullable ReadableIntSignal countSignal, Tone tone,
                  @Nullable BadgeVariant variant, @Nullable StandardIcon icon,
                  @Nullable ControlSize size, @Nullable Boolean showZero) {
        super(modifiers);
        this.kind = kind;
        this.text = text;
        this.textSignal = textSignal;
        this.count = count;
        this.maxCount = maxCount;
        this.countSignal = countSignal;
        this.tone = Objects.requireNonNull(tone, "tone");
        this.variant = variant;
        this.icon = icon;
        this.size = size;
        this.showZero = showZero;
    }

    /// Creates a neutral text badge spec.
    public static Badge of(String text) {
        return of(text, Tone.NEUTRAL);
    }

    /// Creates a text badge spec with explicit {@code tone}.
    public static Badge of(String text, Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.TEXT, Objects.requireNonNull(text, "text"),
                null, 0, 99, null, tone, null, null, null, null);
    }

    /// Creates a reactive text badge spec.
    public static Badge of(ReadableSignal<String> text, Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.REACTIVE_TEXT, "",
                Objects.requireNonNull(text, "text"), 0, 99, null, tone, null, null, null, null);
    }

    /// Creates a reactive text badge spec with neutral tone.
    public static Badge of(ReadableSignal<String> text) {
        return of(text, Tone.NEUTRAL);
    }

    /// Creates a static count badge spec.
    public static Badge count(int count) {
        return new Badge(WidgetModifiers.EMPTY, Kind.COUNT, "", null, count, 99, null,
                Tone.NEGATIVE, null, null, null, null);
    }

    /// Creates a reactive count badge spec capping display at {@code 99+}.
    public static Badge count(ReadableIntSignal count) {
        return count(count, 99);
    }

    /// Creates a reactive count badge spec.
    public static Badge count(ReadableIntSignal count, int max) {
        return new Badge(WidgetModifiers.EMPTY, Kind.REACTIVE_COUNT, "", null, 0, max,
                Objects.requireNonNull(count, "count"), Tone.NEGATIVE, null, null, null, null);
    }

    /// Creates a status dot badge spec.
    public static Badge dot(Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.DOT, "", null, 0, 99, null,
                tone, null, null, null, null);
    }

    @Override
    protected Badge withModifiers(WidgetModifiers next) {
        return new Badge(next, kind, text, textSignal, count, maxCount, countSignal,
                tone, variant, icon, size, showZero);
    }

    /// Returns a copy with updated semantic tone.
    public Badge tone(Tone tone) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal,
                tone, variant, icon, size, showZero);
    }

    /// Returns a copy configuring surface variant.
    public Badge variant(BadgeVariant value) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal,
                tone, Objects.requireNonNull(value, "value"), icon, size, showZero);
    }

    /// Returns a copy configuring an optional leading icon.
    public Badge icon(@Nullable StandardIcon value) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal,
                tone, variant, value, size, showZero);
    }

    /// Returns a copy configuring badge size.
    public Badge size(ControlSize value) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal,
                tone, variant, icon, Objects.requireNonNull(value, "value"), showZero);
    }

    /// Returns a copy toggling display of zero counts.
    public Badge showZero(boolean value) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal,
                tone, variant, icon, size, value);
    }

    @Override
    protected Widget createWidget() {
        var badge = switch (kind) {
            case TEXT -> BadgeWidget.of(text, tone);
            case REACTIVE_TEXT -> BadgeWidget.bind(Objects.requireNonNull(textSignal)::get, tone);
            case COUNT -> BadgeWidget.count(count, tone);
            case REACTIVE_COUNT -> BadgeWidget.count(Objects.requireNonNull(countSignal), maxCount, tone);
            case DOT -> BadgeWidget.dot(tone);
        };
        if (variant != null) badge.variant(variant);
        if (icon != null) badge.icon(icon);
        if (size != null) badge.size(size);
        if (showZero != null) badge.showZero(showZero);
        return badge;
    }
}
