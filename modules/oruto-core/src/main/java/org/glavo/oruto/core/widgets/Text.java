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

    /// Collects the settings for a single specification.
    @NotNullByDefault
    private static final class Builder {
        /// Common widget modifiers.
        WidgetModifiers modifiers = WidgetModifiers.EMPTY;
        /// Static text value when {@link #textSignal} is null.
        final String text;
        /// Optional reactive text source.
        final @Nullable ReadableSignal<String> textSignal;
        /// Optional font size slot.
        @Nullable FloatProp fontSize;
        /// Optional font weight slot.
        @Nullable FloatProp fontWeight;
        /// Optional text color slot.
        @Nullable Prop<Color> color;
        /// Optional font family list.
        @Nullable @Unmodifiable List<String> fontFamilies;
        /// Optional font slant.
        @Nullable FontSlant fontSlant;
        /// Optional paragraph alignment.
        @Nullable TextAlign textAlign;
        /// Optional maximum line count.
        @Nullable Integer maxLines;
        /// Optional overflow policy.
        @Nullable TextOverflow overflow;
        /// Optional line height multiplier.
        @Nullable Float lineHeightMultiplier;
        /// Whether text participates in selection regions.
        @Nullable Boolean selectable;
        /// Whether text scales with {@code Environment.TEXT_SCALE}.
        @Nullable Boolean textScaleAware;
        /// Optional word spacing override.
        @Nullable Float wordSpacing;
        /// Optional letter spacing override.
        @Nullable Float letterSpacing;
        /// Optional text decoration override.
        @Nullable TextDecoration decoration;
        /// Optional hyphenation override.
        @Nullable Hyphens hyphens;
        /// Optional font synthesis override.
        @Nullable FontSynthesis fontSynthesis;
        /// Optional OpenType font features.
        @Nullable @Unmodifiable List<FontFeature> fontFeatures;
        /// Optional explicit font fallback chain.
        @Nullable FontFallbackChain fonts;
        /// Optional paragraph formatting and CJK micro-typography.
        @Nullable ParagraphFormat paragraphFormat;
        /// Optional compositor-driven single-line marquee configuration.
        @Nullable TextMarqueeConfig marquee;

        /// Sets the content shared by all copies.
        Builder(String text, @Nullable ReadableSignal<String> textSignal) {
            this.text = Objects.requireNonNull(text, "text");
            this.textSignal = textSignal;
        }

        /// Returns an immutable snapshot.
        Text build() {
            return new Text(this);
        }
    }

    /// Captures the settings for this specification.
    private Text(Builder b) {
        super(b.modifiers);
        this.text = b.text;
        this.textSignal = b.textSignal;
        this.fontSize = b.fontSize;
        this.fontWeight = b.fontWeight;
        this.color = b.color;
        this.fontFamilies = b.fontFamilies;
        this.fontSlant = b.fontSlant;
        this.textAlign = b.textAlign;
        this.maxLines = b.maxLines;
        this.overflow = b.overflow;
        this.lineHeightMultiplier = b.lineHeightMultiplier;
        this.selectable = b.selectable;
        this.textScaleAware = b.textScaleAware;
        this.wordSpacing = b.wordSpacing;
        this.letterSpacing = b.letterSpacing;
        this.decoration = b.decoration;
        this.hyphens = b.hyphens;
        this.fontSynthesis = b.fontSynthesis;
        this.fontFeatures = b.fontFeatures;
        this.fonts = b.fonts;
        this.paragraphFormat = b.paragraphFormat;
        this.marquee = b.marquee;
    }

    /// Returns a mutable copy of this specification.
    private Builder toBuilder() {
        var b = new Builder(text, textSignal);
        b.modifiers = modifiers;
        b.fontSize = fontSize;
        b.fontWeight = fontWeight;
        b.color = color;
        b.fontFamilies = fontFamilies;
        b.fontSlant = fontSlant;
        b.textAlign = textAlign;
        b.maxLines = maxLines;
        b.overflow = overflow;
        b.lineHeightMultiplier = lineHeightMultiplier;
        b.selectable = selectable;
        b.textScaleAware = textScaleAware;
        b.wordSpacing = wordSpacing;
        b.letterSpacing = letterSpacing;
        b.decoration = decoration;
        b.hyphens = hyphens;
        b.fontSynthesis = fontSynthesis;
        b.fontFeatures = fontFeatures;
        b.fonts = fonts;
        b.paragraphFormat = paragraphFormat;
        b.marquee = marquee;
        return b;
    }

    /// Creates a static text specification (zero reactive subscriptions).
    public static Text of(String text) {
        return new Builder(text, null).build();
    }

    /// Creates a reactive text specification bound directly to {@code signal}.
    public static Text of(ReadableSignal<String> signal) {
        return new Builder("", Objects.requireNonNull(signal, "signal")).build();
    }

    /// Returns a copy with updated widget modifiers.
    @Override
    protected Text withModifiers(WidgetModifiers next) {
        var b = toBuilder();
        b.modifiers = next;
        return b.build();
    }

    /// Returns a copy configuring compositor-driven single-line marquee scrolling.
    public Text marquee(TextMarqueeConfig config) {
        var b = toBuilder();
        b.marquee = Objects.requireNonNull(config, "config");
        return b.build();
    }

    /// Returns a copy enabling a marquee mode with standard trigger, speed, dwell, and gap defaults.
    public Text marquee(TextMarqueeMode mode) {
        return marquee(TextMarqueeConfig.ofMode(mode));
    }

    /// Returns a copy with constant font size.
    public Text fontSize(float value) {
        var b = toBuilder();
        b.fontSize = FloatProp.of(value);
        return b.build();
    }

    /// Returns a copy binding reactive font size.
    public Text fontSize(ReadableFloatSignal signal) {
        var b = toBuilder();
        b.fontSize = FloatProp.bind(signal);
        return b.build();
    }

    /// Returns a copy with constant font weight.
    public Text fontWeight(float value) {
        var b = toBuilder();
        b.fontWeight = FloatProp.of(value);
        return b.build();
    }

    /// Returns a copy binding reactive font weight.
    public Text fontWeight(ReadableFloatSignal signal) {
        var b = toBuilder();
        b.fontWeight = FloatProp.bind(signal);
        return b.build();
    }

    /// Returns a copy with constant foreground color.
    public Text color(Color color) {
        var b = toBuilder();
        b.color = Prop.of(Objects.requireNonNull(color, "color"));
        return b.build();
    }

    /// Returns a copy binding reactive foreground color.
    public Text color(ReadableSignal<Color> signal) {
        var b = toBuilder();
        b.color = Prop.bind(signal);
        return b.build();
    }

    /// Returns a copy setting the preferred font family fallback list.
    public Text fontFamily(String... families) {
        var b = toBuilder();
        b.fontFamilies = List.of(families);
        return b.build();
    }

    /// Returns a copy requesting italic styling.
    public Text italic() {
        return slant(FontSlant.ITALIC);
    }

    /// Returns a copy setting the preferred font slant.
    public Text slant(FontSlant slant) {
        var b = toBuilder();
        b.fontSlant = Objects.requireNonNull(slant, "slant");
        return b.build();
    }

    /// Returns a copy with paragraph alignment.
    public Text textAlign(TextAlign align) {
        var b = toBuilder();
        b.textAlign = Objects.requireNonNull(align, "align");
        return b.build();
    }

    /// Returns a copy capping visible lines.
    public Text maxLines(int maxLines) {
        var b = toBuilder();
        b.maxLines = maxLines;
        return b.build();
    }

    /// Returns a copy with overflow policy.
    public Text overflow(TextOverflow overflow) {
        var b = toBuilder();
        b.overflow = Objects.requireNonNull(overflow, "overflow");
        return b.build();
    }

    /// Returns a copy with line height multiplier.
    public Text lineHeightMultiplier(float multiplier) {
        var b = toBuilder();
        b.lineHeightMultiplier = multiplier;
        return b.build();
    }

    /// Returns a copy toggling selection participation.
    public Text selectable(boolean enabled) {
        var b = toBuilder();
        b.selectable = enabled;
        return b.build();
    }

    /// Returns a copy toggling {@code Environment.TEXT_SCALE} responsiveness.
    public Text textScaleAware(boolean enabled) {
        var b = toBuilder();
        b.textScaleAware = enabled;
        return b.build();
    }

    /// Returns a copy setting extra word spacing in logical units.
    public Text wordSpacing(float value) {
        var b = toBuilder();
        b.wordSpacing = value;
        return b.build();
    }

    /// Returns a copy setting letter spacing in logical units.
    public Text letterSpacing(float value) {
        var b = toBuilder();
        b.letterSpacing = value;
        return b.build();
    }

    /// Returns a copy applying metric-based text decorations.
    public Text decoration(TextDecoration decoration) {
        var b = toBuilder();
        b.decoration = Objects.requireNonNull(decoration, "decoration");
        return b.build();
    }

    /// Returns a copy overriding inherited hyphenation.
    public Text hyphens(Hyphens hyphens) {
        var b = toBuilder();
        b.hyphens = Objects.requireNonNull(hyphens, "hyphens");
        return b.build();
    }

    /// Returns a copy configuring synthetic bold/italic policy.
    public Text fontSynthesis(FontSynthesis synthesis) {
        var b = toBuilder();
        b.fontSynthesis = Objects.requireNonNull(synthesis, "synthesis");
        return b.build();
    }

    /// Returns a copy setting explicit OpenType feature switches.
    public Text fontFeatures(List<FontFeature> features) {
        var b = toBuilder();
        b.fontFeatures = List.copyOf(Objects.requireNonNull(features, "features"));
        return b.build();
    }

    /// Returns a copy setting explicit OpenType feature switches.
    public Text fontFeatures(FontFeature... features) {
        return fontFeatures(List.of(features));
    }

    /// Returns a copy overriding the inherited font fallback chain.
    public Text fonts(FontFallbackChain fonts) {
        var b = toBuilder();
        b.fonts = Objects.requireNonNull(fonts, "fonts");
        return b.build();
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
        var b = toBuilder();
        b.paragraphFormat = fmt;
        return b.build();
    }

    /// Creates a new widget with the configured settings.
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
