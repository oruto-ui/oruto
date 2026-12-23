package cloud.oruto.core.widgets;

import cloud.oruto.base.color.Color;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.environment.EnvironmentKey;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.IntrinsicContext;
import cloud.oruto.core.layout.IntrinsicKind;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.font.TableTag;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextAlign;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.TextLayoutConstraints;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.text.TextParagraph;
import cloud.oruto.text.TextStyle;
import cloud.oruto.text.WritingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A retained plain-text paragraph. Supply fonts directly or through FONTS.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextWidget extends Widget {
    /// Inherited application fonts. No system font discovery is performed.
    public static final EnvironmentKey<FontFallbackChain> FONTS = EnvironmentKey.of(() -> {
        throw new IllegalStateException("TextWidget requires a font fallback chain");
    });

    /// All inputs that affect immutable paragraph output.
    @NotNullByDefault
    private record Input(String text, float limit, WritingMode mode, TextDirection direction, Locale locale,
                         FontFallbackChain fonts, float size, float weight, Color ink, TextAlign align,
                         float lineHeight, float spacing, int maxLines) {}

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
    /// Maximum visible lines.
    private int lines = Integer.MAX_VALUE;
    /// Key of the most recent final layout.
    private @Nullable Input key;
    /// Positioned glyphs retained for projection.
    private @Nullable TextLayoutResult result;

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
        if (supplier != null) watchLayoutChange(() -> {
            String next = Objects.requireNonNull(supplier.get());
            if (text.equals(next)) return false;
            text = next;
            revision++;
            return true;
        });
    }

    /// Whether ancestor selection regions may include this paragraph.
    private boolean selectable = true;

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

    /// Truncates at a complete visual line, without adding an ellipsis.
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
    private static @Nullable TableTag language(Locale locale) {
        return switch (locale.getLanguage()) {
            case "mn" -> TableTag.of("MNG ");
            case "ja" -> TableTag.of("JAN ");
            case "zh" -> TableTag.of("Hant".equals(locale.getScript()) || "TW".equals(locale.getCountry())
                    || "HK".equals(locale.getCountry()) ? "ZHT " : "ZHS ");
            case "ko" -> TableTag.of("KOR ");
            case "ar" -> TableTag.of("ARA ");
            case "he" -> TableTag.of("IWR ");
            case "en" -> TableTag.of("ENG ");
            default -> null;
        };
    }

    /// Captures the local writing axes and resolved presentation.
    private Input input(float limit) {
        var env = environment();
        return new Input(text, limit, env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                env.get(Environment.LOCALE), fonts == null ? env.get(FONTS) : fonts, presented(StyleKey.FONT_SIZE), presented(StyleKey.FONT_WEIGHT),
                presented(StyleKey.FOREGROUND), align, lineHeight, spacing, lines);
    }

    /// Intrinsic requests never replace the final renderable result.
    private TextLayoutResult shape(Input in) {
        if (in.equals(key)) return Objects.requireNonNull(result);
        var style = TextStyle.builder(in.fonts, in.size).color(in.ink).language(language(in.locale))
                .lineHeightMultiplier(in.lineHeight).letterSpacing(in.spacing).build();
        if (in.weight != 400f || in.fonts.entries().getFirst().face().isVariable()) style = style.withWeight(in.weight);
        var limits = new TextLayoutConstraints(in.limit, in.mode, in.direction, in.align, revision, 64);
        var engine = new TextLayoutEngine();
        var layout = engine.layout(TextParagraph.of(in.text, style), limits);
        if (layout.lines().size() <= in.maxLines) return layout;
        int end = layout.lines().get(in.maxLines - 1).endUtf16();
        return engine.layout(TextParagraph.of(in.text.substring(0, end), style), limits);
    }

    /// Exports the alphabetic or central baseline in local coordinates.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var next = input(constraints.maxInline(cx.writingMode()));
        var layout = shape(next);
        key = next;
        result = layout;
        var size = constraints.constrain(layout.extent());
        float baseline = layout.firstBaseline();
        return new LayoutMetrics(size.width(), size.height(), next.mode.isVertical() ? Float.NaN : baseline,
                next.mode.isVertical() ? baseline : Float.NaN);
    }

    /// Natural inline extent or block demand at the requested inline constraint.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        float limit = inline ? (kind == IntrinsicKind.MIN_INLINE ? 0 : Float.POSITIVE_INFINITY) : crossExtent;
        var size = shape(input(limit)).extent();
        return inline != cx.writingMode().isVertical() ? size.width() : size.height();
    }

    /// A font change may move the baseline inside an unchanged tight box.
    @Override
    public boolean exportsDynamicBaseline() {
        return true;
    }
}
