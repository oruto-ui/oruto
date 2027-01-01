package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.function.Supplier;

/// Square command with an accessible label and optional selection and notification states.
@NotNullByDefault
public final class IconButtonWidget extends FormControl<IconButtonWidget> {
    /// Standard or custom vector source.
    private final IconPainter painter;
    /// Optional dependency for reactive standard icons.
    private @Nullable Supplier<StandardIcon> source;
    /// Activation callback.
    private Runnable action;
    /// Color intent.
    private ControlVariant variant = ControlVariant.SECONDARY;
    /// Resting background.
    private ControlStyle treatment = ControlStyle.QUIET;
    /// Density-relative size.
    private ControlSize size = ControlSize.M;
    /// Button silhouette.
    private IconButtonShape shape = IconButtonShape.ROUNDED;
    /// External toggle state.
    private @Nullable ReadableBooleanSignal selected;
    /// Optional notification dot.
    private @Nullable ReadableBooleanSignal dot;
    /// Optional capped count.
    private @Nullable ReadableIntSignal count;
    /// Notification color intent.
    private Tone badge = Tone.ACCENT;

    /// Binds keyboard, pointer and accessibility activation.
    private IconButtonWidget(IconPainter painter, String name, Runnable action) {
        super(new Skin());
        this.painter = painter;
        this.action = action;
        semanticName(name);
        style(s -> s.cursor(org.glavo.oruto.spi.surface.CursorShape.POINTER));
    }

    /// Uses a fixed standard glyph.
    public static IconButtonWidget of(StandardIcon icon, String name, Runnable action) {
        return of(() -> icon, name, action);
    }
    /// Tracks changes to the supplied glyph.
    public static IconButtonWidget of(Supplier<StandardIcon> icon, String name, Runnable action) {
        var button = custom((canvas, box, ink, stroke) -> VectorIcons.paint(canvas, icon.get(), box, ink, stroke),
                name, action);
        button.source = icon;
        return button;
    }
    /// Uses a custom painter in the centered icon slot.
    public static IconButtonWidget custom(IconPainter painter, String name, Runnable action) {
        return new IconButtonWidget(painter, name, action);
    }
    /// Sets the command color.
    public IconButtonWidget variant(ControlVariant value) { checkMutation(); variant = value; markDirty(DirtyDomain.PAINT); return this; }
    /// Sets the surface treatment.
    public IconButtonWidget controlStyle(ControlStyle value) { checkMutation(); treatment = value; markDirty(DirtyDomain.PAINT); return this; }
    /// Sets the square target size.
    public IconButtonWidget size(ControlSize value) { checkMutation(); size = value; markDirty(DirtyDomain.LAYOUT); return this; }
    /// Sets the surface shape.
    public IconButtonWidget shape(IconButtonShape value) {
        checkMutation();
        shape = java.util.Objects.requireNonNull(value);
        hitShape(shape == IconButtonShape.CIRCLE ? org.glavo.oruto.core.input.HitShape.inscribedCircle() : null);
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Configures constant selection.
    public IconButtonWidget selected(boolean value) { return selected(Signal.ofBoolean(value)); }
    /// Binds a selected highlight.
    public IconButtonWidget selected(ReadableSignal<Boolean> value) {
        java.util.Objects.requireNonNull(value, "value");
        return selected(new ReadableBooleanSignal() {
            @Override public boolean get() { return value.get(); }
            @Override public boolean peek() { return value.peek(); }
        });
    }
    /// Binds an unboxed selected highlight.
    public IconButtonWidget selected(ReadableBooleanSignal value) {
        checkMutation();
        selected = java.util.Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Shows a static notification dot.
    public IconButtonWidget badgeDot(boolean visible, Tone tone) {
        return badgeDot(Signal.ofBoolean(visible), tone);
    }
    /// Shows a dot instead of a count.
    public IconButtonWidget badgeDot(ReadableSignal<Boolean> visible, Tone tone) {
        java.util.Objects.requireNonNull(visible, "visible");
        return badgeDot(new ReadableBooleanSignal() {
            @Override public boolean get() { return visible.get(); }
            @Override public boolean peek() { return visible.peek(); }
        }, tone);
    }
    /// Shows an unboxed reactive dot instead of a count.
    public IconButtonWidget badgeDot(ReadableBooleanSignal visible, Tone tone) {
        checkMutation();
        dot = java.util.Objects.requireNonNull(visible, "visible");
        count = null;
        badge = tone;
        markDirty(DirtyDomain.PAINT);
        return this;
    }
    /// Shows a static positive count up to 99+.
    public IconButtonWidget badgeCount(int value, Tone tone) {
        return badgeCount(Signal.ofInt(value), tone);
    }
    /// Shows positive counts up to 99+.
    public IconButtonWidget badgeCount(ReadableIntSignal value, Tone tone) {
        checkMutation();
        count = value; dot = null; badge = tone; markDirty(DirtyDomain.PAINT); return this;
    }
    /// Changes the command.
    public IconButtonWidget onClick(Runnable value) { checkMutation(); action = value; return this; }

    /// Painter for the current icon, including any live glyph binding.
    public IconPainter painter() { return painter; }

    /// Command color family.
    public ControlVariant variant() { return variant; }

    /// Button surface treatment.
    public ControlStyle controlStyle() { return treatment; }

    /// Requested target size.
    public ControlSize size() { return size; }

    /// Outline of the icon target.
    public IconButtonShape shape() { return shape; }

    /// Current toggle value.
    public boolean isSelected() { return checked(); }

    /// Whether this icon button is configured with a toggleable selection signal.
    public boolean isToggleable() { return selected != null; }

    /// Whether the notification dot is visible.
    public boolean hasBadgeDot() { return dot != null && dot.peek(); }

    /// Uncapped badge count, or zero if no count is bound.
    public int badgeCount() { return count == null ? 0 : count.peek(); }

    /// Color family shared by dot and count badges.
    public Tone badgeTone() { return badge; }

    /// Refreshes visual state on signal changes.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            if (source != null) source.get();
            if (dot != null) dot.get();
            if (count != null) count.get();
        });
        if (selected != null) watchPaint(selected::get);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }
    /// Reports the controlled toggle value.
    private boolean checked() { return selected != null && selected.peek(); }
    /// Exposes a button to assistive clients.
    @Override public SemanticRole semanticRole() { return SemanticRole.BUTTON; }
    /// Reports active toggles as checked.
    @Override public int semanticFlags(@Nullable PartId part) { return checked() ? SemanticFlag.CHECKED.mask() : 0; }
    /// Runs the bound command.
    @Override void activate(@Nullable PartId part) { action.run(); }

    /// Square or circular icon action with a trailing notification.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<IconButtonWidget> {
        /// Keeps the target square at the requested density.
        @Override public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            float side = c.theme().height(c.size);
            return SkinDrawing.measureBox(c, limits, side, side);
        }

        /// Centers the supplied painter and caps notification counts at 99+.
        @Override public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float side = Math.min(box.width(), box.height());
            var square = box.inset((box.width() - side) / 2, (box.height() - side) / 2);
            float radius = c.shape == IconButtonShape.CIRCLE ? side / 2 : 8;
            var ink = DefaultSkinDrawing.command(c, canvas, square, radius, c.variant, c.treatment, c.checked());
            float inset = Math.max(0, (side - c.theme().fontSize(c.size) - 2) / 2);
            c.painter.paint(canvas, square.inset(inset, inset), ink, 1.6f);
            DefaultSkinDrawing.focus(c, canvas, box, square, radius, null);

            int count = c.count == null ? 0 : c.count.peek();
            boolean showDot = c.dot != null && c.dot.peek();
            if (count <= 0 && !showDot) return;
            @Nullable var text = count > 0 ? c.shapeText(count > 99 ? "99+" : Integer.toString(count),
                    600, WritingMode.HORIZONTAL_TB, 10) : null;
            float height = count > 0 ? 14 : 8;
            float width = text == null ? height : Math.max(height, text.extent().width() + 6);
            var pill = new Rect(c.isRtlHorizontal() ? square.x() : square.maxX() - width, square.y(), width, height);
            var p = c.theme().palette();
            var fill = c.isEffectivelyDisabled() ? p.textDisabled() : SkinDrawing.tone(c.badge, p);
            canvas.fillRoundedRect(SkinDrawing.rounded(pill.outset(1, 1), height / 2 + 1), Brush.solid(p.surface()));
            canvas.fillRoundedRect(SkinDrawing.rounded(pill, height / 2), Brush.solid(fill));
            SkinDrawing.centered(canvas, pill, text, ThemeContrast.pickOnColor(fill));
        }
    }
}
