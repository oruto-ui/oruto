package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// WinUI 3 `NavigationViewItem` row (`36dp` height) with leading `3dp × 16dp` vertical rounded Accent selection pill.
@NotNullByDefault
public final class Fluent2NavItem extends AbstractWidgetSpec<Fluent2NavItem> {
    private final String label;
    private final @Nullable StandardIcon icon;
    private final @Nullable ReadableBooleanSignal selectedSignal;
    private final boolean selectedStatic;
    private final @Nullable WidgetSpec trailingBadge;
    private final @Nullable Runnable onClick;

    private Fluent2NavItem(WidgetModifiers modifiers, String label, @Nullable StandardIcon icon,
                           @Nullable ReadableBooleanSignal selectedSignal, boolean selectedStatic,
                           @Nullable WidgetSpec trailingBadge, @Nullable Runnable onClick) {
        super(modifiers);
        this.label = Objects.requireNonNull(label, "label");
        this.icon = icon;
        this.selectedSignal = selectedSignal;
        this.selectedStatic = selectedStatic;
        this.trailingBadge = trailingBadge;
        this.onClick = onClick;
    }

    /// Creates a Fluent 2 navigation item.
    public static Fluent2NavItem of(String label) {
        return new Fluent2NavItem(WidgetModifiers.EMPTY, label, null, null, false, null, null);
    }

    /// Returns a copy setting the leading vector icon.
    public Fluent2NavItem icon(@Nullable StandardIcon value) {
        return new Fluent2NavItem(modifiers, label, value, selectedSignal, selectedStatic, trailingBadge, onClick);
    }

    /// Returns a copy setting a static selection state.
    public Fluent2NavItem selected(boolean value) {
        return new Fluent2NavItem(modifiers, label, icon, null, value, trailingBadge, onClick);
    }

    /// Returns a copy binding a reactive selection signal.
    public Fluent2NavItem selected(ReadableBooleanSignal source) {
        return new Fluent2NavItem(modifiers, label, icon, Objects.requireNonNull(source, "source"),
                false, trailingBadge, onClick);
    }

    /// Returns a copy attaching a trailing badge spec.
    public Fluent2NavItem badge(@Nullable WidgetSpec value) {
        return new Fluent2NavItem(modifiers, label, icon, selectedSignal, selectedStatic, value, onClick);
    }

    /// Returns a copy attaching a click callback.
    public Fluent2NavItem onClick(Runnable action) {
        return new Fluent2NavItem(modifiers, label, icon, selectedSignal, selectedStatic, trailingBadge,
                Objects.requireNonNull(action, "action"));
    }

    @Override
    protected Fluent2NavItem withModifiers(WidgetModifiers next) {
        return new Fluent2NavItem(next, label, icon, selectedSignal, selectedStatic, trailingBadge, onClick);
    }

    @Override
    protected Widget createWidget() {
        ReadableBooleanSignal active = selectedSignal != null ? selectedSignal : Signal.ofBoolean(selectedStatic);
        var item = new NavItemControl(label, icon, active, onClick);
        if (trailingBadge == null) return item;
        return org.glavo.oruto.core.widgets.FlexWidget.create(org.glavo.oruto.core.widgets.FlexDirection.INLINE)
                .gap(6f)
                .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.CENTER)
                .children(
                        org.glavo.oruto.core.widgets.FlexLayoutData.grow(1f).applyTo(item),
                        trailingBadge.materialize());
    }

    /// Retained WinUI 3 navigation item control painting its hover pill and vertical Accent indicator.
    @NotNullByDefault
    private static final class NavItemControl extends Control<NavItemControl, ControlBehavior<NavItemControl>> {
        private final String label;
        private final @Nullable StandardIcon icon;
        private final ReadableBooleanSignal selected;
        private final @Nullable Runnable onClick;

        NavItemControl(String label, @Nullable StandardIcon icon,
                       ReadableBooleanSignal selected, @Nullable Runnable onClick) {
            super(new ControlBehavior<>() {}, new Skin());
            this.label = label;
            this.icon = icon;
            this.selected = selected;
            this.onClick = onClick;
            focusable(onClick != null);
            semanticName(label);
            if (onClick != null) {
                style(s -> s.cursor(CursorShape.POINTER));
                onPointer(EventPhase.AT_TARGET, cx -> {
                    if (cx.event().action() == PointerAction.UP && cx.event().button() <= 1) {
                        onClick.run();
                        cx.preventDefault();
                    }
                });
                onKey(EventPhase.AT_TARGET, cx -> {
                    if (cx.event().action() == KeyAction.DOWN
                            && (cx.event().physicalKey() == PhysicalKey.ENTER
                                    || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                        onClick.run();
                        cx.preventDefault();
                    }
                });
            }
        }

        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(selected::get);
        }

        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.TAB;
        }

        @Override
        public int semanticFlags(@Nullable org.glavo.oruto.core.control.PartId part) {
            return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
        }

        @NotNullByDefault
        private static final class Skin implements ControlSkin<NavItemControl> {
            @Override
            public LayoutMetrics measure(NavItemControl c, LayoutContext cx, BoxConstraints limits) {
                var text = c.shapeControlText(c.label, Fluent2TypeScale.BODY.fontSize(), 400f,
                        Fluent2TypeScale.BODY.lineHeightRatio(), 0f);
                float textW = text == null ? c.label.length() * 7f : text.extent().width();
                float iconW = c.icon == null ? 0f : 28f;
                var size = limits.constrain(new Size(Math.max(120f, 24f + iconW + textW), 36f));
                return LayoutMetrics.of(size.width(), size.height());
            }

            @Override
            public void paint(NavItemControl c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var theme = Theme.from(c.environment());
                var p = theme.palette();
                boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
                boolean isSelected = c.selected.peek();
                boolean hovered = (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
                boolean pressed = (c.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
                boolean focused = (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;

                if (isSelected || hovered || pressed) {
                    Color bg = pressed ? p.surfaceActive() : isSelected ? p.surfaceHover() : p.surfaceHover();
                    var pill = RoundedRect.of(box.inset(2f, 1f), org.glavo.oruto.base.geometry.CornerRadii.all(4f));
                    canvas.fillRoundedRect(pill, Brush.solid(bg));
                    if (hc && isSelected) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                }
                if (isSelected) {
                    float pillH = Math.min(16f, Math.max(6f, box.height() - 12f));
                    float pillX = rtl ? box.maxX() - 6f : box.x() + 3f;
                    float pillY = box.centerY() - pillH * 0.5f;
                    canvas.fillRoundedRect(RoundedRect.of(pillX, pillY, 3f, pillH, 1.5f), Brush.solid(p.accent()));
                }
                Color ink = p.textPrimary();
                float start = 14f;
                if (c.icon != null) {
                    float ix = rtl ? box.maxX() - start - 16f : box.x() + start;
                    VectorIcons.paint(canvas, c.icon, new Rect(ix, box.centerY() - 8f, 16f, 16f), ink, 1.5f);
                    start += 28f;
                }
                var text = c.shapeControlText(c.label, Fluent2TypeScale.BODY.fontSize(),
                        isSelected ? 600f : 400f, Fluent2TypeScale.BODY.lineHeightRatio(), 0f);
                if (text != null) {
                    float tx = rtl ? box.maxX() - start - text.extent().width() : box.x() + start;
                    canvas.drawGlyphRuns(text.glyphRuns(), tx,
                            box.centerY() - text.extent().height() * 0.5f, Brush.solid(ink));
                }
                if (focused) {
                    canvas.strokeRoundedRect(
                            RoundedRect.of(box.inset(1f, 1f), org.glavo.oruto.base.geometry.CornerRadii.all(4f)),
                            2f, Brush.solid(p.focusRing()));
                }
            }
        }
    }
}
