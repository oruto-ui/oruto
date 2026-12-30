package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.text.FontSlant;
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

/// Immutable declarative specification for {@link TextWidget}.
@NotNullByDefault
public final class TextSpec extends AbstractWidgetSpec<TextSpec> {
    /// Static text value when {@link #textSignal} is null.
    private final String text;
    /// Optional reactive text source.
    private final @Nullable ReadableSignal<String> textSignal;
    /// Optional font size slot.
    private final @Nullable FloatProp fontSize;
    /// Optional font weight slot.
    private final @Nullable FloatProp fontWeight;
    /// Optional text color slot.
    private final @Nullable Prop<Color> color;
    /// Optional font family list.
    private final @Nullable @Unmodifiable List<String> fontFamilies;
    /// Optional font slant.
    private final @Nullable FontSlant fontSlant;
    /// Optional paragraph alignment.
    private final @Nullable TextAlign textAlign;
    /// Optional maximum line count.
    private final @Nullable Integer maxLines;
    /// Optional overflow policy.
    private final @Nullable TextOverflow overflow;
    /// Optional line height multiplier.
    private final @Nullable Float lineHeightMultiplier;
    /// Whether text participates in selection regions.
    private final @Nullable Boolean selectable;
    /// Whether text scales with {@code Environment.TEXT_SCALE}.
    private final @Nullable Boolean textScaleAware;
    /// Optional word spacing override.
    private final @Nullable Float wordSpacing;
    /// Optional paragraph formatting and CJK micro-typography.
    private final @Nullable ParagraphFormat paragraphFormat;

    /// Full immutable constructor.
    private TextSpec(
            WidgetModifiers modifiers,
            String text,
            @Nullable ReadableSignal<String> textSignal,
            @Nullable FloatProp fontSize,
            @Nullable FloatProp fontWeight,
            @Nullable Prop<Color> color,
            @Nullable @Unmodifiable List<String> fontFamilies,
            @Nullable FontSlant fontSlant,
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
        this.text = text;
        this.textSignal = textSignal;
        this.fontSize = fontSize;
        this.fontWeight = fontWeight;
        this.color = color;
        this.fontFamilies = fontFamilies;
        this.fontSlant = fontSlant;
        this.textAlign = textAlign;
        this.maxLines = maxLines;
        this.overflow = overflow;
        this.lineHeightMultiplier = lineHeightMultiplier;
        this.selectable = selectable;
        this.textScaleAware = textScaleAware;
        this.wordSpacing = wordSpacing;
        this.paragraphFormat = paragraphFormat;
    }

    /// Creates a static text specification (zero reactive subscriptions).
    public static TextSpec of(String text) {
        return new TextSpec(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a reactive text specification bound directly to {@code signal}.
    public static TextSpec of(ReadableSignal<String> signal) {
        return new TextSpec(WidgetModifiers.EMPTY, "", Objects.requireNonNull(signal, "signal"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected TextSpec withModifiers(WidgetModifiers next) {
        return new TextSpec(next, text, textSignal, fontSize, fontWeight, color, fontFamilies,
                fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier, selectable,
                textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with constant font size.
    public TextSpec fontSize(float value) {
        return new TextSpec(modifiers, text, textSignal, FloatProp.of(value), fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy binding reactive font size.
    public TextSpec fontSize(ReadableFloatSignal signal) {
        return new TextSpec(modifiers, text, textSignal, FloatProp.bind(signal), fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with constant font weight.
    public TextSpec fontWeight(float value) {
        return new TextSpec(modifiers, text, textSignal, fontSize, FloatProp.of(value), color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with constant foreground color.
    public TextSpec color(Color color) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight,
                Prop.of(Objects.requireNonNull(color, "color")), fontFamilies, fontSlant, textAlign,
                maxLines, overflow, lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy binding reactive foreground color.
    public TextSpec color(ReadableSignal<Color> signal) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, Prop.bind(signal),
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy setting the preferred font family fallback list.
    public TextSpec fontFamily(String... families) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                List.of(families), fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy requesting italic styling.
    public TextSpec italic() {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, FontSlant.ITALIC, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with paragraph alignment.
    public TextSpec textAlign(TextAlign align) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, Objects.requireNonNull(align, "align"), maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy capping visible lines.
    public TextSpec maxLines(int maxLines) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with overflow policy.
    public TextSpec overflow(TextOverflow overflow) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, Objects.requireNonNull(overflow, "overflow"),
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy with line height multiplier.
    public TextSpec lineHeightMultiplier(float multiplier) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, multiplier, selectable,
                textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy toggling selection participation.
    public TextSpec selectable(boolean enabled) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                enabled, textScaleAware, wordSpacing, paragraphFormat);
    }

    /// Returns a copy toggling {@code Environment.TEXT_SCALE} responsiveness.
    public TextSpec textScaleAware(boolean enabled) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, enabled, wordSpacing, paragraphFormat);
    }

    /// Returns a copy setting extra word spacing in logical units.
    public TextSpec wordSpacing(float value) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, value, paragraphFormat);
    }

    /// Returns a copy selecting the soft line-wrapping strategy.
    public TextSpec wrapMode(TextWrapMode mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withWrapMode(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting CJK ideograph/alphanumeric optical spacing.
    public TextSpec autospace(TextAutospace mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withAutospace(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting full-width CJK punctuation compression.
    public TextSpec spacingTrim(TextSpacingTrim mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withSpacingTrim(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting first-line indent (or negative hanging indent).
    public TextSpec firstLineIndent(float value) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withFirstLineIndent(value);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy toggling hanging punctuation.
    public TextSpec hangingPunctuation(boolean enabled) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withHangingPunctuation(enabled);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting custom tab stops.
    public TextSpec tabStops(@Nullable TabStops stops) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withTabStops(stops);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy replacing {@link ParagraphFormat}.
    private TextSpec withParagraphFormat(ParagraphFormat fmt) {
        return new TextSpec(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, fmt);
    }

    @Override
    protected Widget createWidget() {
        TextWidget widget = textSignal != null ? TextWidget.bind(textSignal::get) : TextWidget.of(text);
        if (fontSize != null || fontWeight != null || color != null) {
            widget.style(b -> {
                if (fontSize != null) fontSize.bindStyle(b, StyleKey.FONT_SIZE);
                if (fontWeight != null) fontWeight.bindStyle(b, StyleKey.FONT_WEIGHT);
                if (color != null) color.bindStyle(b, StyleKey.FOREGROUND);
            });
        }
        if (fontFamilies != null) widget.fontFamily(fontFamilies.toArray(String[]::new));
        if (fontSlant != null) widget.slant(fontSlant);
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
