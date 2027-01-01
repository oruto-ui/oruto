package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.spec.WidgetDirectives;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Lightweight WinUI 3 list/tree row (`36dp` height, `4dp` inset rounded selection fill, and
/// leading `3dp × 16dp` rounded Accent selection pill) designed for `VirtualList`, `VirtualTable`,
/// and `VirtualTree` cell renderers under Fluent 2.
@NotNullByDefault
public final class Fluent2ListItemWidget extends Control<Fluent2ListItemWidget, ControlBehavior<Fluent2ListItemWidget>> {
    /// Optional row label when not hosting custom content.
    private final String label;
    /// Optional leading vector icon.
    private @Nullable StandardIcon icon;
    /// Authoritative selection signal.
    private ReadableBooleanSignal selected = Signal.ofBoolean(false);
    /// Activation callback.
    private @Nullable Runnable onClick;
    /// Indentation depth for hierarchical tree rows.
    private int depth;
    /// Optional custom row content widget.
    private @Nullable Widget customContent;
    /// Tracks whether {@code WidgetDirectives.indication} has been attached for interactive rows.
    private boolean indicationAttached;

    /// Creates a Fluent 2 list row with {@code label}.
    public Fluent2ListItemWidget(String label) {
        super(new Behavior(), new Skin());
        this.label = Objects.requireNonNull(label, "label");
        focusable(true);
        semanticName(label);
        semanticMergePolicy(SemanticMergePolicy.MERGE_DESCENDANTS);
        style(s -> s.cursor(CursorShape.POINTER));
        whenActive(scope -> watchSemantics(scope, selected::get));
        onSlotRecycle(() -> ((Behavior) behavior()).resetPress(this));
    }

    /// Creates a Fluent 2 list row with {@code label}.
    public static Fluent2ListItemWidget of(String label) {
        return new Fluent2ListItemWidget(label);
    }

    /// Creates a Fluent 2 list row wrapping custom content.
    public static Fluent2ListItemWidget ofContent(String accessibleName, Widget content) {
        return new Fluent2ListItemWidget(accessibleName).content(content);
    }

    /// Sets an optional leading icon.
    public Fluent2ListItemWidget icon(@Nullable StandardIcon value) {
        checkMutation();
        icon = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets static selection state.
    public Fluent2ListItemWidget selected(boolean value) {
        return selected(Signal.ofBoolean(value));
    }

    /// Binds a reactive selection signal.
    public Fluent2ListItemWidget selected(ReadableBooleanSignal signal) {
        checkMutation();
        selected = Objects.requireNonNull(signal, "signal");
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Sets the activation callback invoked by pointer click, Enter/Space, or {@link SemanticAction#CLICK}.
    public Fluent2ListItemWidget onClick(@Nullable Runnable action) {
        checkMutation();
        onClick = action;
        if (action != null && !indicationAttached) {
            indicationAttached = true;
            WidgetDirectives.indication(getOrCreateInteractionSource(), null, null, () -> CornerRadii.all(4f))
                    .attach(this);
        }
        return this;
    }

    /// Sets indentation depth (`0` for flat lists, `>= 0` for tree rows).
    public Fluent2ListItemWidget depth(int value) {
        checkMutation();
        depth = Math.max(0, value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Attaches or clears custom row content.
    public Fluent2ListItemWidget content(@Nullable Widget widget) {
        checkMutation();
        customContent = widget;
        if (widget == null) setControlChildren();
        else setControlChildren(widget);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns whether this row is currently selected.
    public boolean isSelected() {
        return selected.peek();
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> selected.get());
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.LIST_ITEM;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        return selected.peek() ? SemanticFlag.SELECTED.mask() : 0;
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Handles press-captured pointer click, Enter/Space activation, and semantic `CLICK`.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<Fluent2ListItemWidget> {
        private int activePointer = -1;
        private boolean pressedInside;

        void resetPress(Fluent2ListItemWidget c) {
            activePointer = -1;
            pressedInside = false;
            c.setPseudoState(PseudoState.PRESSED, false);
        }

        @Override
        public void pointer(Fluent2ListItemWidget c,
                            org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.CANCEL || e.action() == PointerAction.LEAVE) {
                resetPress(c);
                return;
            }
            if (SkinDrawing.isEffectivelyDisabled(c) || e.button() > 1) {
                if (e.action() == PointerAction.UP) resetPress(c);
                return;
            }
            if (e.action() == PointerAction.DOWN) {
                activePointer = e.pointerId();
                pressedInside = true;
                c.setPseudoState(PseudoState.PRESSED, true);
                cx.stopPropagation();
            } else if (e.action() == PointerAction.MOVE) {
                if (activePointer == e.pointerId() && !Fluent2RowChrome.isInside(c, cx.localX(), cx.localY())) {
                    resetPress(c);
                }
            } else if (e.action() == PointerAction.UP) {
                boolean fire = activePointer == e.pointerId()
                        && pressedInside
                        && Fluent2RowChrome.isInside(c, cx.localX(), cx.localY())
                        && c.onClick != null;
                resetPress(c);
                if (fire && c.onClick != null) {
                    c.onClick.run();
                    cx.preventDefault();
                }
            }
        }

        @Override
        public void key(Fluent2ListItemWidget c,
                        org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
            var e = cx.event();
            if (SkinDrawing.isEffectivelyDisabled(c) || e.action() != KeyAction.DOWN) return;
            if ((e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE) && c.onClick != null) {
                c.onClick.run();
                cx.preventDefault();
            }
        }

        @Override
        public boolean perform(Fluent2ListItemWidget c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || SkinDrawing.isEffectivelyDisabled(c) || c.onClick == null) return false;
            c.onClick.run();
            return true;
        }
    }

    /// WinUI 3 `36dp` row painter with inset `4dp` rounded selection fill and `3dp × 16dp` Accent pill.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<Fluent2ListItemWidget> {
        private final Fluent2RowChrome.CachedTextLayout measureCache = new Fluent2RowChrome.CachedTextLayout();
        private final Fluent2RowChrome.CachedTextLayout paintCache = new Fluent2RowChrome.CachedTextLayout();

        @Override
        public LayoutMetrics measure(Fluent2ListItemWidget c, LayoutContext cx, BoxConstraints limits) {
            float indent = c.depth * 16f;
            if (c.customContent != null) {
                float padX = 12f;
                var inner = limits.deflate(indent + padX * 2f, 4f);
                var cm = cx.layout(c.customContent, inner);
                var size = limits.constrain(new Size(
                        Math.max(48f, indent + padX * 2f + cm.width()),
                        Math.max(36f, cm.height() + 8f)));
                boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float x = rtl ? size.width() - indent - padX - cm.width() : indent + padX;
                cx.place(c.customContent, x, (size.height() - cm.height()) * 0.5f);
                return LayoutMetrics.of(size.width(), size.height());
            }
            var text = measureCache.getOrShape(c, c.label, Fluent2TypeScale.BODY.fontSize(), 400f,
                    Fluent2TypeScale.BODY.lineHeightRatio());
            float textW = text == null ? c.label.length() * 7f : text.extent().width();
            float iconW = c.icon == null ? 0f : 26f;
            var size = limits.constrain(new Size(Math.max(48f, indent + 24f + iconW + textW), 36f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Fluent2ListItemWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
            boolean isSelected = c.selected.peek();
            boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean pressed = !disabled && (c.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;

            var pill = Fluent2RowChrome.paintPillBackground(
                    canvas, box, 4f, 1f, theme, isSelected, hovered, pressed, true);
            if (isSelected && !disabled) {
                Fluent2RowChrome.paintSelectionPillVertical(canvas, box, p.accent(), rtl, 4f);
            }
            if (c.customContent == null) {
                Color ink = disabled ? p.textDisabled() : p.textPrimary();
                float start = 14f + c.depth * 16f;
                if (c.icon != null) {
                    float ix = rtl ? box.maxX() - start - 16f : box.x() + start;
                    VectorIcons.paint(canvas, c.icon, new Rect(ix, box.centerY() - 8f, 16f, 16f), ink, 1.5f);
                    start += 26f;
                }
                var text = paintCache.getOrShape(c, c.label, Fluent2TypeScale.BODY.fontSize(),
                        isSelected ? 600f : 400f, Fluent2TypeScale.BODY.lineHeightRatio());
                if (text != null) {
                    float tx = rtl ? box.maxX() - start - text.extent().width() : box.x() + start;
                    canvas.drawGlyphRuns(text.glyphRuns(), tx,
                            box.centerY() - text.extent().height() * 0.5f, Brush.solid(ink));
                }
            }
            if (focused) {
                Fluent2RowChrome.paintFocusRing(canvas, pill, p.focusRing());
            }
        }
    }
}
