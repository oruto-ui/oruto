package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextOverflow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link RichTextWidget}.
@NotNullByDefault
public final class RichTextSpec extends AbstractWidgetSpec<RichTextSpec> {
    /// Static span list when {@link #spansSignal} is null.
    private final @Unmodifiable List<TextSpan> spans;
    /// Optional reactive span source.
    private final @Nullable ReadableSignal<@Unmodifiable List<TextSpan>> spansSignal;
    /// Optional paragraph alignment.
    private final @Nullable TextAlign textAlign;
    /// Optional maximum line count.
    private final @Nullable Integer maxLines;
    /// Optional overflow policy.
    private final @Nullable TextOverflow overflow;
    /// Optional line height multiplier.
    private final @Nullable Float lineHeightMultiplier;
    /// Optional selection flag.
    private final @Nullable Boolean selectable;
    /// Optional text-scale responsiveness flag.
    private final @Nullable Boolean textScaleAware;

    /// Full immutable constructor.
    private RichTextSpec(
            WidgetModifiers modifiers,
            @Unmodifiable List<TextSpan> spans,
            @Nullable ReadableSignal<@Unmodifiable List<TextSpan>> spansSignal,
            @Nullable TextAlign textAlign,
            @Nullable Integer maxLines,
            @Nullable TextOverflow overflow,
            @Nullable Float lineHeightMultiplier,
            @Nullable Boolean selectable,
            @Nullable Boolean textScaleAware
    ) {
        super(modifiers);
        this.spans = spans;
        this.spansSignal = spansSignal;
        this.textAlign = textAlign;
        this.maxLines = maxLines;
        this.overflow = overflow;
        this.lineHeightMultiplier = lineHeightMultiplier;
        this.selectable = selectable;
        this.textScaleAware = textScaleAware;
    }

    /// Creates a static rich-text specification.
    public static RichTextSpec of(List<TextSpan> spans) {
        return new RichTextSpec(WidgetModifiers.EMPTY, List.copyOf(spans), null, null, null, null, null, null, null);
    }

    /// Creates a static rich-text specification from varargs spans.
    public static RichTextSpec of(TextSpan... spans) {
        return of(List.of(spans));
    }

    /// Creates a reactive rich-text specification bound to {@code signal}.
    public static RichTextSpec of(ReadableSignal<@Unmodifiable List<TextSpan>> signal) {
        return new RichTextSpec(WidgetModifiers.EMPTY, List.of(), Objects.requireNonNull(signal, "signal"),
                null, null, null, null, null, null);
    }

    @Override
    protected RichTextSpec withModifiers(WidgetModifiers next) {
        return new RichTextSpec(next, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware);
    }

    /// Returns a copy with paragraph alignment.
    public RichTextSpec textAlign(TextAlign align) {
        return new RichTextSpec(modifiers, spans, spansSignal, Objects.requireNonNull(align, "align"),
                maxLines, overflow, lineHeightMultiplier, selectable, textScaleAware);
    }

    /// Returns a copy capping visible lines.
    public RichTextSpec maxLines(int maxLines) {
        return new RichTextSpec(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware);
    }

    /// Returns a copy with overflow policy.
    public RichTextSpec overflow(TextOverflow overflow) {
        return new RichTextSpec(modifiers, spans, spansSignal, textAlign, maxLines,
                Objects.requireNonNull(overflow, "overflow"), lineHeightMultiplier, selectable, textScaleAware);
    }

    /// Returns a copy with line height multiplier.
    public RichTextSpec lineHeightMultiplier(float multiplier) {
        return new RichTextSpec(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                multiplier, selectable, textScaleAware);
    }

    /// Returns a copy toggling selection participation.
    public RichTextSpec selectable(boolean enabled) {
        return new RichTextSpec(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, enabled, textScaleAware);
    }

    /// Returns a copy toggling text scale responsiveness.
    public RichTextSpec textScaleAware(boolean enabled) {
        return new RichTextSpec(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, enabled);
    }

    @Override
    protected Widget createWidget() {
        var widget = spansSignal != null ? RichTextWidget.bind(spansSignal::get) : RichTextWidget.of(spans);
        if (textAlign != null) widget.textAlign(textAlign);
        if (maxLines != null) widget.maxLines(maxLines);
        if (overflow != null) widget.overflow(overflow);
        if (lineHeightMultiplier != null) widget.lineHeightMultiplier(lineHeightMultiplier);
        if (selectable != null) widget.selectable(selectable);
        if (textScaleAware != null) widget.textScaleAware(textScaleAware);
        return widget;
    }
}
