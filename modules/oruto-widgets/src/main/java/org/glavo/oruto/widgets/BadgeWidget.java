package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import java.util.function.*;
import org.jetbrains.annotations.*;

/// Non-interactive status pill, count or dot.
@NotNullByDefault
public final class BadgeWidget extends FormControl<BadgeWidget> {
    private final Supplier<String> source;
    private final Tone tone;
    private BadgeVariant variant = BadgeVariant.SOFT;
    private ControlSize size = ControlSize.S;
    private @Nullable StandardIcon icon;
    private boolean showZero, dot;
    private String text = "";

    private BadgeWidget(Supplier<String> source, Tone tone) {
        super(new Skin());
        this.source = source;
        this.tone = tone;
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    public static BadgeWidget of(String text) { return of(text, Tone.NEUTRAL); }
    public static BadgeWidget of(String text, Tone tone) { return bind(() -> text, tone); }
    public static BadgeWidget bind(Supplier<String> text, Tone tone) { return new BadgeWidget(text, tone); }
    public static BadgeWidget count(int count) { return count(count, Tone.ACCENT); }
    public static BadgeWidget count(int count, Tone tone) { return counter(() -> count, 99, tone); }
    public static BadgeWidget count(ReadableIntSignal count, int max) { return count(count, max, Tone.ACCENT); }
    public static BadgeWidget count(ReadableIntSignal count, int max, Tone tone) { return counter(count::get, max, tone); }

    private static BadgeWidget counter(IntSupplier count, int max, Tone tone) {
        if (max < 1) throw new IllegalArgumentException("Expected positive cap");
        return bind(() -> {
            int n = count.getAsInt();
            return n <= 0 ? "" : n > max ? max + "+" : Integer.toString(n);
        }, tone);
    }

    public static BadgeWidget dot(Tone tone) {
        var badge = of("", tone);
        badge.dot = true;
        return badge;
    }

    public BadgeWidget variant(BadgeVariant value) { checkMutation(); variant = value; markDirty(org.glavo.oruto.core.DirtyDomain.PAINT); return this; }
    public BadgeWidget icon(@Nullable StandardIcon value) { checkMutation(); icon = value; markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT); return this; }
    public BadgeWidget size(ControlSize value) { checkMutation(); size = value; markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT); return this; }
    public BadgeWidget showZero(boolean value) { checkMutation(); showZero = value; markDirty(org.glavo.oruto.core.DirtyDomain.LAYOUT); return this; }

    /// Displayed label after count formatting and zero suppression.
    public String label() { return isMounted() ? text : readLabel(); }

    /// Semantic color family.
    public Tone tone() { return tone; }

    /// Surface treatment.
    public BadgeVariant variant() { return variant; }

    /// Requested badge size.
    public ControlSize size() { return size; }

    /// Optional leading icon.
    public @Nullable StandardIcon icon() { return icon; }

    /// Whether the badge displays only a dot.
    public boolean isDot() { return dot; }

    @Override void activate(@Nullable PartId part) {}
    @Override public @Nullable SemanticRole semanticRole() { return hidden() ? null : SemanticRole.STATUS; }
    @Override public String semanticName() { return text; }
    private boolean hidden() { return !dot && text.isEmpty() && icon == null; }

    /// Applies the empty-count presentation to the latest source value.
    private String readLabel() {
        String value = source.get();
        return showZero && value.isEmpty() ? "0" : value;
    }

    @Override protected void onMount() {
        super.onMount();
        watchLayout(() -> text = readLabel());
    }

    /// Status lozenge with a compact notification-dot alternative.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<BadgeWidget> {
        /// Shaped status text for the current value.
        private @Nullable TextLayoutResult caption;

        /// Collapses empty counts while retaining space for icon-only badges.
        @Override public LayoutMetrics measure(BadgeWidget c, LayoutContext cx, BoxConstraints limits) {
            if (c.isDot()) return SkinDrawing.measureBox(c, limits, 8, 8);
            if (c.semanticRole() == null) return SkinDrawing.measureBox(c, limits, 0, 0);
            caption = SkinDrawing.label(c, c.label(), c.size, 600);
            float width = SkinDrawing.span(SkinDrawing.advance(c, caption, c.label()),
                    c.icon, null, 12, DefaultSkinDrawing.ICON_GAP);
            float height = c.theme().height(c.size) - 4;
            return SkinDrawing.measureBox(c, limits, Math.max(height, width + 14), height);
        }

        /// Uses a pill for counts and six-unit corners for text badges.
        @Override public void paint(BadgeWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty() || c.semanticRole() == null) return;
            var p = c.theme().palette();
            var tint = c.isEffectivelyDisabled() ? p.textDisabled() : SkinDrawing.tone(c.tone, p);
            if (c.isDot()) {
                canvas.fillCircle(box.centerX(), box.centerY(),
                        Math.min(4, Math.min(box.width(), box.height()) / 2), Brush.solid(tint));
                return;
            }
            float radius = c.label().chars().allMatch(ch -> Character.isDigit(ch) || ch == '+')
                    ? SkinDrawing.thickness(c, box) / 2 : 6;
            boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
            if (c.variant == BadgeVariant.SOLID) {
                canvas.fillRoundedRect(SkinDrawing.rounded(box, radius), Brush.solid(tint));
            } else if (c.variant == BadgeVariant.OUTLINE || contrast) {
                SkinDrawing.border(canvas, box, radius, 1.5f, tint);
            } else {
                canvas.fillRoundedRect(SkinDrawing.rounded(box, radius), Brush.solid(p.surface().lerpOklab(tint, .12f)));
            }
            var ink = c.variant == BadgeVariant.SOLID ? ThemeContrast.pickOnColor(tint) : tint;
            SkinDrawing.content(c, canvas, box, caption, c.icon, null,
                    12, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
        }
    }
}
