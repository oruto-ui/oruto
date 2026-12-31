package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.Prop;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextWrapMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link TextWidget}.
@NotNullByDefault
public final class Text extends AbstractWidgetSpec<Text> {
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
    /// Optional letter spacing override.
    private final @Nullable Float letterSpacing;
    /// Optional text decoration override.
    private final @Nullable TextDecoration decoration;
    /// Optional hyphenation override.
    private final @Nullable Hyphens hyphens;
    /// Optional font synthesis override.
    private final @Nullable FontSynthesis fontSynthesis;
    /// Optional OpenType font features.
    private final @Nullable @Unmodifiable List<FontFeature> fontFeatures;
    /// Optional explicit font fallback chain.
    private final @Nullable FontFallbackChain fonts;
    /// Optional paragraph formatting and CJK micro-typography.
    private final @Nullable ParagraphFormat paragraphFormat;
    /// Optional compositor-driven single-line marquee configuration.
    private final @Nullable TextMarqueeConfig marquee;

    /// Full immutable constructor.
    private Text(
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
            @Nullable Float letterSpacing,
            @Nullable TextDecoration decoration,
            @Nullable Hyphens hyphens,
            @Nullable FontSynthesis fontSynthesis,
            @Nullable @Unmodifiable List<FontFeature> fontFeatures,
            @Nullable FontFallbackChain fonts,
            @Nullable ParagraphFormat paragraphFormat,
            @Nullable TextMarqueeConfig marquee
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
        this.letterSpacing = letterSpacing;
        this.decoration = decoration;
        this.hyphens = hyphens;
        this.fontSynthesis = fontSynthesis;
        this.fontFeatures = fontFeatures;
        this.fonts = fonts;
        this.paragraphFormat = paragraphFormat;
        this.marquee = marquee;
    }

    /// Backwards-compatible internal constructor keeping {@code marquee = null}.
    private Text(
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
            @Nullable Float letterSpacing,
            @Nullable TextDecoration decoration,
            @Nullable Hyphens hyphens,
            @Nullable FontSynthesis fontSynthesis,
            @Nullable @Unmodifiable List<FontFeature> fontFeatures,
            @Nullable FontFallbackChain fonts,
            @Nullable ParagraphFormat paragraphFormat
    ) {
        this(modifiers, text, textSignal, fontSize, fontWeight, color, fontFamilies, fontSlant,
                textAlign, maxLines, overflow, lineHeightMultiplier, selectable, textScaleAware,
                wordSpacing, letterSpacing, decoration, hyphens, fontSynthesis, fontFeatures,
                fonts, paragraphFormat, null);
    }

    /// Creates a static text specification (zero reactive subscriptions).
    public static Text of(String text) {
        return new Text(WidgetModifiers.EMPTY, Objects.requireNonNull(text, "text"),
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    /// Creates a reactive text specification bound directly to {@code signal}.
    public static Text of(ReadableSignal<String> signal) {
        return new Text(WidgetModifiers.EMPTY, "", Objects.requireNonNull(signal, "signal"),
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }

    @Override
    protected Text withModifiers(WidgetModifiers next) {
        return new Text(next, text, textSignal, fontSize, fontWeight, color, fontFamilies,
                fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier, selectable,
                textScaleAware, wordSpacing, letterSpacing, decoration, hyphens, fontSynthesis,
                fontFeatures, fonts, paragraphFormat, marquee);
    }

    /// Returns a copy configuring compositor-driven single-line marquee scrolling.
    public Text marquee(TextMarqueeConfig config) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color, fontFamilies,
                fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier, selectable,
                textScaleAware, wordSpacing, letterSpacing, decoration, hyphens, fontSynthesis,
                fontFeatures, fonts, paragraphFormat, Objects.requireNonNull(config, "config"));
    }

    /// Returns a copy enabling a marquee mode with standard trigger, speed, dwell, and gap defaults.
    public Text marquee(TextMarqueeMode mode) {
        return marquee(TextMarqueeConfig.ofMode(mode));
    }

    /// Returns a copy with constant font size.
    public Text fontSize(float value) {
        return new Text(modifiers, text, textSignal, FloatProp.of(value), fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy binding reactive font size.
    public Text fontSize(ReadableFloatSignal signal) {
        return new Text(modifiers, text, textSignal, FloatProp.bind(signal), fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy with constant font weight.
    public Text fontWeight(float value) {
        return new Text(modifiers, text, textSignal, fontSize, FloatProp.of(value), color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy binding reactive font weight.
    public Text fontWeight(ReadableFloatSignal signal) {
        return new Text(modifiers, text, textSignal, fontSize, FloatProp.bind(signal), color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy with constant foreground color.
    public Text color(Color color) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight,
                Prop.of(Objects.requireNonNull(color, "color")), fontFamilies, fontSlant, textAlign,
                maxLines, overflow, lineHeightMultiplier, selectable, textScaleAware, wordSpacing,
                letterSpacing, decoration, hyphens, fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy binding reactive foreground color.
    public Text color(ReadableSignal<Color> signal) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, Prop.bind(signal),
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy setting the preferred font family fallback list.
    public Text fontFamily(String... families) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                List.of(families), fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy requesting italic styling.
    public Text italic() {
        return slant(FontSlant.ITALIC);
    }

    /// Returns a copy setting the preferred font slant.
    public Text slant(FontSlant slant) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, Objects.requireNonNull(slant, "slant"), textAlign, maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, letterSpacing,
                decoration, hyphens, fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy with paragraph alignment.
    public Text textAlign(TextAlign align) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, Objects.requireNonNull(align, "align"), maxLines, overflow,
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, letterSpacing,
                decoration, hyphens, fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy capping visible lines.
    public Text maxLines(int maxLines) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy with overflow policy.
    public Text overflow(TextOverflow overflow) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, Objects.requireNonNull(overflow, "overflow"),
                lineHeightMultiplier, selectable, textScaleAware, wordSpacing, letterSpacing,
                decoration, hyphens, fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy with line height multiplier.
    public Text lineHeightMultiplier(float multiplier) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, multiplier, selectable,
                textScaleAware, wordSpacing, letterSpacing, decoration, hyphens, fontSynthesis,
                fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy toggling selection participation.
    public Text selectable(boolean enabled) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                enabled, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy toggling {@code Environment.TEXT_SCALE} responsiveness.
    public Text textScaleAware(boolean enabled) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, enabled, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy setting extra word spacing in logical units.
    public Text wordSpacing(float value) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, value, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy setting letter spacing in logical units.
    public Text letterSpacing(float value) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, value, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy applying metric-based text decorations.
    public Text decoration(TextDecoration decoration) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing,
                Objects.requireNonNull(decoration, "decoration"), hyphens, fontSynthesis,
                fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy overriding inherited hyphenation.
    public Text hyphens(Hyphens hyphens) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration,
                Objects.requireNonNull(hyphens, "hyphens"), fontSynthesis, fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy configuring synthetic bold/italic policy.
    public Text fontSynthesis(FontSynthesis synthesis) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                Objects.requireNonNull(synthesis, "synthesis"), fontFeatures, fonts, paragraphFormat);
    }

    /// Returns a copy setting explicit OpenType feature switches.
    public Text fontFeatures(List<FontFeature> features) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, List.copyOf(Objects.requireNonNull(features, "features")), fonts, paragraphFormat);
    }

    /// Returns a copy setting explicit OpenType feature switches.
    public Text fontFeatures(FontFeature... features) {
        return fontFeatures(List.of(features));
    }

    /// Returns a copy overriding the inherited font fallback chain.
    public Text fonts(FontFallbackChain fonts) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, Objects.requireNonNull(fonts, "fonts"), paragraphFormat);
    }

    /// Returns a copy selecting the soft line-wrapping strategy.
    public Text wrapMode(TextWrapMode mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withWrapMode(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting CJK ideograph/alphanumeric optical spacing.
    public Text autospace(TextAutospace mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withAutospace(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting full-width CJK punctuation compression.
    public Text spacingTrim(TextSpacingTrim mode) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withSpacingTrim(mode);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting first-line indent (or negative hanging indent).
    public Text firstLineIndent(float value) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withFirstLineIndent(value);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy toggling hanging punctuation.
    public Text hangingPunctuation(boolean enabled) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withHangingPunctuation(enabled);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy setting custom tab stops.
    public Text tabStops(@Nullable TabStops stops) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withTabStops(stops);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy configuring per-line exclusion obstacles.
    public Text exclusions(List<LineExclusion> exclusions) {
        var fmt = (paragraphFormat == null ? ParagraphFormat.DEFAULT : paragraphFormat).withExclusions(exclusions);
        return withParagraphFormat(fmt);
    }

    /// Returns a copy replacing {@link ParagraphFormat}.
    private Text withParagraphFormat(ParagraphFormat fmt) {
        return new Text(modifiers, text, textSignal, fontSize, fontWeight, color,
                fontFamilies, fontSlant, textAlign, maxLines, overflow, lineHeightMultiplier,
                selectable, textScaleAware, wordSpacing, letterSpacing, decoration, hyphens,
                fontSynthesis, fontFeatures, fonts, fmt);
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
        if (letterSpacing != null) widget.letterSpacing(letterSpacing);
        if (decoration != null) widget.decoration(decoration);
        if (hyphens != null) widget.hyphens(hyphens);
        if (fontSynthesis != null) widget.fontSynthesis(fontSynthesis);
        if (fontFeatures != null) widget.fontFeatures(fontFeatures);
        if (fonts != null) widget.fonts(fonts);
        if (paragraphFormat != null) {
            widget.wrapMode(paragraphFormat.wrapMode());
            widget.autospace(paragraphFormat.autospace());
            widget.spacingTrim(paragraphFormat.spacingTrim());
            widget.firstLineIndent(paragraphFormat.firstLineIndent());
            widget.hangingPunctuation(paragraphFormat.hangingPunctuation());
            widget.tabStops(paragraphFormat.tabStops());
            if (!paragraphFormat.exclusions().isEmpty()) widget.exclusions(paragraphFormat.exclusions());
        }
        if (marquee != null) widget.marquee(marquee);
        return widget;
    }
}
