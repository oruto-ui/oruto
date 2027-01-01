package org.glavo.oruto.core.widgets;

import org.glavo.oruto.text.TextOrientation;
import org.glavo.oruto.text.Hyphens;

import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextOverflow;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TabStops;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextAutospace;
import org.glavo.oruto.text.TextBaseline;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextSpacingTrim;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.TextWrapMode;
import org.glavo.oruto.text.WritingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A retained plain-text paragraph using a direct chain, font manager or inherited FONTS.
@NotNullByDefault
public final class TextWidget extends TextBlock {
    /// Optional local preferences take precedence over inherited style.
    private @Nullable @Unmodifiable List<String> families;
    /// Optional local slant.
    private @Nullable FontSlant slant;
    /// Optional explicit feature list.
    private @Nullable @Unmodifiable List<FontFeature> features;
    /// Optional local synthesis policy.
    private @Nullable FontSynthesis synthesis;
    /// Optional local decorations.
    private @Nullable TextDecoration decoration;
    /// Behavior when the last visible line is truncated.
    private TextOverflow overflow = TextOverflow.CLIP;

    /// Inherited application fonts (forwarding alias for {@link Environment#FONTS}).
    public static final EnvironmentKey<FontFallbackChain> FONTS = Environment.FONTS;

    /// All inputs that affect immutable paragraph output.
    @NotNullByDefault
    private record Input(String text, float minInline, float maxInline, WritingMode mode, TextDirection direction,
                         Locale locale, FontFallbackChain fonts, float size, float weight, Color ink,
                         TextAlign align, float lineHeight, float spacing, float wordSpacing, int maxLines,
                         TextOverflow overflow, Hyphens hyphens, TextDecoration decoration, boolean managed,
                         @Unmodifiable List<FontFeature> features, TextOrientation orientation, int digits,
                         ParagraphFormat paragraphFormat, boolean marqueeEnabled) {}

    /// Optional live binding, evaluated only by the mount effect.
    private final @Nullable Supplier<String> supplier;
    /// Latest distinct text value.
    private String text;
    /// Monotonic revision of the bound text.
    private long revision;
    /// Local override of inherited fonts.
    private @Nullable FontFallbackChain fonts;
    /// Alignment along the inline axis.
    private TextAlign align = TextAlign.START;
    /// Line spacing in ems.
    private float lineHeight = 1.2f;
    /// Logical spacing between letters.
    private float spacing;
    /// Extra spacing added to ASCII space and NBSP clusters.
    private float wordSpacing;
    /// Advanced paragraph formatting and CJK micro-typography.
    private ParagraphFormat paragraphFormat = ParagraphFormat.DEFAULT;
    /// Maximum visible lines.
    private int lines = Integer.MAX_VALUE;
    /// Key of the most recent final layout.
    private @Nullable Input key;
    /// Positioned glyphs retained for projection.
    private @Nullable TextLayoutResult result;
    /// Compositor-driven single-line marquee configuration.
    private TextMarqueeConfig marquee = TextMarqueeConfig.NONE;
    /// Un-ellipsized single-line layout retained only while overflowing under an active marquee configuration.
    private @Nullable TextLayoutResult marqueeFullLayout;
    /// Natural inline extent of {@link #marqueeFullLayout}.
    private float marqueeNaturalInline;
    /// Available clipped inline extent during the latest final measure.
    private float marqueeViewportInline;
    /// Whether the latest single-line layout overflowed its available inline extent.
    private boolean marqueeOverflow;
    /// Lazily allocated compositor transform slot ID owned for the active mount.
    private @Nullable CompositionSlot marqueeSlot;

    /// Defers evaluating dynamic text until mount.
    private TextWidget(String initial, @Nullable Supplier<String> binding) {
        text = initial;
        supplier = binding;
    }

    /// A constant paragraph.
    public static TextWidget of(String text) {
        return new TextWidget(Objects.requireNonNull(text), null);
    }

    /// A paragraph updated in place on a distinct binding result.
    public static TextWidget bind(Supplier<String> supplier) {
        return new TextWidget("", Objects.requireNonNull(supplier));
    }

    /// Attaches exactly one tracked expression per live binding.
    @Override
    protected void onMount() {
    super.onMount();
        if (supplier != null) watchLayoutChange(() -> {
            String next = Objects.requireNonNull(supplier.get());
            if (text.equals(next)) return false;
            text = next;
            revision++;
            return true;
        });
    }

    /// Releases any lazily allocated marquee compositor slot on unmount.
    @Override
    protected void onUnmount() {
        marqueeSlot = null;
        super.onUnmount();
    }

    /// Configures compositor-driven single-line marquee scrolling.
    public TextWidget marquee(TextMarqueeConfig config) {
        checkMutation();
        Objects.requireNonNull(config, "config");
        if (marquee.equals(config)) return this;
        marquee = config;
        key = null;
        if (config.mode() == TextMarqueeMode.NONE) {
            marqueeFullLayout = null;
            marqueeOverflow = false;
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Convenience setter enabling a marquee mode with standard trigger, speed, dwell, and gap defaults.
    public TextWidget marquee(TextMarqueeMode mode) {
        return marquee(TextMarqueeConfig.ofMode(mode));
    }

    /// Returns the active marquee configuration.
    public TextMarqueeConfig marqueeConfig() {
        return marquee;
    }

    /// Returns whether the latest single-line layout overflowed and marquee scrolling is eligible.
    public boolean isMarqueeOverflowing() {
        return marqueeOverflow && marqueeFullLayout != null;
    }

    /// Returns the un-ellipsized full single-line layout captured for active marquee projection, or {@code null}.
    public @Nullable TextLayoutResult marqueeFullLayout() {
        return marqueeFullLayout;
    }

    /// Returns the natural inline extent of {@link #marqueeFullLayout()}.
    public float marqueeNaturalInline() {
        return marqueeNaturalInline;
    }

    /// Returns the available clipped inline extent for marquee travel calculation.
    public float marqueeViewportInline() {
        return marqueeViewportInline;
    }

    /// Allocates and returns a stable compositor transform slot ID for active marquee playback.
    public long marqueeSlotId() {
        if (marqueeSlot == null) {
            marqueeSlot = CompositionSlot.allocate();
        }
        return marqueeSlot.id();
    }

    /// Reports whether marquee scrolling should actively run in the current trigger and environment state.
    public boolean isMarqueeActive() {
        if (marquee.mode() == TextMarqueeMode.NONE || lines != 1 || !isMarqueeOverflowing()) {
            return false;
        }
        if (!animationsEnabled()) {
            return false;
        }
        return switch (marquee.trigger()) {
            case ALWAYS -> true;
            case ON_FOCUS -> matchesPseudoState(PseudoState.FOCUSED.mask() | PseudoState.FOCUS_WITHIN.mask());
            case ON_FOCUS_OR_HOVER -> matchesPseudoState(
                    PseudoState.FOCUSED.mask() | PseudoState.FOCUS_WITHIN.mask() | PseudoState.HOVERED.mask());
        };
    }

    /// Checks pseudo-states on this widget and its nearest interactive ancestor only.
    private boolean matchesPseudoState(int mask) {
        if ((pseudoStateMask() & mask) != 0) return true;
        for (@Nullable var w = parent(); w != null; w = w.parent()) {
            if (w.isFocusable() || w instanceof Control<?, ?> || w.hitTestPolicy() == HitTestPolicy.OPAQUE) {
                return (w.pseudoStateMask() & mask) != 0;
            }
        }
        return false;
    }

    /// Whether ancestor selection regions may include this paragraph.
    private boolean selectable = true;
    /// Whether this paragraph multiplies its font size by {@link Environment#TEXT_SCALE}.
    private boolean textScaleAware = true;

    /// Reports whether this paragraph respects {@link Environment#TEXT_SCALE}.
    public boolean isTextScaleAware() {
        return textScaleAware;
    }

    /// Controls whether this paragraph scales with {@link Environment#TEXT_SCALE}.
    public TextWidget textScaleAware(boolean enabled) {
        checkMutation();
        if (textScaleAware != enabled) {
            textScaleAware = enabled;
            key = null;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Opts decorative paragraphs out of cross-widget selection.
    public TextWidget selectable(boolean enabled) {
        checkMutation();
        selectable = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Whether this paragraph participates in cross-widget selection.
    public boolean isSelectable() { return selectable; }

    /// Latest text snapshot.
    public String text() {
        return text;
    }

    /// Changes only when the text changes.
    public long contentRevision() {
        return revision;
    }

    /// Overrides the inherited fallback chain.
    public TextWidget fonts(FontFallbackChain value) {
        checkMutation();
        fonts = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Aligns visual lines within the available extent.
    public TextWidget textAlign(TextAlign value) {
        checkMutation();
        align = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets positive line spacing in ems.
    public TextWidget lineHeightMultiplier(float value) {
        checkMutation();
        if (!(value > 0) || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid line height");
        lineHeight = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets letter spacing in logical units.
    public TextWidget letterSpacing(float value) {
        checkMutation();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid letter spacing");
        spacing = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets extra spacing added to ASCII spaces and non-breaking spaces in logical units.
    public TextWidget wordSpacing(float value) {
        checkMutation();
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid word spacing");
        wordSpacing = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Selects the soft line-wrapping mode.
    public TextWidget wrapMode(TextWrapMode mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withWrapMode(Objects.requireNonNull(mode));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls automatic optical spacing between CJK ideographs and Latin/numeric runs.
    public TextWidget autospace(TextAutospace mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withAutospace(Objects.requireNonNull(mode));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls full-width CJK punctuation compression.
    public TextWidget spacingTrim(TextSpacingTrim mode) {
        checkMutation();
        paragraphFormat = paragraphFormat.withSpacingTrim(Objects.requireNonNull(mode));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets positive first-line indent or negative hanging indent in logical units.
    public TextWidget firstLineIndent(float value) {
        checkMutation();
        paragraphFormat = paragraphFormat.withFirstLineIndent(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls whether trailing punctuation may hang past the line end without forcing a wrap.
    public TextWidget hangingPunctuation(boolean enabled) {
        checkMutation();
        paragraphFormat = paragraphFormat.withHangingPunctuation(enabled);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures custom tab stops, or {@code null} for legacy behavior.
    public TextWidget tabStops(@Nullable TabStops stops) {
        checkMutation();
        paragraphFormat = paragraphFormat.withTabStops(stops);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures per-line exclusion obstacles in paragraph-local coordinates.
    public TextWidget exclusions(List<LineExclusion> exclusions) {
        checkMutation();
        paragraphFormat = paragraphFormat.withExclusions(exclusions);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Updates per-line exclusions during a parent layout pass without mutating dirty state.
    void setMeasureExclusions(List<LineExclusion> exclusions) {
        paragraphFormat = paragraphFormat.withExclusions(exclusions);
    }

    /// Selects an ordered stack of named and generic families.
    public TextWidget fontFamily(String... names) { return fontFamilies(List.of(names)); }

    /// Copies the preferred family names.
    public TextWidget fontFamilies(List<String> names) {
        checkMutation();
        families = List.copyOf(names);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Requests an italic design.
    public TextWidget italic() { return slant(FontSlant.ITALIC); }

    /// Selects the preferred slant.
    public TextWidget slant(FontSlant value) {
        checkMutation();
        slant = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Chooses which missing designs may be synthesized.
    public TextWidget fontSynthesis(FontSynthesis value) {
        checkMutation();
        synthesis = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls how the last visible line ends.
    public TextWidget overflow(TextOverflow value) {
        checkMutation();
        overflow = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Applies local, metric-based text marks.
    public TextWidget decoration(TextDecoration value) {
        checkMutation();
        decoration = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Limits the number of visible lines using the current overflow policy.
    public TextWidget maxLines(int value) {
        checkMutation();
        if (value < 1) throw new IllegalArgumentException("Nonpositive line count");
        lines = value;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// The immutable paragraph from final measurement, absent before layout.
    public @Nullable TextLayoutResult lastLayoutResult() {
        return result;
    }

    /// Maps common locale-specific OpenType language systems. Others use the script default.
    static @Nullable TableTag language(Locale locale) {
        return switch (locale.getLanguage()) {
            case "mn" -> TableTag.of("MNG ");
            case "zh", "ja", "ko" -> TextStyle.openTypeLanguage(locale);
            case "ar" -> TableTag.of("ARA ");
            case "he" -> TableTag.of("IWR ");
            case "en" -> TableTag.of("ENG ");
            default -> null;
        };
    }

    /// Captures the local writing axes and resolved presentation.
    private Input input(float minInline, float maxInline) {
        var env = environment();
        @Nullable var manager = fonts == null ? env.get(Environment.FONT_MANAGER) : null;
        float weight = presented(StyleKey.FONT_WEIGHT);
        var locale = env.get(Environment.LOCALE);
        float textScale = textScaleAware ? env.get(Environment.TEXT_SCALE) : 1.0f;
        float effectiveSize = presented(StyleKey.FONT_SIZE) * textScale;
        var chain = manager != null ? manager.resolveChain(
                families == null ? presented(StyleKey.FONT_FAMILY) : families, weight,
                slant == null ? presented(StyleKey.FONT_SLANT) : slant,
                synthesis == null ? presented(StyleKey.FONT_SYNTHESIS) : synthesis, locale, presented(StyleKey.FONT_STRETCH),
                effectiveSize, presented(StyleKey.FONT_OPTICAL_SIZING))
                : fonts == null ? env.get(FONTS) : fonts;
        return new Input(text, minInline, maxInline, env.get(Environment.WRITING_MODE),
                env.get(Environment.TEXT_DIRECTION), locale, chain, effectiveSize,
                weight, presented(StyleKey.FOREGROUND), align, lineHeight, spacing, wordSpacing, lines, overflow,
                hyphens == null ? presented(StyleKey.HYPHENS) : hyphens,
                decoration == null ? presented(StyleKey.TEXT_DECORATION) : decoration, manager != null,
                features == null ? presented(StyleKey.FONT_FEATURES) : features,
                presented(StyleKey.TEXT_ORIENTATION), presented(StyleKey.COMBINE_DIGITS), paragraphFormat,
                marquee.mode() != TextMarqueeMode.NONE && lines == 1);
    }

    /// Intrinsic requests never replace the final renderable result.
    private TextLayoutResult shape(Input in) {
        if (in.equals(key)) return Objects.requireNonNull(result);
        var style = TextStyle.builder(in.fonts, in.size).color(in.ink).features(in.features).language(language(in.locale))
                .textOrientation(in.orientation).combineDigits(in.digits)
                .lineHeightMultiplier(in.lineHeight).letterSpacing(in.spacing).wordSpacing(in.wordSpacing)
                .decoration(in.decoration).build();
        if (!in.managed && (in.weight != 400f || in.fonts.entries().getFirst().face().isVariable())) {
            style = style.withWeight(in.weight);
        }
        var limits = new TextLayoutConstraints(in.maxInline, in.mode, in.direction, in.align, revision, 64,
                in.maxLines, in.overflow, in.hyphens, null, in.locale, TextBaseline.AUTO, in.paragraphFormat);
        var paragraph = TextParagraph.of(in.text, style);
        var layout = runtime().textLayoutEngine().layout(paragraph, limits);
        // Shrink loose inline boxes to the widest shaped line, then re-align inside that box when needed.
        if (Float.isFinite(in.maxInline) && in.minInline < in.maxInline) {
            boolean vertical = in.mode.isVertical();
            float contentInline = 0;
            boolean shifted = false;
            for (var line : layout.lines()) {
                var b = line.bounds();
                contentInline = Math.max(contentInline, vertical ? b.height() : b.width());
                if ((vertical ? b.y() : b.x()) != 0f) shifted = true;
            }
            float chosenInline = Math.clamp(contentInline, in.minInline, in.maxInline);
            if (chosenInline < in.maxInline && shifted && in.paragraphFormat.wrapMode() == TextWrapMode.GREEDY
                    && in.paragraphFormat.firstLineIndent() == 0f) {
                var alignedLimits = new TextLayoutConstraints(chosenInline, in.mode, in.direction, in.align,
                        revision, 64, in.maxLines, in.overflow, in.hyphens, null, in.locale, TextBaseline.AUTO,
                        in.paragraphFormat);
                layout = runtime().textLayoutEngine().layout(paragraph, alignedLimits);
            }
        }
        return layout;
    }

    /// Exports the alphabetic or central baseline in local coordinates.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        boolean vertical = cx.writingMode().isVertical();
        float minInline = vertical ? constraints.minHeight() : constraints.minWidth();
        float maxInline = constraints.maxInline(cx.writingMode());
        var next = input(minInline, maxInline);
        TextLayoutResult layout;
        if (next.marqueeEnabled() && Float.isFinite(maxInline)) {
            if (next.equals(key) && result != null) {
                layout = result;
            } else {
                var naturalIn = new Input(next.text, 0f, Float.POSITIVE_INFINITY, next.mode, next.direction,
                        next.locale, next.fonts, next.size, next.weight, next.ink, next.align, next.lineHeight,
                        next.spacing, next.wordSpacing, 1, TextOverflow.CLIP, next.hyphens, next.decoration,
                        next.managed, next.features, next.orientation, next.digits, next.paragraphFormat, false);
                var natural = shape(naturalIn);
                float naturalInline = 0f;
                for (var line : natural.lines()) {
                    var b = line.bounds();
                    naturalInline = Math.max(naturalInline, vertical ? b.height() : b.width());
                }
                if (naturalInline > maxInline + 0.5f) {
                    marqueeFullLayout = natural;
                    marqueeNaturalInline = naturalInline;
                    marqueeViewportInline = maxInline;
                    marqueeOverflow = true;
                    // Retain static ELLIPSIS layout for idle, REDUCED_MOTION, and e-paper zero-cost fallback.
                    var fallbackIn = new Input(next.text, next.minInline, next.maxInline, next.mode, next.direction,
                            next.locale, next.fonts, next.size, next.weight, next.ink, next.align, next.lineHeight,
                            next.spacing, next.wordSpacing, 1, TextOverflow.ELLIPSIS, next.hyphens, next.decoration,
                            next.managed, next.features, next.orientation, next.digits, next.paragraphFormat, false);
                    layout = shape(fallbackIn);
                } else {
                    marqueeFullLayout = null;
                    marqueeNaturalInline = naturalInline;
                    marqueeViewportInline = maxInline;
                    marqueeOverflow = false;
                    layout = natural;
                }
                key = next;
                result = layout;
            }
        } else {
            marqueeFullLayout = null;
            marqueeOverflow = false;
            layout = shape(next);
            key = next;
            result = layout;
        }
        float contentInline = 0;
        for (var line : layout.lines()) {
            var b = line.bounds();
            contentInline = Math.max(contentInline, vertical ? b.height() : b.width());
        }
        float chosenInline = next.marqueeEnabled() && marqueeOverflow && Float.isFinite(maxInline)
                ? maxInline
                : Math.clamp(contentInline, minInline, maxInline);
        float block = vertical ? layout.extent().width() : layout.extent().height();
        var size = constraints.constrain(vertical ? new org.glavo.oruto.base.geometry.Size(block, chosenInline)
                : new org.glavo.oruto.base.geometry.Size(chosenInline, block));
        float baseline = layout.firstBaseline();
        return new LayoutMetrics(size.width(), size.height(), next.mode.isVertical() ? Float.NaN : baseline,
                next.mode.isVertical() ? baseline : Float.NaN);
    }

    /// Natural inline extent or block demand at the requested inline constraint.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        float limit = inline ? (kind == IntrinsicKind.MIN_INLINE ? 0 : Float.POSITIVE_INFINITY) : crossExtent;
        var size = shape(input(limit, limit)).extent();
        return inline != cx.writingMode().isVertical() ? size.width() : size.height();
    }

    /// A font change may move the baseline inside an unchanged tight box.
    @Override
    public boolean exportsDynamicBaseline() {
        return true;
    }

    /// Replaces the local OpenType switches.
    public TextWidget fontFeatures(List<FontFeature> values) {
        checkMutation();
        features = List.copyOf(values);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets explicit OpenType switches.
    public TextWidget fontFeatures(FontFeature... values) { return fontFeatures(List.of(values)); }

    /// Adds one feature, overriding earlier switches for the same tag.
    public TextWidget fontFeature(String tag, int value) {
        var list = new java.util.ArrayList<FontFeature>();
        if (features != null) list.addAll(features);
        list.add(new FontFeature(org.glavo.oruto.font.TableTag.of(tag), value));
        return fontFeatures(list);
    }
    /// Overrides inherited hyphenation.
    public TextWidget hyphens(Hyphens value) {
        checkMutation();
        hyphens = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    private @Nullable Hyphens hyphens;

    /// Marks plain text leaves so layout can apply fast text-only heuristics without type checks.
    @Override
    public boolean isTextOnlyLayoutLeaf() {
        return true;
    }

    /// Records the shaped paragraph directly into this widget's base display list.
    @Override
    public java.util.function.Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(
            org.glavo.oruto.base.geometry.Rect localArea, float scale, boolean ePaper) {
        return org.glavo.oruto.core.internal.PrimaryPainters.text(
                Objects.requireNonNull(lastLayoutResult(), "Missing text layout"),
                presented(StyleKey.FOREGROUND), null, null,
                org.glavo.oruto.core.internal.PrimaryPainters.effectiveRedaction(this));
    }
}
