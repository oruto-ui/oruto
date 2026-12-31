package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.environment.ScaledMetric;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.ParagraphFormat;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextBaseline;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Rolling-digit numeric display diffing characters right-to-left (keeping suffixes like {@code "%"} stationary)
/// with tabular figures (`tnum`), per-digit clipped spring transitions, dynamic text scaling,
/// redaction support, and zero idle wakeups once settled.
@NotNullByDefault
public final class NumericTextWidget extends ContainerWidget implements OverlayPainter, FrameTicker {
    /// OpenType tabular figures feature keeping digit advances equal while rolling.
    private static final List<FontFeature> TNUM_FEATURES = List.of(new FontFeature(TableTag.of("tnum"), 1));

    /// One right-aligned character slot capable of rolling vertically between outgoing and incoming glyphs.
    @NotNullByDefault
    private static final class DigitSlot {
        /// Current incoming character.
        char current;
        /// Previous outgoing character while rolling.
        char outgoing;
        /// Roll direction (`+1` upward, `-1` downward).
        int direction;
        /// Active analytical spring driving roll progress from `0` to `1`, or `null` when settled.
        @Nullable SpringState spring;
        /// Cached layout for the incoming character.
        @Nullable TextLayoutResult currentLayout;
        /// Cached layout for the outgoing character while rolling.
        @Nullable TextLayoutResult outgoingLayout;
        /// Measured advance width of this slot.
        float width;

        /// Creates a settled slot displaying {@code ch}.
        DigitSlot(char ch) {
            this.current = ch;
            this.outgoing = ch;
            this.direction = 1;
        }

        /// Reports whether this slot is currently animating a roll.
        boolean isAnimating() {
            return spring != null;
        }
    }

    /// Optional reactive string supplier.
    private final @Nullable Supplier<String> textSupplier;
    /// Optional numeric supplier preserving exact comparison delta for {@link NumericRollDirection#AUTO}.
    private final @Nullable Supplier<? extends Number> numberSupplier;
    /// Formatter accompanying {@link #numberSupplier}.
    private final @Nullable Function<Number, String> formatter;
    /// Last displayed raw formatted string.
    private String text;
    /// Last observed numeric value when bound via {@link #bindNumber}.
    private @Nullable Double lastNumber;
    /// Active roll direction policy.
    private NumericRollDirection rollDirection = NumericRollDirection.AUTO;
    /// Spring spec driving per-digit vertical transitions.
    private SpringSpec springSpec = SpringSpec.SNAPPY;
    /// Optional explicit logical font size override, or `NaN` to inherit theme body size.
    private float fontSizeOverride = Float.NaN;
    /// Optional explicit ink color override, or `null` to inherit theme primary text color.
    private @Nullable Color colorOverride;
    /// Enables OpenType `tnum` tabular figures by default.
    private boolean tabularFigures = true;
    /// Active character slots in visual left-to-right order.
    private final List<DigitSlot> slots = new ArrayList<>();
    /// Last inferred roll direction (`+1` up, `-1` down) for diagnostics.
    private int lastInferredDirection = 1;
    /// Last measured line height in logical units.
    private float lineHeight = 20f;
    /// Last measured total width in logical units.
    private float totalWidth;
    /// Last frame timestamp in nanoseconds.
    private long lastTickNanos = Long.MIN_VALUE;
    /// Cached font size used for slot shaping.
    private float shapedFontSize = Float.NaN;
    /// Cached tabular-figures state used for slot shaping.
    private boolean shapedTabular;

    /// Internal constructor backing all factories.
    private NumericTextWidget(String initialText, @Nullable Supplier<String> textSupplier,
                        @Nullable Supplier<? extends Number> numberSupplier,
                        @Nullable Function<Number, String> formatter) {
        this.text = Objects.requireNonNull(initialText, "initialText");
        this.textSupplier = textSupplier;
        this.numberSupplier = numberSupplier;
        this.formatter = formatter;
        for (int i = 0; i < initialText.length(); i++) {
            slots.add(new DigitSlot(initialText.charAt(i)));
        }
        semanticName(initialText);
    }

    /// Creates a manually updated rolling numeric text display.
    public static NumericTextWidget of(String initialText) {
        return new NumericTextWidget(initialText, null, null, null);
    }

    /// Creates a rolling numeric text display bound to a reactive formatted string.
    public static NumericTextWidget bind(Supplier<String> textSupplier) {
        Objects.requireNonNull(textSupplier, "textSupplier");
        return new NumericTextWidget("", textSupplier, null, null);
    }

    /// Creates a rolling numeric text display bound to a reactive number and formatter,
    /// using the exact numeric delta for {@link NumericRollDirection#AUTO}.
    public static NumericTextWidget bindNumber(Supplier<? extends Number> valueSupplier,
                                         Function<Number, String> formatter) {
        Objects.requireNonNull(valueSupplier, "valueSupplier");
        Objects.requireNonNull(formatter, "formatter");
        return new NumericTextWidget("", null, valueSupplier, formatter);
    }

    /// Sets the rolling direction policy (defaults to {@link NumericRollDirection#AUTO}).
    public NumericTextWidget rollDirection(NumericRollDirection direction) {
        checkMutation();
        rollDirection = Objects.requireNonNull(direction, "direction");
        return this;
    }

    /// Sets the spring parameters for rolling digits (defaults to {@link SpringSpec#SNAPPY}).
    public NumericTextWidget spring(SpringSpec spec) {
        checkMutation();
        springSpec = Objects.requireNonNull(spec, "spec");
        return this;
    }

    /// Sets an explicit logical font size before {@link Environment#TEXT_SCALE}.
    public NumericTextWidget fontSize(float dp) {
        checkMutation();
        if (!Float.isFinite(dp) || dp <= 0f) throw new IllegalArgumentException("Invalid font size: " + dp);
        fontSizeOverride = dp;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets an explicit foreground color overriding the theme default.
    public NumericTextWidget color(@Nullable Color color) {
        checkMutation();
        colorOverride = color;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables OpenType `tnum` tabular figures (enabled by default).
    public NumericTextWidget tabularFigures(boolean enabled) {
        checkMutation();
        if (tabularFigures != enabled) {
            tabularFigures = enabled;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the currently displayed formatted string.
    public String text() {
        return text;
    }

    /// Returns the last inferred roll direction (`+1` upward, `-1` downward).
    public int lastDirection() {
        return lastInferredDirection;
    }

    /// Reports whether any digit slot is currently animating.
    public boolean isAnimating() {
        for (var slot : slots) {
            if (slot.isAnimating()) return true;
        }
        return false;
    }

    /// Updates the displayed text, diffing right-to-left around any unchanged trailing suffix.
    public void setText(String nextText) {
        Objects.requireNonNull(nextText, "nextText");
        applyUpdate(nextText, null);
    }

    /// Updates the displayed value with an exact numeric hint for {@link NumericRollDirection#AUTO}.
    public void setNumber(Number value, String formatted) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(formatted, "formatted");
        applyUpdate(formatted, value.doubleValue());
    }

    /// Always reports the complete current formatted string to assistive technologies.
    @Override
    public @Nullable String semanticName() {
        return text;
    }

    /// Updates text immediately without triggering digit-roll springs.
    private void applyUpdate(String nextText, @Nullable Double numericValue) {
        applyUpdate(nextText, numericValue, false);
    }

    /// Computes roll direction and updates per-slot springs without snapping mid-flight animations.
    private void applyUpdate(String nextText, @Nullable Double numericValue, boolean initial) {
        if (text.equals(nextText)) {
            if (numericValue != null) lastNumber = numericValue;
            return;
        }
        String oldText = text;
        int dir = resolveDirection(oldText, nextText, numericValue);
        lastInferredDirection = dir;
        if (numericValue != null) {
            lastNumber = numericValue;
        } else {
            lastNumber = parseNumericFallback(nextText);
        }
        text = nextText;
        if (!isMounted()) {
            semanticName(nextText);
        } else {
            var phase = runtime().currentPhase();
            if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                    || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                    || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                semanticName(nextText);
            } else {
                var guard = mountGuard();
                String label = nextText;
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && text.equals(label)) semanticName(label);
                });
            }
        }

        boolean reduced = !isMounted() || initial || environment().get(Environment.REDUCED_MOTION);
        int oldLen = oldText.length();
        int newLen = nextText.length();
        int suffix = 0;
        while (suffix < oldLen && suffix < newLen
                && oldText.charAt(oldLen - 1 - suffix) == nextText.charAt(newLen - 1 - suffix)
                && !isDigit(nextText.charAt(newLen - 1 - suffix))) {
            suffix++;
        }

        // Preserve existing slots aligned to the end of the numeric core (before trailing suffix).
        int oldCoreEnd = oldLen - suffix;
        int newCoreEnd = newLen - suffix;
        var nextSlots = new ArrayList<DigitSlot>(newLen);
        for (int i = 0; i < newLen; i++) {
            char newCh = nextText.charAt(i);
            if (i >= newCoreEnd) {
                // Static trailing suffix (e.g., "%", " MB/s").
                int oldIdx = oldLen - (newLen - i);
                if (oldIdx >= 0 && oldIdx < slots.size()) {
                    var existing = slots.get(oldIdx);
                    existing.spring = null;
                    existing.outgoingLayout = null;
                    nextSlots.add(existing);
                } else {
                    nextSlots.add(new DigitSlot(newCh));
                }
                continue;
            }
            int fromCoreEnd = newCoreEnd - 1 - i;
            int oldIdx = oldCoreEnd - 1 - fromCoreEnd;
            DigitSlot slot;
            if (oldIdx >= 0 && oldIdx < slots.size()) {
                slot = slots.get(oldIdx);
                if (slot.current != newCh) {
                    if (!reduced && isDigit(newCh) && isDigit(slot.current)) {
                        slot.outgoing = slot.current;
                        slot.outgoingLayout = slot.currentLayout;
                        slot.current = newCh;
                        slot.currentLayout = null;
                        slot.direction = dir;
                        float startPos = slot.spring == null ? 0f : 0f;
                        float startVel = slot.spring == null ? 0f : slot.spring.velocity();
                        slot.spring = new SpringState(springSpec, startPos, startVel, 1f);
                    } else {
                        slot.current = newCh;
                        slot.outgoing = newCh;
                        slot.currentLayout = null;
                        slot.outgoingLayout = null;
                        slot.spring = null;
                    }
                }
            } else {
                slot = new DigitSlot(newCh);
                if (!reduced && isDigit(newCh)) {
                    slot.outgoing = ' ';
                    slot.direction = dir;
                    slot.spring = new SpringState(springSpec, 0f, 0f, 1f);
                }
            }
            nextSlots.add(slot);
        }
        slots.clear();
        slots.addAll(nextSlots);

        if (isMounted()) {
            lastTickNanos = Long.MIN_VALUE;
            if (isAnimating()) {
                runtime().notifyTickerActive();
            }
            var phase = runtime().currentPhase();
            if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                    || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                    || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                markDirty(DirtyDomain.LAYOUT);
                markDirty(DirtyDomain.PAINT);
                markDirty(DirtyDomain.SEMANTICS);
            }
        }
    }

    /// Resolves roll direction from policy, exact numeric hint, or fallback string parse.
    private int resolveDirection(String oldText, String newText, @Nullable Double nextNumber) {
        return switch (rollDirection) {
            case UP -> 1;
            case DOWN -> -1;
            case AUTO -> {
                if (nextNumber != null && lastNumber != null) {
                    yield nextNumber < lastNumber ? -1 : 1;
                }
                @Nullable Double oldParsed = parseNumericFallback(oldText);
                @Nullable Double newParsed = parseNumericFallback(newText);
                if (oldParsed != null && newParsed != null) {
                    yield newParsed < oldParsed ? -1 : 1;
                }
                yield 1;
            }
        };
    }

    /// Extracts the first signed decimal value from formatted strings for AUTO direction fallback.
    private static @Nullable Double parseNumericFallback(String s) {
        var sb = new StringBuilder();
        boolean sawDigit = false;
        boolean sawDot = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == ',' && sawDigit) continue;
            if (ch == '-' && sb.isEmpty() && !sawDigit) {
                sb.append(ch);
            } else if (isDigit(ch)) {
                sb.append(ch);
                sawDigit = true;
            } else if (ch == '.' && !sawDot && sawDigit) {
                sb.append(ch);
                sawDot = true;
            } else if (sawDigit) {
                break;
            }
        }
        if (!sawDigit) return null;
        try {
            return Double.parseDouble(sb.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /// ASCII digit check.
    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    /// Binds reactive suppliers and registers the zero-idle ticker.
    @Override
    protected void onMount() {
        super.onMount();
        runtime().addTicker(mountScope(), this);
        if (numberSupplier != null && formatter != null) {
            Number initial = Objects.requireNonNull(numberSupplier.get(), "number");
            applyUpdate(Objects.requireNonNull(formatter.apply(initial), "formatted"), initial.doubleValue(), true);
            watchLayout(() -> {
                Number next = Objects.requireNonNull(numberSupplier.get(), "number");
                applyUpdate(Objects.requireNonNull(formatter.apply(next), "formatted"), next.doubleValue());
            });
        } else if (textSupplier != null) {
            applyUpdate(Objects.requireNonNull(textSupplier.get(), "text"), null, true);
            watchLayout(() -> applyUpdate(Objects.requireNonNull(textSupplier.get(), "text"), null));
        }
    }

    /// Clears transient animation state on unmount.
    @Override
    protected void onUnmount() {
        for (var slot : slots) {
            slot.spring = null;
            slot.outgoingLayout = null;
        }
        super.onUnmount();
    }

    /// Active only while at least one digit slot has an unsettled spring.
    @Override
    public boolean isActive() {
        return isMounted() && isAnimating();
    }

    /// Advances active digit springs and snaps immediately under {@link Environment#REDUCED_MOTION}.
    @Override
    public void tick(long frameTimeNanos) {
        if (!isMounted()) return;
        boolean reduced = environment().get(Environment.REDUCED_MOTION);
        long dtNanos = lastTickNanos == Long.MIN_VALUE ? 16_666_667L : Math.max(0L, frameTimeNanos - lastTickNanos);
        lastTickNanos = frameTimeNanos;
        float seconds = Math.min(0.05f, dtNanos / 1_000_000_000f);

        boolean anyActive = false;
        for (var slot : slots) {
            @Nullable var sp = slot.spring;
            if (sp == null) continue;
            if (reduced) {
                slot.spring = null;
                slot.outgoingLayout = null;
                continue;
            }
            sp.advance(seconds);
            if (sp.isAtRest()) {
                slot.spring = null;
                slot.outgoingLayout = null;
            } else {
                anyActive = true;
            }
        }
        if (!anyActive) {
            lastTickNanos = Long.MIN_VALUE;
        }
        if (runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.REACTIVE_PROPAGATION) {
            runtime().invalidateTickerOwner(this, DirtyDomain.PAINT);
        } else {
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Resolves effective logical font size scaled by {@link Environment#TEXT_SCALE}.
    private float effectiveFontSize() {
        float base = Float.isNaN(fontSizeOverride)
                ? Theme.from(environment()).fontSize(ControlSize.M)
                : fontSizeOverride;
        return ScaledMetric.scale(environment(), base);
    }

    /// Shapes a single character using the active environment font chain and tabular-figures option.
    private @Nullable TextLayoutResult shapeChar(char ch, float size) {
        var env = environment();
        if (!env.containsLocal(TextWidget.FONTS)) return null;
        var chain = env.get(TextWidget.FONTS);
        var style = TextStyle.builder(chain, size)
                .features(tabularFigures ? TNUM_FEATURES : List.of())
                .build();
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.LTR, TextAlign.START, 1L, 4, 1, TextOverflow.CLIP,
                org.glavo.oruto.text.Hyphens.NONE, null, env.get(Environment.LOCALE),
                TextBaseline.AUTO, ParagraphFormat.DEFAULT);
        return runtime().textLayoutEngine().layout(TextParagraph.of(String.valueOf(ch), style), limits);
    }

    /// Ensures slot glyph layouts match the current font size and tabular-figures setting.
    private void ensureShaped() {
        float size = effectiveFontSize();
        boolean invalidate = Float.compare(shapedFontSize, size) != 0 || shapedTabular != tabularFigures;
        shapedFontSize = size;
        shapedTabular = tabularFigures;

        float width = 0f;
        float height = size * 1.2f;
        for (var slot : slots) {
            if (invalidate || slot.currentLayout == null) {
                slot.currentLayout = shapeChar(slot.current, size);
            }
            if (slot.isAnimating() && (invalidate || slot.outgoingLayout == null) && slot.outgoing != ' ') {
                slot.outgoingLayout = shapeChar(slot.outgoing, size);
            }
            if (slot.currentLayout != null) {
                slot.width = slot.currentLayout.extent().width();
                height = Math.max(height, slot.currentLayout.extent().height());
            } else {
                slot.width = size * 0.6f;
            }
            width += slot.width;
        }
        totalWidth = width;
        lineHeight = height;
    }

    /// Measures total width across all slots and single-line height.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        ensureShaped();
        var size = constraints.constrain(new Size(totalWidth, lineHeight));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Reports natural width and height for intrinsic queries.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        float size = effectiveFontSize();
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline ? text.length() * size * 0.6f : size * 1.2f;
    }

    /// Paints static and clipped rolling glyphs while respecting {@link Environment#REDACTION_REASONS}.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty() || text.isEmpty()) return;
        Color ink = colorOverride != null ? colorOverride : Theme.from(environment()).palette().textPrimary();

        // Respect placeholder and privacy redaction consistently with TextWidget.
        if (!isUnredacted()) {
            RedactionReasons reasons = environment().get(Environment.REDACTION_REASONS);
            @Nullable RedactionReason redaction = reasons.contains(RedactionReason.PRIVACY) && isSensitive()
                    ? RedactionReason.PRIVACY
                    : reasons.contains(RedactionReason.PLACEHOLDER) ? RedactionReason.PLACEHOLDER : null;
            if (redaction != null) {
                float alpha = redaction == RedactionReason.PRIVACY ? 0.38f : 0.22f;
                var bar = bounds.inset(0f, bounds.height() * 0.15f);
                if (!bar.isEmpty()) {
                    float radius = Math.min(4f, bar.height() * 0.5f);
                    var maskColor = Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), ink.alpha() * alpha);
                    canvas.fillRoundedRect(RoundedRect.of(bar, CornerRadii.all(radius)), Brush.solid(maskColor));
                }
                return;
            }
        }

        float x = bounds.x();
        float y = bounds.y() + Math.max(0f, (bounds.height() - lineHeight) * 0.5f);
        for (var slot : slots) {
            float w = slot.width;
            @Nullable var sp = slot.spring;
            if (sp == null) {
                if (slot.currentLayout != null) {
                    canvas.drawGlyphRuns(slot.currentLayout.glyphRuns(), x, y, Brush.solid(ink));
                }
            } else {
                float slotX = x;
                float p = Math.clamp(sp.position(), 0f, 1f);
                int dir = slot.direction;
                var clipRect = new Rect(slotX, bounds.y(), w, bounds.height());
                canvas.withClip(clipRect, clip -> {
                    if (slot.outgoingLayout != null && p < 0.999f) {
                        var outColor = Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), ink.alpha() * (1f - p));
                        clip.drawGlyphRuns(slot.outgoingLayout.glyphRuns(), slotX, y - dir * lineHeight * p, Brush.solid(outColor));
                    }
                    if (slot.currentLayout != null && p > 0.001f) {
                        var inColor = Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), ink.alpha() * p);
                        clip.drawGlyphRuns(slot.currentLayout.glyphRuns(), slotX, y + dir * lineHeight * (1f - p), Brush.solid(inColor));
                    }
                });
            }
            x += w;
        }
    }
}
