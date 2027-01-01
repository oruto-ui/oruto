package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.fluent2.Fluent2TypeScale;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared WinUI 3 `36dp` navigation row control supporting vertical/horizontal selection pills,
/// compact icon rail rendering, hierarchical indentation, and expandable group chevrons.
@NotNullByDefault
final class Fluent2NavRow extends Control<Fluent2NavRow, ControlBehavior<Fluent2NavRow>> {
    /// Visible row caption.
    private final String label;
    /// Optional leading vector icon.
    private final @Nullable StandardIcon icon;
    /// Tree indentation depth (`0` for flat items).
    private final int depth;
    /// Whether this row owns expandable children.
    private final boolean hasChildren;
    /// Whether compact icon-only rail layout is active.
    private final boolean compact;
    /// Whether horizontal top-navigation pill layout is active.
    private final boolean topMode;
    /// Semantic role reported to assistive technologies.
    private final SemanticRole role;
    /// Reactive selection predicate.
    private final BooleanSupplier selected;
    /// Reactive expansion predicate for group rows.
    private final BooleanSupplier expanded;
    /// Optional reactive state subscription hook for paint/semantics tracking.
    private final Runnable watchState;
    /// Optional activation handler (`null` for passive display rows).
    private final @Nullable Runnable onActivate;
    /// Optional group expansion handler (`true` to expand, `false` to collapse).
    private final @Nullable Consumer<Boolean> onSetExpanded;
    /// Tracks whether {@link org.glavo.oruto.core.spec.WidgetDirectives#indication} has been attached.
    private final boolean interactive;

    /// Creates a shared Fluent 2 navigation row.
    Fluent2NavRow(
            String label,
            @Nullable StandardIcon icon,
            int depth,
            boolean hasChildren,
            boolean compact,
            boolean topMode,
            boolean disabled,
            SemanticRole role,
            BooleanSupplier selected,
            BooleanSupplier expanded,
            Runnable watchState,
            @Nullable Runnable onActivate,
            @Nullable Consumer<Boolean> onSetExpanded
    ) {
        super(new Behavior(), new Skin());
        this.label = Objects.requireNonNull(label, "label");
        this.icon = icon;
        this.depth = depth;
        this.hasChildren = hasChildren;
        this.compact = compact;
        this.topMode = topMode;
        this.role = Objects.requireNonNull(role, "role");
        this.selected = Objects.requireNonNull(selected, "selected");
        this.expanded = Objects.requireNonNull(expanded, "expanded");
        this.watchState = Objects.requireNonNull(watchState, "watchState");
        this.onActivate = onActivate;
        this.onSetExpanded = onSetExpanded;
        this.interactive = onActivate != null;
        focusable(interactive && !disabled);
        disabled(disabled);
        semanticName(label);
        if (interactive && !disabled) {
            style(s -> s.cursor(CursorShape.POINTER));
            org.glavo.oruto.core.spec.WidgetDirectives.indication(
                    getOrCreateInteractionSource(), null, null, () -> CornerRadii.all(4f)).attach(this);
        }
        whenActive(scope -> watchSemantics(scope, watchState));
        onSlotRecycle(() -> ((Behavior) behavior()).resetPress(this));
    }

    /// Creates a flat standalone row bound to a reactive boolean signal.
    static Fluent2NavRow standalone(String label, @Nullable StandardIcon icon,
                                    ReadableBooleanSignal selected, @Nullable Runnable onClick) {
        return new Fluent2NavRow(label, icon, 0, false, false, false, false, SemanticRole.TAB,
                selected::peek, () -> false, selected::get, onClick, null);
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(watchState);
    }

    @Override
    public SemanticRole semanticRole() {
        return role;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        int flags = 0;
        if (selected.getAsBoolean()) flags |= SemanticFlag.SELECTED.mask();
        if (hasChildren && expanded.getAsBoolean()) flags |= SemanticFlag.EXPANDED.mask();
        return flags;
    }

    /// Pointer, keyboard (`Enter`/`Space`/`Right`/`Left`), and semantic `CLICK` handling.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<Fluent2NavRow> {
        private int activePointer = -1;
        private boolean pressedInside;

        void resetPress(Fluent2NavRow c) {
            activePointer = -1;
            pressedInside = false;
            c.setPseudoState(PseudoState.PRESSED, false);
        }

        @Override
        public void pointer(Fluent2NavRow c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.CANCEL || e.action() == PointerAction.LEAVE) {
                resetPress(c);
                return;
            }
            if (!c.interactive || SkinDrawing.isEffectivelyDisabled(c) || e.button() > 1) {
                if (e.action() == PointerAction.UP) resetPress(c);
                return;
            }
            if (e.action() == PointerAction.DOWN) {
                activePointer = e.pointerId();
                pressedInside = true;
                c.setPseudoState(PseudoState.PRESSED, true);
                c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
                cx.stopPropagation();
            } else if (e.action() == PointerAction.MOVE) {
                if (activePointer == e.pointerId() && !Fluent2RowChrome.isInside(c, cx.localX(), cx.localY())) {
                    resetPress(c);
                }
            } else if (e.action() == PointerAction.UP) {
                boolean fire = activePointer == e.pointerId()
                        && pressedInside
                        && Fluent2RowChrome.isInside(c, cx.localX(), cx.localY());
                resetPress(c);
                if (fire && c.onActivate != null) {
                    c.onActivate.run();
                    cx.preventDefault();
                }
            }
        }

        @Override
        public void key(Fluent2NavRow c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (!c.interactive || SkinDrawing.isEffectivelyDisabled(c) || e.action() != KeyAction.DOWN) return;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            PhysicalKey key = e.physicalKey();
            if ((key == PhysicalKey.ENTER || key == PhysicalKey.SPACE) && c.onActivate != null) {
                c.onActivate.run();
                cx.preventDefault();
            } else if (c.hasChildren && !c.topMode && c.onSetExpanded != null) {
                if (key == (rtl ? PhysicalKey.LEFT : PhysicalKey.RIGHT) && !c.expanded.getAsBoolean()) {
                    c.onSetExpanded.accept(true);
                    cx.preventDefault();
                } else if (key == (rtl ? PhysicalKey.RIGHT : PhysicalKey.LEFT) && c.expanded.getAsBoolean()) {
                    c.onSetExpanded.accept(false);
                    cx.preventDefault();
                }
            }
        }

        @Override
        public boolean perform(Fluent2NavRow c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || !c.interactive || SkinDrawing.isEffectivelyDisabled(c)
                    || c.onActivate == null) {
                return false;
            }
            c.onActivate.run();
            return true;
        }
    }

    /// WinUI 3 row painter supporting left expanded, compact icon rail, and horizontal `TOP` styles.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<Fluent2NavRow> {
        private final Fluent2RowChrome.CachedTextLayout measureCache = new Fluent2RowChrome.CachedTextLayout();
        private final Fluent2RowChrome.CachedTextLayout paintCache = new Fluent2RowChrome.CachedTextLayout();

        @Override
        public LayoutMetrics measure(Fluent2NavRow c, LayoutContext cx, BoxConstraints limits) {
            if (c.compact) {
                var size = limits.constrain(new Size(38f, 36f));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var text = measureCache.getOrShape(c, c.label, Fluent2TypeScale.BODY.fontSize(), 400f,
                    Fluent2TypeScale.BODY.lineHeightRatio());
            float textW = text == null ? c.label.length() * 7f : text.extent().width();
            float iconW = c.icon == null ? 0f : 26f;
            float chevronW = c.hasChildren ? 22f : 0f;
            float indent = c.topMode ? 0f : c.depth * 16f;
            float minW = c.topMode ? 48f : (c.hasChildren ? 80f : 120f);
            var size = limits.constrain(new Size(Math.max(minW, indent + 24f + iconW + textW + chevronW), 36f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Fluent2NavRow c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
            boolean isSelected = c.selected.getAsBoolean();
            boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean pressed = !disabled && (c.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;

            Fluent2RowChrome.paintPillBackground(canvas, box, 2f, 1f, theme, isSelected, hovered, pressed, false);
            if (isSelected && !disabled) {
                if (c.topMode) {
                    Fluent2RowChrome.paintSelectionPillHorizontal(canvas, box, p.accent());
                } else {
                    Fluent2RowChrome.paintSelectionPillVertical(canvas, box, p.accent(), rtl, 2f);
                }
            }
            Color ink = disabled ? p.textDisabled() : p.textPrimary();
            if (c.compact) {
                StandardIcon glyph = c.icon != null ? c.icon : StandardIcon.INFO;
                VectorIcons.paint(canvas, glyph, new Rect(box.centerX() - 8f, box.centerY() - 8f, 16f, 16f), ink, 1.5f);
            } else {
                float start = 12f + (c.topMode ? 0f : c.depth * 16f);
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
                if (c.hasChildren) {
                    boolean isExpanded = c.expanded.getAsBoolean();
                    float cx = rtl ? box.x() + 8f : box.maxX() - 22f;
                    StandardIcon chev = isExpanded ? StandardIcon.CHEVRON_DOWN : StandardIcon.CHEVRON_RIGHT;
                    VectorIcons.paint(canvas, chev, new Rect(cx, box.centerY() - 6f, 12f, 12f), p.textSecondary(), 1.5f);
                }
            }
            if (focused) {
                Fluent2RowChrome.paintFocusRing(canvas,
                        RoundedRect.of(box.inset(1f, 1f), CornerRadii.all(4f)), p.focusRing());
            }
        }
    }
}
