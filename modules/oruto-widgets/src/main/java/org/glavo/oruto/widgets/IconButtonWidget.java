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
    private @Nullable ReadableSignal<Boolean> selected;
    /// Optional notification dot.
    private @Nullable ReadableSignal<Boolean> dot;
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
    public IconButtonWidget selected(boolean value) { return selected(Signal.of(value)); }
    /// Binds a selected highlight.
    public IconButtonWidget selected(ReadableSignal<Boolean> value) { checkMutation(); selected = value; markDirty(DirtyDomain.PAINT); return this; }
    /// Binds an unboxed selected highlight.
    public IconButtonWidget selected(ReadableBooleanSignal value) {
        return selected(new ReadableSignal<>() {
            @Override public Boolean get() { return value.get(); }
            @Override public Boolean peek() { return value.peek(); }
        });
    }
    /// Shows a static notification dot.
    public IconButtonWidget badgeDot(boolean visible, Tone tone) {
        return badgeDot(Signal.of(visible), tone);
    }
    /// Shows a dot instead of a count.
    public IconButtonWidget badgeDot(ReadableSignal<Boolean> visible, Tone tone) {
        checkMutation();
        dot = visible; count = null; badge = tone; markDirty(DirtyDomain.PAINT); return this;
    }
    /// Shows an unboxed reactive dot instead of a count.
    public IconButtonWidget badgeDot(ReadableBooleanSignal visible, Tone tone) {
        return badgeDot(new ReadableSignal<>() {
            @Override public Boolean get() { return visible.get(); }
            @Override public Boolean peek() { return visible.peek(); }
        }, tone);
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

    /// Density-aware square icon skin.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<IconButtonWidget> {
        /// Requests the standard control height on both axes.
        @Override public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            float side = c.theme().height(c.size);
            var s = limits.constrain(new Size(side, side));
            return LayoutMetrics.of(s.width(), s.height());
        }

        /// Paints state, icon and badge in that order.
        @Override public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
            var theme = c.theme();
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled(), selected = !disabled && c.checked();
            boolean hover = !disabled && c.state(PseudoState.HOVERED);
            boolean pressed = !disabled && c.state(PseudoState.PRESSED);
            boolean fill = c.treatment == ControlStyle.FILL;
            var tone = switch (c.variant) {
                case ACCENT -> pressed ? p.accentActive() : hover ? p.accentHover() : p.accent();
                case NEGATIVE -> pressed || hover ? p.negativeHover() : p.negative();
                case PRIMARY -> p.textPrimary();
                case SECONDARY -> p.textSecondary();
            };
            var ink = disabled ? p.textDisabled() : !fill ? tone : switch (c.variant) {
                case ACCENT -> p.onAccent();
                case NEGATIVE -> p.onNegative();
                default -> p.surface();
            };
            float side = Math.min(box.width(), box.height());
            float radius = c.shape == IconButtonShape.CIRCLE ? side / 2 : c.size == ControlSize.S ? 5 : 6;
            var r = RoundedRect.of(box, CornerRadii.all(radius));
            if (selected || fill || hover || pressed) {
                canvas.fillRoundedRect(r, Brush.solid(disabled ? p.surfaceSubtle()
                        : selected ? fill ? p.accentActive() : p.selectionFill()
                        : fill ? tone : pressed ? p.surfaceActive() : p.surfaceHover()));
            }
            if (c.treatment == ControlStyle.OUTLINE
                    || theme.appearance() == ThemeAppearance.HIGH_CONTRAST && (hover || selected || pressed))
                canvas.strokeRoundedRect(r, 1, Brush.solid(selected ? p.accent() : disabled ? p.textDisabled() : p.borderStrong()));
            if (selected) ink = fill ? p.onAccent() : p.accent();
            else if (!fill && (hover || pressed) && c.variant == ControlVariant.SECONDARY) ink = p.textPrimary();
            float d = side < 26 ? 14 : 16;
            c.painter.paint(canvas, new Rect(box.centerX() - d / 2, box.centerY() - d / 2, d, d), ink, 1.45f);
            c.ring(canvas, box, radius, null);
            int n = c.count == null ? 0 : c.count.peek();
            if (n <= 0 && (c.dot == null || !c.dot.peek())) return;
            @Nullable var label = n > 0 ? c.shape(n > 99 ? "99+" : Integer.toString(n), n,
                    WritingMode.HORIZONTAL_TB, 10) : null;
            float h = n > 0 ? 14 : 7, w = label == null ? h : Math.max(h, label.extent().width() + 5);
            float x = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL ? box.x() : box.maxX() - w;
            var pill = RoundedRect.of(x, box.y(), w, h, h / 2);
            canvas.strokeRoundedRect(pill, 3, Brush.solid(p.surface()));
            canvas.fillRoundedRect(pill, Brush.solid(ToneColors.accentColor(c.badge, p)));
            if (label != null) canvas.drawGlyphRuns(label.glyphRuns(), x + (w - label.extent().width()) / 2,
                    box.y() + (h - label.extent().height()) / 2, Brush.solid(ToneColors.onSolidColor(c.badge, p)));
        }
    }
}
