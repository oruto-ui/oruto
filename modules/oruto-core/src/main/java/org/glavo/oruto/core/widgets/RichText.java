package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextWrapMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link RichTextWidget}.
@NotNullByDefault
public final class RichText extends AbstractWidgetSpec<RichText> {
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
    /// Optional word spacing override.
    private final @Nullable Float wordSpacing;
    /// Optional paragraph formatting and CJK micro-typography.
    private final @Nullable ParagraphFormat paragraphFormat;

    /// Full immutable constructor.
    private RichText(
            WidgetModifiers modifiers,
            @Unmodifiable List<TextSpan> spans,
            @Nullable ReadableSignal<@Unmodifiable List<TextSpan>> spansSignal,
            @Nullable TextAlign textAlign,
            @Nullable Integer maxLines,
            @Nullable TextOverflow overflow,
            @Nullable Float lineHeightMultiplier,
            @Nullable Boolean selectable,
            @Nullable Boolean textScaleAware,
            @Nullable Float wordSpacing,
            @Nullable ParagraphFormat paragraphFormat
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
        this.wordSpacing = wordSpacing;
        this.paragraphFormat = paragraphFormat;
    }

    /// Creates a static rich-text specification.
    public static RichText of(List<TextSpan> spans) {
        return new RichText(WidgetModifiers.EMPTY, List.copyOf(spans), null, null, null, null, null, null, null, null, null);
    }

    /// Creates a static rich-text specification from varargs spans.
    public static RichText of(TextSpan... spans) {
        return of(List.of(spans));
    }

    /// Creates a reactive rich-text specification bound to {@code signal}.
    public static RichText of(ReadableSignal<@Unmodifiable List<TextSpan>> signal) {
        return new RichText(WidgetModifiers.EMPTY, List.of(), Objects.requireNonNull(signal, "signal"),
                null, null, null, null, null, null, null, null);
    }

    @Override
    protected RichText withModifiers(WidgetModifiers next) {
        return new RichText(next, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with paragraph alignment.
    public RichText textAlign(TextAlign align) {
        return new RichText(modifiers, spans, spansSignal, Objects.requireNonNull(align, "align"),
                maxLines, overflow, lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy capping visible lines.
    public RichText maxLines(int maxLines) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with overflow policy.
    public RichText overflow(TextOverflow overflow) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines,
                Objects.requireNonNull(overflow, "overflow"), lineHeightMultiplier, selectable,
                textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with line height multiplier.
    public RichText lineHeightMultiplier(float multiplier) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                multiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy toggling selection participation.
    public RichText selectable(boolean enabled) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, enabled, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy toggling text scale responsiveness.
    public RichText textScaleAware(boolean enabled) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, enabled, wordSpacing, paragraphFormat);
    }

    /// Returns a copy setting extra word spacing in logical units.
    public RichText wordSpacing(float value) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, value, paragraphFormat);
    }

    /// Returns a copy selecting the soft line-wrapping strategy.
    public RichText wrapMode(TextWrapMode mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withWrapMode(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting CJK ideograph/alphanumeric optical spacing.
    public RichText autospace(TextAutospace mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withAutospace(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting full-width CJK punctuation compression.
    public RichText spacingTrim(TextSpacingTrim mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withSpacingTrim(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting first-line indent (or negative hanging indent).
    public RichText firstLineIndent(float value) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withFirstLineIndent(value);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy toggling hanging punctuation.
    public RichText hangingPunctuation(boolean enabled) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withHangingPunctuation(enabled);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting custom tab stops.
    public RichText tabStops(@Nullable TabStops stops) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withTabStops(stops);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy replacing {@link ParagraphFormat}.
    private RichText withParagraphFormat(ParagraphFormat fmt) {
        return new RichText(modifiers, spans, spansSignal, textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, fmt);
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
        if (wordSpacing != null) widget.wordSpacing(wordSpacing);
        if (paragraphFormat != null) {
            widget.wrapMode(paragraphFormat.wrapMode());
            widget.autospace(paragraphFormat.autospace());
            widget.spacingTrim(paragraphFormat.spacingTrim());
            widget.firstLineIndent(paragraphFormat.firstLineIndent());
            widget.hangingPunctuation(paragraphFormat.hangingPunctuation());
            widget.tabStops(paragraphFormat.tabStops());
        }
        return widget;
    }
}
