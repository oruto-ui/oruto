package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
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

    /// Full immutable constructor.
    private Badge(WidgetModifiers modifiers, Kind kind, String text,
                      @Nullable ReadableSignal<String> textSignal, int count, int maxCount,
                      @Nullable ReadableIntSignal countSignal, Tone tone) {
        super(modifiers);
        this.kind = kind;
        this.text = text;
        this.textSignal = textSignal;
        this.count = count;
        this.maxCount = maxCount;
        this.countSignal = countSignal;
        this.tone = Objects.requireNonNull(tone, "tone");
    }

    /// Creates a neutral text badge spec.
    public static Badge of(String text) {
        return of(text, Tone.NEUTRAL);
    }

    /// Creates a text badge spec with explicit {@code tone}.
    public static Badge of(String text, Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.TEXT, Objects.requireNonNull(text, "text"),
                null, 0, 99, null, tone);
    }

    /// Creates a reactive text badge spec.
    public static Badge of(ReadableSignal<String> text, Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.REACTIVE_TEXT, "",
                Objects.requireNonNull(text, "text"), 0, 99, null, tone);
    }

    /// Creates a reactive text badge spec with neutral tone.
    public static Badge of(ReadableSignal<String> text) {
        return of(text, Tone.NEUTRAL);
    }

    /// Creates a static count badge spec.
    public static Badge count(int count) {
        return new Badge(WidgetModifiers.EMPTY, Kind.COUNT, "", null, count, 99, null, Tone.NEGATIVE);
    }

    /// Creates a reactive count badge spec capping display at {@code 99+}.
    public static Badge count(ReadableIntSignal count) {
        return count(count, 99);
    }

    /// Creates a reactive count badge spec.
    public static Badge count(ReadableIntSignal count, int max) {
        return new Badge(WidgetModifiers.EMPTY, Kind.REACTIVE_COUNT, "", null, 0, max,
                Objects.requireNonNull(count, "count"), Tone.NEGATIVE);
    }

    /// Creates a status dot badge spec.
    public static Badge dot(Tone tone) {
        return new Badge(WidgetModifiers.EMPTY, Kind.DOT, "", null, 0, 99, null, tone);
    }

    @Override
    protected Badge withModifiers(WidgetModifiers next) {
        return new Badge(next, kind, text, textSignal, count, maxCount, countSignal, tone);
    }

    /// Returns a copy with updated semantic tone.
    public Badge tone(Tone tone) {
        return new Badge(modifiers, kind, text, textSignal, count, maxCount, countSignal, tone);
    }

    @Override
    protected Widget createWidget() {
        return switch (kind) {
            case TEXT -> BadgeWidget.of(text, tone);
            case REACTIVE_TEXT -> BadgeWidget.bind(Objects.requireNonNull(textSignal)::get, tone);
            case COUNT -> BadgeWidget.count(count, tone);
            case REACTIVE_COUNT -> BadgeWidget.count(Objects.requireNonNull(countSignal), maxCount, tone);
            case DOT -> BadgeWidget.dot(tone);
        };
    }
}
