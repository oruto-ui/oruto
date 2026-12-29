package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard Material Design 3 1-line (`56dp`), 2-line (`72dp`), and 3-line (`88dp`) list item.
@NotNullByDefault
public final class M3ListItem extends Component implements OverlayPainter {
    /// Primary headline text.
    private final String headline;
    /// Optional overline text rendered above the headline.
    private @Nullable String overline;
    /// Optional supporting description rendered beneath the headline.
    private @Nullable String supporting;
    /// Optional leading icon, avatar, checkbox, or media slot.
    private @Nullable Widget leading;
    /// Optional trailing meta text, icon, switch, or checkbox slot.
    private @Nullable Widget trailing;
    /// Whether to draw a subtle bottom hairline divider.
    private boolean showDivider;
    /// Optional click handler enabling interactive state layer and ripple.
    private @Nullable Runnable onClick;
    /// Bounded ripple state.
    private final M3Ripple ripple = new M3Ripple();
    /// Fade of the hover and focus state layer.
    private final M3SpringValue stateAlpha = new M3SpringValue();
    /// Whether the pointer is hovering over the row.
    private boolean hovered;
    /// Whether the pointer is currently pressed down.
    private boolean pressed;

    /// Creates a list item with the required [headline] text.
    public M3ListItem(String headline) {
        this.headline = Objects.requireNonNull(headline);
        semanticName(headline);
        style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Material3Tokens.from(environment()).colors().surface())));
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (onClick == null || isDisabled()) return;
            var event = cx.event();
            switch (event.action()) {
                case ENTER -> { hovered = true; markDirty(DirtyDomain.PAINT); }
                case LEAVE -> { hovered = false; pressed = false; ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                case DOWN -> {
                    if (event.button() <= 1) {
                        pressed = true;
                        ripple.trigger(this, cx.localX(), cx.localY());
                        cx.stopPropagation();
                    }
                }
                case UP -> {
                    if (pressed && event.button() <= 1) {
                        pressed = false;
                        ripple.release();
                        onClick.run();
                        cx.stopPropagation();
                    }
                }
                case CANCEL -> { pressed = false; ripple.cancel(); }
                default -> {}
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (onClick == null || isDisabled()) return;
            var event = cx.event();
            if (event.action() == KeyAction.DOWN
                    && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                onClick.run();
            }
        });
    }

    /// Creates a 1-line MD3 list item.
    public static M3ListItem of(String headline) { return new M3ListItem(headline); }

    /// Sets optional overline text rendered above the headline.
    public M3ListItem overline(@Nullable String text) { overline = text; return this; }

    /// Sets optional supporting text rendered below the headline.
    public M3ListItem supporting(@Nullable String text) { supporting = text; return this; }

    /// Sets an optional leading widget slot.
    public M3ListItem leading(@Nullable Widget widget) { leading = widget; return this; }

    /// Sets an optional trailing widget slot.
    public M3ListItem trailing(@Nullable Widget widget) { trailing = widget; return this; }

    /// Enables or disables the bottom `outlineVariant` divider.
    public M3ListItem divider(boolean enabled) { showDivider = enabled; return this; }

    /// Makes the row clickable with ripple and keyboard activation.
    public M3ListItem onClick(@Nullable Runnable action) {
        onClick = action;
        focusable(action != null);
        return this;
    }

    /// Exposes `LIST_ITEM` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.LIST_ITEM; }

    /// Opts into surface and state-layer painting.
    @Override
    public boolean paintsDecoration() { return true; }

    /// Computes canonical MD3 row height (`56`, `72`, or `88dp`).
    private float minRowHeight() {
        int lines = 1 + (overline != null && !overline.isEmpty() ? 1 : 0)
                + (supporting != null && !supporting.isEmpty() ? 1 : 0);
        return lines >= 3 ? 88f : lines == 2 ? 72f : 56f;
    }

    /// Builds the slot layout matching MD3 typography roles.
    @Override
    protected Widget build(BuildContext cx) {
        var tokens = Material3Tokens.from(environment());
        var type = tokens.typography();
        var textCol = Column.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.START);
        var lines = new java.util.ArrayList<Widget>();
        if (overline != null && !overline.isEmpty()) {
            var over = TextWidget.of(overline);
            over.style(s -> s.fontSize(type.labelSmall().fontSize()).fontWeight(type.labelSmall().fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            lines.add(over);
        }
        var head = TextWidget.of(headline);
        head.style(s -> s.fontSize(type.bodyLarge().fontSize()).fontWeight(type.bodyLarge().fontWeight())
                .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
        lines.add(head);
        if (supporting != null && !supporting.isEmpty()) {
            var sub = TextWidget.of(supporting);
            sub.style(s -> s.fontSize(type.bodyMedium().fontSize()).fontWeight(type.bodyMedium().fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            lines.add(sub);
        }
        textCol.children(lines.toArray(Widget[]::new));
        FlexItem.grow(1f).applyTo(textCol);

        var row = Row.create().gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        var slots = new java.util.ArrayList<Widget>();
        if (leading != null) slots.add(leading);
        slots.add(textCol);
        if (trailing instanceof TextWidget meta) {
            meta.style(s -> s.fontSize(type.labelSmall().fontSize()).fontWeight(type.labelSmall().fontWeight())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
        }
        if (trailing != null) slots.add(trailing);
        row.children(slots.toArray(Widget[]::new));

        var container = Box.create().style(s -> s.paddingInline(16f).paddingBlock(8f));
        container.children(row);
        var minHeight = new MinHeightFrame(minRowHeight());
        minHeight.children(container);
        return minHeight;
    }

    /// Paints interactive ripple/state layer, focus ring, and optional bottom divider above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var colors = Material3Tokens.from(environment()).colors();
        if (onClick != null && !isDisabled()) {
            var shape = RoundedRect.of(bounds, CornerRadii.ZERO);
            boolean focused = (pseudoStateMask() & PseudoState.FOCUSED.mask()) != 0;
            float alpha = stateAlpha.animateTo(this, M3StateLayer.alpha(hovered, focused, pressed && !ripple.isVisible(), false),
                    Material3Tokens.from(environment()).motion().fastEffects());
            if (alpha > 0f) {
                canvas.fillRect(bounds, Brush.solid(M3StateLayer.overlayColor(colors.onSurface(), alpha)));
            }
            if (ripple.isVisible()) {
                ripple.paint(canvas, bounds, shape, colors.onSurface());
            }
            if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                canvas.strokeRoundedRect(RoundedRect.of(bounds.inset(1.5f, 1.5f), CornerRadii.ZERO),
                        3f, Brush.solid(colors.secondary()));
            }
        }
        if (showDivider) {
            canvas.fillRect(new Rect(bounds.x(), bounds.maxY() - 1f, bounds.width(), 1f),
                    Brush.solid(colors.outlineVariant()));
        }
    }

    /// Enforces a minimum row height around a padded list item child.
    @NotNullByDefault
    private static final class MinHeightFrame extends ContainerWidget {
        /// Minimum logical height (`56`, `72`, or `88dp`).
        private final float minHeight;

        /// Creates a frame enforcing [minHeight].
        MinHeightFrame(float minHeight) {
            this.minHeight = minHeight;
        }

        /// Measures the sole child with a raised lower height bound.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float floor = Math.min(minHeight, limits.maxHeight());
            var innerLimits = new BoxConstraints(limits.minWidth(), limits.maxWidth(),
                    Math.max(limits.minHeight(), floor), limits.maxHeight());
            if (children().isEmpty()) {
                var size = innerLimits.constrain(new Size(0f, floor));
                return LayoutMetrics.of(size.width(), size.height());
            }
            var child = children().getFirst();
            var m = cx.layout(child, innerLimits, false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new Size(m.width(), Math.max(m.height(), floor)));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
