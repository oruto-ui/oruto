package org.glavo.oruto.core.style;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.style.StyleSheet.Layer;
import org.glavo.oruto.core.style.StyleSheet.Rule;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextOrientation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Builds declarations from low-priority defaults through explicit inline values.
@NotNullByDefault
public final class StyleBuilder {
    /// Current rule layer.
    private final Layer layer;
    /// Combined conditions of enclosing pseudo-state blocks.
    private final int required;
    /// Rules in declaration order.
    private final List<Rule<?>> rules = new ArrayList<>();
    /// Per-property motion independent of the winning declaration.
    private final Map<StyleKey<?>, TransitionSpec> transitions = new HashMap<>();

    /// True inside a part, including its nested state and layer blocks.
    private final boolean inPart;
    /// Per-part accumulators, allocated only for part declarations.
    private @Nullable Map<PartId, StyleBuilder> parts;

    /// Direct setters on the root builder are inline overrides.
    public StyleBuilder() {
        this(Layer.INLINE, 0, false);
    }

    /// Collects declarations with a common condition.
    private StyleBuilder(Layer layer, int required, boolean inPart) {
        this.inPart = inPart;
        this.layer = layer;
        this.required = required;
    }

    /// Appends the sheet's rules, transitions, and parts in declaration order.
    /// Inline rules use the enclosing layer. All rules inherit enclosing pseudo-states.
    /// Including a sheet with part declarations inside a part is not supported.
    public StyleBuilder include(StyleSheet sheet) {
        Objects.requireNonNull(sheet, "sheet");
        if (inPart && sheet.hasParts()) throw new IllegalStateException("Nested part style blocks are not supported");
        if (layer == Layer.INLINE && required == 0) {
            rules.addAll(sheet.rules);
        } else {
            for (var rule : sheet.rules) includeRule(rule);
        }
        transitions.putAll(sheet.transitions);
        sheet.parts.forEach((part, declarations) -> part(part, b -> b.include(declarations)));
        return this;
    }

    /// Applies the enclosing block to a declaration without evaluating its binding.
    private <T> void includeRule(Rule<T> rule) {
        var effectiveLayer = rule.layer() == Layer.INLINE ? layer : rule.layer();
        rules.add(new Rule<>(rule.key(), effectiveLayer, required | rule.required(), rule.value(), rule.dynamic()));
    }

    /// Declares a constant style value.
    public <T> StyleBuilder set(StyleKey<T> key, T value) {
        Objects.requireNonNull(value);
        rules.add(new Rule<>(Objects.requireNonNull(key), layer, required, () -> value, false));
        return this;
    }

    /// Tracks only the binding that wins the cascade during style resolution.
    public <T> StyleBuilder bind(StyleKey<T> key, Supplier<? extends T> value) {
        rules.add(new Rule<>(Objects.requireNonNull(key), layer, required, Objects.requireNonNull(value), true));
        return this;
    }

    /// Supplies defaults below variants.
    public StyleBuilder theme(Consumer<StyleBuilder> body) {
        return block(Layer.THEME, required, body);
    }

    /// Sets values above theme defaults and below inline rules.
    public StyleBuilder variant(Consumer<StyleBuilder> body) {
        return block(Layer.VARIANT, required, body);
    }

    /// Requires this state in addition to conditions from enclosing blocks.
    public StyleBuilder pseudo(PseudoState state, Consumer<StyleBuilder> body) {
        return pseudo(state.mask(), body);
    }

    /// Matches every bit in the mask. More specific combinations win within the same layer.
    public StyleBuilder pseudo(int mask, Consumer<StyleBuilder> body) {
        if (mask == 0) throw new IllegalArgumentException("Empty pseudo-state condition");
        return block(layer, required | mask, body);
    }

    /// Forces values over inline overrides when high contrast is enabled.
    public StyleBuilder forcedColors(Consumer<StyleBuilder> body) {
        return block(Layer.FORCED, required, body);
    }

    /// Appends a successful declaration block atomically.
    private StyleBuilder block(Layer layer, int mask, Consumer<StyleBuilder> body) {
        var nested = new StyleBuilder(layer, mask, inPart);
        body.accept(nested);
        append(nested);
        return this;
    }

    /// Targets one control part under the enclosing layer and state conditions.
    /// Part blocks cannot be nested.
    public StyleBuilder part(PartId part, Consumer<StyleBuilder> body) {
        Objects.requireNonNull(part);
        Objects.requireNonNull(body);
        if (inPart) throw new IllegalStateException("Nested part style blocks are not supported");
        var nested = new StyleBuilder(layer, required, true);
        body.accept(nested);
        appendPart(part, nested);
        return this;
    }

    /// Combines repeated declarations without retaining a caller-owned builder.
    private void appendPart(PartId part, StyleBuilder nested) {
        if (nested.rules.isEmpty() && nested.transitions.isEmpty()) return;
        if (parts == null) parts = new IdentityHashMap<>();
        parts.computeIfAbsent(part, id -> new StyleBuilder(layer, required, true)).append(nested);
    }

    /// Keeps source order for ties and the last transition per key.
    private void append(StyleBuilder nested) {
        rules.addAll(nested.rules);
        transitions.putAll(nested.transitions);
        if (nested.parts != null) nested.parts.forEach(this::appendPart);
    }

    /// Applies a transition to changes from any layer of this sheet.
    public StyleBuilder transition(StyleKey<?> key, TransitionSpec spec) {
        transitions.put(Objects.requireNonNull(key), Objects.requireNonNull(spec));
        return this;
    }

    /// Sets the background brush.
    public StyleBuilder background(Brush brush) {
        return bg(brush);
    }

    /// Sets a solid background.
    public StyleBuilder background(Color color) {
        return bg(color);
    }

    /// Sets the background brush.
    public StyleBuilder bg(Brush brush) {
        return set(StyleKey.BACKGROUND, brush);
    }

    /// Sets a solid background.
    public StyleBuilder bg(Color color) {
        return bg(Brush.solid(color));
    }

    /// Sets the inherited cursor without requesting new geometry or pixels.
    public StyleBuilder cursor(CursorShape shape) {
        return set(StyleKey.CURSOR, shape);
    }

    /// Sets the foreground ink.
    public StyleBuilder foreground(Color color) {
        return set(StyleKey.FOREGROUND, color);
    }

    /// Sets the paint opacity.
    public StyleBuilder opacity(float opacity) {
        if (!(opacity >= 0 && opacity <= 1)) throw new IllegalArgumentException("Invalid opacity");
        return set(StyleKey.OPACITY, opacity);
    }

    /// Binds opacity to a reactive expression.
    public StyleBuilder opacity(Supplier<Float> opacity) {
        return bind(StyleKey.OPACITY, opacity);
    }

    /// Sets the horizontal translation in logical units.
    public StyleBuilder translateX(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
        return set(StyleKey.TRANSLATE_X, value);
    }

    /// Binds the horizontal translation in logical units.
    public StyleBuilder translateX(Supplier<Float> value) {
        return bind(StyleKey.TRANSLATE_X, value);
    }

    /// Sets the vertical translation in logical units.
    public StyleBuilder translateY(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
        return set(StyleKey.TRANSLATE_Y, value);
    }

    /// Binds the vertical translation in logical units.
    public StyleBuilder translateY(Supplier<Float> value) {
        return bind(StyleKey.TRANSLATE_Y, value);
    }

    /// Moves the visual bounds without changing layout.
    public StyleBuilder translate(float x, float y) {
        return translateX(x).translateY(y);
    }

    /// Binds both translation axes in logical units.
    public StyleBuilder translate(Supplier<Float> x, Supplier<Float> y) {
        return translateX(x).translateY(y);
    }

    /// Sets the horizontal scale around the widget center.
    public StyleBuilder scaleX(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
        return set(StyleKey.SCALE_X, value);
    }

    /// Binds the horizontal scale around the widget center.
    public StyleBuilder scaleX(Supplier<Float> value) {
        return bind(StyleKey.SCALE_X, value);
    }

    /// Sets the vertical scale around the widget center.
    public StyleBuilder scaleY(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
        return set(StyleKey.SCALE_Y, value);
    }

    /// Binds the vertical scale around the widget center.
    public StyleBuilder scaleY(Supplier<Float> value) {
        return bind(StyleKey.SCALE_Y, value);
    }

    /// Scales both axes around the widget center.
    public StyleBuilder scale(float factor) {
        return scaleX(factor).scaleY(factor);
    }

    /// Binds both scale axes to the same expression.
    public StyleBuilder scale(Supplier<Float> factor) {
        return scaleX(factor).scaleY(factor);
    }

    /// Sets the rotation in radians around the widget transform origin.
    public StyleBuilder rotation(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite transform");
        return set(StyleKey.ROTATION, value);
    }

    /// Binds the rotation in radians around the widget transform origin.
    public StyleBuilder rotation(Supplier<Float> value) {
        return bind(StyleKey.ROTATION, value);
    }

    /// Sets the normalized transform origin `(0..1, 0..1)` for scale and rotation.
    public StyleBuilder transformOrigin(float normalizedX, float normalizedY) {
        return transformOrigin(new Point(normalizedX, normalizedY));
    }

    /// Sets the normalized transform origin for scale and rotation; coordinates must be finite.
    public StyleBuilder transformOrigin(Point origin) {
        Objects.requireNonNull(origin, "origin");
        if (!Float.isFinite(origin.x()) || !Float.isFinite(origin.y())) {
            throw new IllegalArgumentException("Non-finite transform origin");
        }
        return set(StyleKey.TRANSFORM_ORIGIN, origin);
    }

    /// Sets uniform corner radii.
    public StyleBuilder rounded(float radius) {
        return set(StyleKey.CORNER_RADII, CornerRadii.all(radius));
    }

    /// Sets the border thickness.
    public StyleBuilder borderWidth(float width) {
        return set(StyleKey.BORDER_WIDTH, width);
    }

    /// Sets the border ink.
    public StyleBuilder borderColor(Color color) {
        return set(StyleKey.BORDER_COLOR, color);
    }

    /// Sets the shadow.
    public StyleBuilder shadow(Shadow shadow) {
        return set(StyleKey.SHADOW, shadow);
    }

    /// Sets inline-axis padding.
    public StyleBuilder paddingInline(float value) {
        return set(StyleKey.PADDING_INLINE, value);
    }

    /// Sets block-axis padding.
    public StyleBuilder paddingBlock(float value) {
        return set(StyleKey.PADDING_BLOCK, value);
    }

    /// Sets component spacing.
    public StyleBuilder gap(float value) {
        return set(StyleKey.GAP, value);
    }

    /// Selects inherited family preferences in descending priority.
    public StyleBuilder fontFamily(String... names) {
        return set(StyleKey.FONT_FAMILY, java.util.List.of(names));
    }

    /// Sets the inherited font slant.
    public StyleBuilder fontSlant(FontSlant value) { return set(StyleKey.FONT_SLANT, value); }

    /// Sets the inherited synthetic face policy.
    public StyleBuilder fontSynthesis(FontSynthesis value) { return set(StyleKey.FONT_SYNTHESIS, value); }

    /// Decorates this widget's text.
    public StyleBuilder textDecoration(TextDecoration value) { return set(StyleKey.TEXT_DECORATION, value); }

    /// Sets an inherited weight, clamped to the typographic range.
    public StyleBuilder fontWeight(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Invalid weight");
        return set(StyleKey.FONT_WEIGHT, Math.clamp(value, 1f, 1000f));
    }

    /// Sets the font size.
    public StyleBuilder fontSize(float value) {
        return set(StyleKey.FONT_SIZE, value);
    }

    /// Takes an immutable snapshot.
    public StyleSheet build() {
        if (parts == null) {
            return rules.isEmpty() && transitions.isEmpty() ? StyleSheet.EMPTY : new StyleSheet(rules, transitions, Map.of());
        }
        var sheets = new IdentityHashMap<PartId, StyleSheet>();
        parts.forEach((part, builder) -> sheets.put(part, builder.build()));
        return new StyleSheet(rules, transitions, sheets);
    }

    /// Replaces the local OpenType switches.
    public StyleBuilder fontFeatures(List<FontFeature> values) {
        featureList = List.copyOf(values);
        return set(StyleKey.FONT_FEATURES, featureList);
    }

    /// Sets explicit OpenType switches.
    public StyleBuilder fontFeatures(FontFeature... values) { return fontFeatures(List.of(values)); }

    /// Adds one feature, overriding earlier switches for the same tag.
    public StyleBuilder fontFeature(String tag, int value) {
        var list = new java.util.ArrayList<FontFeature>();
        list.addAll(featureList);
        list.add(new FontFeature(org.glavo.oruto.font.TableTag.of(tag), value));
        return fontFeatures(list);
    }

    /// Local feature accumulation for chained setters.
    private @org.jetbrains.annotations.Unmodifiable List<FontFeature> featureList = List.of();

    /// Sets the requested design width in percent.
    public StyleBuilder fontStretch(float percent) {
        if (!(percent >= 50 && percent <= 200)) throw new IllegalArgumentException("Invalid stretch");
        return set(StyleKey.FONT_STRETCH, percent);
    }

    /// Enables automatic optical size.
    public StyleBuilder fontOpticalSizing(boolean value) { return set(StyleKey.FONT_OPTICAL_SIZING, value); }
    /// Controls discretionary line breaks.
    public StyleBuilder textOrientation(TextOrientation value) { return set(StyleKey.TEXT_ORIENTATION, value); }

    /// Zero disables automatic digit grouping in vertical text.
    public StyleBuilder combineDigits(int value) {
        if (value != 0 && (value < 2 || value > 4)) throw new IllegalArgumentException("Expected 0 or 2..4");
        return set(StyleKey.COMBINE_DIGITS, value);
    }

    public StyleBuilder hyphens(Hyphens value) { return set(StyleKey.HYPHENS, value); }
}
