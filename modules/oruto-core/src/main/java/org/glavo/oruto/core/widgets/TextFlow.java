package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextOverflow;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link TextFlowWidget}.
///
/// Materializes fresh embedded child widgets on every {@link #materialize()} call.
@NotNullByDefault
public final class TextFlow extends AbstractWidgetSpec<TextFlow> {
    /// Static inline items when not driven by a signal.
    private final @Unmodifiable List<InlineItem> items;
    /// Optional reactive inline item signal.
    private final @Nullable ReadableSignal<@Unmodifiable List<InlineItem>> itemsSignal;
    /// Optional text alignment.
    private final @Nullable TextAlign textAlign;
    /// Optional line height multiplier.
    private final @Nullable Float lineHeightMultiplier;
    /// Optional max visible lines.
    private final @Nullable Integer maxLines;
    /// Optional overflow policy.
    private final @Nullable TextOverflow overflow;
    /// Optional selectability flag.
    private final @Nullable Boolean selectable;
    /// Optional text-scale awareness flag.
    private final @Nullable Boolean textScaleAware;
    /// Optional word spacing.
    private final @Nullable Float wordSpacing;
    /// Optional paragraph format configuration.
    private final @Nullable ParagraphFormat paragraphFormat;
    /// Optional hyphenation override.
    private final @Nullable Hyphens hyphens;

    /// Full immutable constructor.
    private TextFlow(
            WidgetModifiers modifiers,
            List<InlineItem> items,
            @Nullable ReadableSignal<@Unmodifiable List<InlineItem>> itemsSignal,
            @Nullable TextAlign textAlign,
            @Nullable Float lineHeightMultiplier,
            @Nullable Integer maxLines,
            @Nullable TextOverflow overflow,
            @Nullable Boolean selectable,
            @Nullable Boolean textScaleAware,
            @Nullable Float wordSpacing,
            @Nullable ParagraphFormat paragraphFormat,
            @Nullable Hyphens hyphens
    ) {
        super(modifiers);
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.itemsSignal = itemsSignal;
        this.textAlign = textAlign;
        this.lineHeightMultiplier = lineHeightMultiplier;
        this.maxLines = maxLines;
        this.overflow = overflow;
        this.selectable = selectable;
        this.textScaleAware = textScaleAware;
        this.wordSpacing = wordSpacing;
        this.paragraphFormat = paragraphFormat;
        this.hyphens = hyphens;
    }

    /// Creates a static flow spec from a list of items.
    public static TextFlow of(List<InlineItem> items) {
        return new TextFlow(WidgetModifiers.EMPTY, items, null,
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a static flow spec from varargs items.
    public static TextFlow of(InlineItem... items) {
        return of(List.of(Objects.requireNonNull(items, "items")));
    }

    /// Creates a reactive flow spec bound to {@code signal}.
    public static TextFlow of(ReadableSignal<@Unmodifiable List<InlineItem>> signal) {
        Objects.requireNonNull(signal, "signal");
        return new TextFlow(WidgetModifiers.EMPTY, List.of(), signal,
                null, null, null, null, null, null, null, null, null);
    }

    /// Creates a plain text {@link InlineItem}.
    public static InlineItem.Text inlineText(String text) {
        return InlineItem.text(text);
    }

    /// Creates a styled span {@link InlineItem}.
    public static InlineItem.Text inlineText(TextSpan span) {
        return InlineItem.text(span);
    }

    /// Creates a baseline-aligned inline widget {@link InlineItem}.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget) {
        return InlineItem.embed(widget);
    }

    /// Creates an aligned inline widget {@link InlineItem} with explicit clipboard copy text.
    public static InlineItem.Embed inlineEmbed(WidgetSpec widget, InlineAlignment alignment, String copyText) {
        return InlineItem.embed(widget, alignment, copyText);
    }

    @Override
    protected TextFlow withModifiers(WidgetModifiers next) {
        return new TextFlow(next, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, selectable, textScaleAware, wordSpacing, paragraphFormat, hyphens);
    }

    /// Returns a copy setting paragraph text alignment.
    public TextFlow textAlign(TextAlign align) {
        return new TextFlow(modifiers, items, itemsSignal, Objects.requireNonNull(align, "align"),
                lineHeightMultiplier, maxLines, overflow, selectable, textScaleAware, wordSpacing,
                paragraphFormat, hyphens);
    }

    /// Returns a copy setting line-height multiplier.
    public TextFlow lineHeightMultiplier(float multiplier) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, multiplier,
                maxLines, overflow, selectable, textScaleAware, wordSpacing, paragraphFormat, hyphens);
    }

    /// Returns a copy setting max visible line count.
    public TextFlow maxLines(int lines) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                lines, overflow, selectable, textScaleAware, wordSpacing, paragraphFormat, hyphens);
    }

    /// Returns a copy setting last-line overflow behavior.
    public TextFlow overflow(TextOverflow value) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, Objects.requireNonNull(value, "value"), selectable, textScaleAware, wordSpacing,
                paragraphFormat, hyphens);
    }

    /// Returns a copy toggling selection participation.
    public TextFlow selectable(boolean enabled) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, enabled, textScaleAware, wordSpacing, paragraphFormat, hyphens);
    }

    /// Returns a copy toggling {@code Environment.TEXT_SCALE} awareness.
    public TextFlow textScaleAware(boolean enabled) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, selectable, enabled, wordSpacing, paragraphFormat, hyphens);
    }

    /// Returns a copy setting word spacing.
    public TextFlow wordSpacing(float value) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, selectable, textScaleAware, value, paragraphFormat, hyphens);
    }

    /// Returns a copy applying a {@link ParagraphFormat}.
    public TextFlow paragraphFormat(ParagraphFormat format) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, selectable, textScaleAware, wordSpacing,
                Objects.requireNonNull(format, "format"), hyphens);
    }

    /// Returns a copy overriding hyphenation.
    public TextFlow hyphens(Hyphens value) {
        return new TextFlow(modifiers, items, itemsSignal, textAlign, lineHeightMultiplier,
                maxLines, overflow, selectable, textScaleAware, wordSpacing, paragraphFormat,
                Objects.requireNonNull(value, "value"));
    }

    @Override
    protected Widget createWidget() {
        var flow = itemsSignal != null ? TextFlowWidget.bind(itemsSignal) : TextFlowWidget.of(items);
        if (textAlign != null) flow.textAlign(textAlign);
        if (lineHeightMultiplier != null) flow.lineHeightMultiplier(lineHeightMultiplier);
        if (maxLines != null) flow.maxLines(maxLines);
        if (overflow != null) flow.overflow(overflow);
        if (selectable != null) flow.selectable(selectable);
        if (textScaleAware != null) flow.textScaleAware(textScaleAware);
        if (wordSpacing != null) flow.wordSpacing(wordSpacing);
        if (paragraphFormat != null) flow.paragraphFormat(paragraphFormat);
        if (hyphens != null) flow.hyphens(hyphens);
        return flow;
    }
}
