package org.glavo.oruto.text;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.font.VariationAxis;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shape and paint properties shared by a span of text.
@NotNullByDefault
public final class TextStyle {
    /// Priority order for missing glyphs.
    private final FontFallbackChain fonts;
    /// Size in logical units.
    private final float fontSize;
    /// Line box height relative to the font size.
    private final float lineHeightMultiplier;
    /// Extra space after a shaped cluster.
    private final float letterSpacing;
    /// Extra space added to ASCII space and NBSP clusters.
    private final float wordSpacing;
    /// Optional inline padding reserved before the start of a span run.
    private final float inlinePaddingStart;
    /// Optional inline padding reserved after the end of a span run.
    private final float inlinePaddingEnd;
    /// Whether wrapped fragments each reserve start/end inline padding ({@code CLONE} break mode).
    private final boolean inlinePaddingClone;
    /// Optional OpenType language system.
    private final @Nullable TableTag language;
    /// Overrides in declaration order.
    private final @Unmodifiable List<FontFeature> features;
    /// Opaque application style identifier.
    private final int styleTag;
    private final boolean combineUpright;
    private final TextOrientation orientation;
    private final int digits;

    public TextOrientation textOrientation() { return orientation; }
    public int combineDigits() { return digits; }

    /// Maps East Asian locales to OpenType language systems for localized glyphs.
    public static @Nullable TableTag openTypeLanguage(Locale locale) {
        return switch (locale.getLanguage()) {
            case "zh" -> switch (locale.getCountry()) {
                case "HK", "MO" -> TableTag.of("ZHH ");
                case "TW" -> TableTag.of("ZHT ");
                default -> TableTag.of("Hant".equals(locale.getScript()) ? "ZHT " : "ZHS ");
            };
            case "ja" -> TableTag.of("JAN ");
            case "ko" -> TableTag.of("KOR ");
            default -> null;
        };
    }


    /// Whether vertical layout should fit this span horizontally in one em.
    public boolean combineUpright() { return combineUpright; }
    /// Foreground color.
    private final Color color;

    /// Decoration applied to this span.
    private final TextDecoration decoration;

    /// Line decorations of this span.
    public TextDecoration decoration() { return decoration; }

    /// Preserves all shaping attributes when replacing decorations.
    public TextStyle withDecoration(TextDecoration value) { return copy().decoration(value).build(); }

    /// Starts a builder with the current style.
    private Builder copy() {
        return resized(fontSize).combineUpright(combineUpright);
    }

    Builder resized(float size) {
        return builder(fonts, size).color(color).styleTag(styleTag).features(features).language(language)
                .textOrientation(orientation).combineDigits(digits)
                .letterSpacing(letterSpacing).wordSpacing(wordSpacing)
                .inlinePaddingStart(inlinePaddingStart).inlinePaddingEnd(inlinePaddingEnd)
                .inlinePaddingClone(inlinePaddingClone)
                .lineHeightMultiplier(lineHeightMultiplier).variations(variations)
                .decoration(decoration);
    }

    /// User coordinates in declaration order.
    private final @Unmodifiable List<VariationSetting> variations;

    /// Returns immutable user-space overrides.
    public @Unmodifiable List<VariationSetting> variations() { return variations; }

    /// Replaces design settings, preserving shaping and painting attributes.
    public TextStyle withVariations(List<VariationSetting> values) {
        return copy().variations(values).build();
    }

    /// Replaces all axis settings.
    public TextStyle withVariations(VariationSetting... values) { return withVariations(List.of(values)); }

    /// Preserves width, optical size and other independent axes.
    public TextStyle withWeight(float weight) {
        var settings = new ArrayList<>(variations);
        settings.removeIf(v -> v.tag().equals(VariationAxis.WGHT));
        settings.add(VariationSetting.weight(weight));
        return withVariations(settings);
    }

    /// Resolves once per item before measurement, shaping and line placement.
    FontEntry resolve(FontEntry entry) {
        if (variations.isEmpty()) return entry;
        var face = entry.face().withVariations(variations);
        return face == entry.face() ? entry : new FontEntry(entry.id(), face, entry.syntheticBold(), entry.syntheticObliqueSkew());
    }

    /// Freezes all feature overrides.
    private TextStyle(Builder b) {
        if (!(b.fontSize > 0 && b.lineHeightMultiplier > 0)
                || !Float.isFinite(b.fontSize * b.lineHeightMultiplier)
                || !Float.isFinite(b.letterSpacing)
                || !Float.isFinite(b.wordSpacing)
                || !(b.inlinePaddingStart >= 0f && Float.isFinite(b.inlinePaddingStart))
                || !(b.inlinePaddingEnd >= 0f && Float.isFinite(b.inlinePaddingEnd))) {
            throw new IllegalArgumentException("Invalid text metrics");
        }
        fonts = b.fonts;
        fontSize = b.fontSize;
        lineHeightMultiplier = b.lineHeightMultiplier;
        letterSpacing = b.letterSpacing;
        wordSpacing = b.wordSpacing;
        inlinePaddingStart = b.inlinePaddingStart;
        inlinePaddingEnd = b.inlinePaddingEnd;
        inlinePaddingClone = b.inlinePaddingClone;
        language = b.language;
        features = List.copyOf(b.features);
        variations = b.variations;
        styleTag = b.styleTag;
        combineUpright = b.combineUpright;
        orientation = b.orientation;
        digits = b.digits;
        color = b.color;
        decoration = b.decoration;
    }

    /// Starts with black text and a 1.2 line-height multiplier.
    public static Builder builder(FontFallbackChain fonts, float fontSize) {
        return new Builder(fonts, fontSize);
    }

    /// Priority order for missing glyphs.
    public FontFallbackChain fonts() {
        return fonts;
    }

    /// Size in logical units.
    public float fontSize() {
        return fontSize;
    }

    /// Line box height relative to the font size.
    public float lineHeightMultiplier() {
        return lineHeightMultiplier;
    }

    /// Extra space after a shaped cluster.
    public float letterSpacing() {
        return letterSpacing;
    }

    /// Extra space added to ASCII space and NBSP clusters.
    public float wordSpacing() {
        return wordSpacing;
    }

    /// Extra inline padding reserved before the start of a span run.
    public float inlinePaddingStart() {
        return inlinePaddingStart;
    }

    /// Extra inline padding reserved after the end of a span run.
    public float inlinePaddingEnd() {
        return inlinePaddingEnd;
    }

    /// Whether each wrapped fragment clones inline start/end padding.
    public boolean inlinePaddingClone() {
        return inlinePaddingClone;
    }

    /// Optional OpenType language system.
    public @Nullable TableTag language() {
        return language;
    }

    /// Overrides in declaration order.
    public @Unmodifiable List<FontFeature> features() {
        return features;
    }

    /// Opaque application style identifier.
    public int styleTag() {
        return styleTag;
    }

    /// Foreground color.
    public Color color() {
        return color;
    }

    /// Mutable style configuration.
    @NotNullByDefault
    public static final class Builder {
        /// Priority order for missing glyphs.
        private final FontFallbackChain fonts;
        /// Size in logical units.
        private final float fontSize;
        /// Line box height relative to the font size.
        private float lineHeightMultiplier = 1.2f;
        /// Extra space after a shaped cluster.
        private float letterSpacing = 0;
        /// Extra space added to ASCII space and NBSP clusters.
        private float wordSpacing = 0;
        /// Optional inline padding reserved before the start of a span run.
        private float inlinePaddingStart = 0;
        /// Optional inline padding reserved after the end of a span run.
        private float inlinePaddingEnd = 0;
        /// Whether each wrapped fragment clones inline start/end padding.
        private boolean inlinePaddingClone;
        /// Optional OpenType language system.
        private @Nullable TableTag language = null;
        /// Overrides in declaration order.
        private final List<FontFeature> features = new ArrayList<>();
        /// Opaque application style identifier.
        private int styleTag = 0;
        private boolean combineUpright;
        private TextOrientation orientation = TextOrientation.MIXED;
        private int digits;

        public Builder textOrientation(TextOrientation value) {
            orientation = Objects.requireNonNull(value);
            return this;
        }

        /// Combines isolated digit runs up to the supplied length. Zero disables grouping.
        public Builder combineDigits(int value) {
            if (value != 0 && (value < 2 || value > 4)) throw new IllegalArgumentException("Expected 0 or 2..4");
            digits = value;
            return this;
        }


        /// Enables horizontal composition inside vertical text.
        public Builder combineUpright(boolean value) { combineUpright = value; return this; }
        /// Foreground color.
        private Color color = Color.BLACK;

        /// Requested decorations.
        private TextDecoration decoration = TextDecoration.NONE;

        /// Replaces all line decorations.
        public Builder decoration(TextDecoration value) {
            decoration = Objects.requireNonNull(value);
            return this;
        }

        /// Requested axis settings.
        private @Unmodifiable List<VariationSetting> variations = List.of();

        /// Replaces user coordinates.
        public Builder variations(List<VariationSetting> settings) {
            variations = List.copyOf(settings);
            return this;
        }

        /// Requires a font chain.
        private Builder(FontFallbackChain fonts, float fontSize) {
            this.fonts = Objects.requireNonNull(fonts);
            this.fontSize = fontSize;
        }

        /// Line box height relative to the font size.
        public Builder lineHeightMultiplier(float value) {
            lineHeightMultiplier = value;
            return this;
        }

        /// Extra space after a shaped cluster.
        public Builder letterSpacing(float value) {
            letterSpacing = value;
            return this;
        }

        /// Extra space added to ASCII space and NBSP clusters.
        public Builder wordSpacing(float value) {
            wordSpacing = value;
            return this;
        }

        /// Inline padding reserved before the start of a span run.
        public Builder inlinePaddingStart(float value) {
            inlinePaddingStart = value;
            return this;
        }

        /// Inline padding reserved after the end of a span run.
        public Builder inlinePaddingEnd(float value) {
            inlinePaddingEnd = value;
            return this;
        }

        /// Sets identical inline start and end padding for a span run.
        public Builder inlinePadding(float value) {
            inlinePaddingStart = value;
            inlinePaddingEnd = value;
            return this;
        }

        /// Controls whether wrapped fragments each clone start/end inline padding.
        public Builder inlinePaddingClone(boolean value) {
            inlinePaddingClone = value;
            return this;
        }

        /// Optional OpenType language system.
        public Builder language(@Nullable TableTag value) {
            language = value;
            return this;
        }

        /// Appends an override. Later declarations take precedence.
        public Builder feature(FontFeature feature) {
            features.add(Objects.requireNonNull(feature));
            return this;
        }

        /// Replaces all feature overrides.
        public Builder features(List<FontFeature> values) {
            features.clear();
            features.addAll(values);
            return this;
        }

        /// Opaque application style identifier.
        public Builder styleTag(int value) {
            styleTag = value;
            return this;
        }

        /// Foreground color.
        public Builder color(Color value) {
            color = Objects.requireNonNull(value);
            return this;
        }

        /// Validates the requested metrics and snapshots this configuration.
        public TextStyle build() {
            return new TextStyle(this);
        }
    }
}
