package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3ListSegmentPosition;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.Material3TypeScale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard Material Design 3 1-line (`56dp`), 2-line (`72dp`), and 3-line (`88dp`) list item.
@NotNullByDefault
public final class M3ListItemWidget extends Component implements OverlayPainter, UnderlayPainter, HoverBoundary {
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
    /// Whether to inset the bottom divider by `16dp` on both horizontal edges.
    private boolean insetDivider;
    /// Reactive holder for the controlled selection state so replacing the signal stays reactive after mount.
    private final Signal<ReadableBooleanSignal> selected = Signal.of(Signal.ofBoolean(false));
    /// Activation, hover feedback, and bounded ripple.
    private final M3Interactions interactions = new M3Interactions();
    /// Spring animating corner morphing inside Expressive segmented lists.
    private final SpringDriver cornerMorph = Material3MotionScheme.springDriver();

    /// Creates a list item with the required [headline] text.
    public M3ListItemWidget(String headline) {
        this.headline = Objects.requireNonNull(headline);
        semanticName(headline);
        mergeSemantics();
        style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            var colors = Material3Tokens.from(environment()).colors();
            if (selected.get().get()) return Brush.solid(colors.secondaryContainer());
            return Brush.solid(M3ListSegmentPosition.of(this) != null
                    ? colors.surfaceContainerLow() : colors.surface());
        }));
        use(interactions);
    }

    /// Keeps single-line rows named directly while multi-line rows merge text children in visual order.
    private void syncSemanticName() {
        boolean hasExtra = (overline != null && !overline.isEmpty())
                || (supporting != null && !supporting.isEmpty());
        semanticName(hasExtra ? null : headline);
    }

    /// Creates a 1-line MD3 list item.
    public static M3ListItemWidget of(String headline) { return new M3ListItemWidget(headline); }

    /// Sets optional overline text rendered above the headline.
    public M3ListItemWidget overline(@Nullable String text) {
        overline = text;
        syncSemanticName();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets optional supporting text rendered below the headline.
    public M3ListItemWidget supporting(@Nullable String text) {
        supporting = text;
        syncSemanticName();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an optional leading widget slot.
    public M3ListItemWidget leading(@Nullable Widget widget) {
        leading = widget;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets an optional trailing widget slot.
    public M3ListItemWidget trailing(@Nullable Widget widget) {
        trailing = widget;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Enables or disables the bottom `outlineVariant` divider.
    public M3ListItemWidget divider(boolean enabled) {
        showDivider = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables `16dp` horizontal insets on the bottom divider.
    public M3ListItemWidget insetDivider(boolean enabled) {
        insetDivider = enabled;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets a static selection state for the list item.
    public M3ListItemWidget selected(boolean value) {
        return selected(Signal.ofBoolean(value));
    }

    /// Binds a reactive unboxed selection signal for the list item.
    public M3ListItemWidget selected(ReadableBooleanSignal signal) {
        checkMutation();
        selected.set(Objects.requireNonNull(signal));
        markDirty(DirtyDomain.STYLE);
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Makes the row clickable with ripple and keyboard activation.
    public M3ListItemWidget onClick(@Nullable Runnable action) {
        interactions.onClick(action);
        focusable(action != null);
        markDirty(DirtyDomain.SEMANTICS);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Tracks pointer hover across the list item and its slot children for MD3 state layers.
    @Override
    public void onHoverWithin(boolean inside) {
        interactions.hover(this, inside);
    }

    /// Invalidates semantic flags when the reactive selection signal updates.
    @Override
    protected void onMount() {
        super.onMount();
        watchSemantics(mountScope(), () -> selected.get().get());
    }

    /// Exposes `LIST_ITEM` semantic role.
    @Override
    public SemanticRole semanticRole() { return SemanticRole.LIST_ITEM; }

    /// Exposes `SELECTED` semantic flag when the row is selected.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return selected.peek().peek() ? SemanticFlag.SELECTED.mask() : 0;
    }

    /// Resolves primary headline ink color considering selection and disabled state.
    private Color primaryForeground() {
        var colors = Material3Tokens.from(environment()).colors();
        if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
            return M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        return selected.get().get() ? colors.onSecondaryContainer() : colors.onSurface();
    }

    /// Resolves secondary text and icon ink color considering selection and disabled state.
    private Color secondaryForeground() {
        var colors = Material3Tokens.from(environment()).colors();
        if (org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
            return M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        return selected.get().get() ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
    }

    /// Returns whether this row uses the 3-line MD3 layout (`88dp`, top-aligned, `12dp` block padding).
    private boolean isThreeLine() {
        boolean hasOver = overline != null && !overline.isEmpty();
        boolean hasSub = supporting != null && !supporting.isEmpty();
        return (hasOver && hasSub) || (hasSub && supporting.indexOf('\n') >= 0);
    }

    /// Computes canonical MD3 row height (`56`, `72`, or `88dp`).
    private float minRowHeight() {
        if (isThreeLine()) return 88f;
        boolean hasOver = overline != null && !overline.isEmpty();
        boolean hasSub = supporting != null && !supporting.isEmpty();
        return (hasOver || hasSub) ? 72f : 56f;
    }

    /// Builds the slot layout matching MD3 typography roles and alignment tokens.
    @Override
    protected Widget build(BuildContext cx) {
        boolean threeLine = isThreeLine();
        var textCol = ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.START);
        var lines = new java.util.ArrayList<Widget>();
        if (overline != null && !overline.isEmpty()) {
            var over = TextWidget.of(overline);
            M3Typography.apply(over, Material3TypeScale::labelSmall);
            over.style(s -> s.bind(StyleKey.FOREGROUND, this::secondaryForeground));
            lines.add(over);
        }
        var head = TextWidget.of(headline);
        M3Typography.apply(head, Material3TypeScale::bodyLarge);
        head.style(s -> s.bind(StyleKey.FOREGROUND, this::primaryForeground));
        lines.add(head);
        if (supporting != null && !supporting.isEmpty()) {
            var sub = TextWidget.of(supporting);
            M3Typography.apply(sub, Material3TypeScale::bodyMedium);
            sub.style(s -> s.bind(StyleKey.FOREGROUND, this::secondaryForeground));
            lines.add(sub);
        }
        textCol.children(lines.toArray(Widget[]::new));
        FlexLayoutData.grow(1f).applyTo(textCol);

        var row = RowWidget.create().gap(16f)
                .crossAxisAlignment(threeLine ? CrossAxisAlignment.START : CrossAxisAlignment.CENTER);
        var slots = new java.util.ArrayList<Widget>();
        if (leading != null) {
            leading.style(s -> s.bind(StyleKey.FOREGROUND, this::secondaryForeground));
            slots.add(leading);
        }
        slots.add(textCol);
        if (trailing instanceof TextWidget meta) {
            M3Typography.apply(meta, Material3TypeScale::labelSmall);
            meta.style(s -> s.bind(StyleKey.FOREGROUND, this::secondaryForeground));
        } else if (trailing != null) {
            trailing.style(s -> s.bind(StyleKey.FOREGROUND, this::secondaryForeground));
        }
        if (trailing != null) slots.add(trailing);
        row.children(slots.toArray(Widget[]::new));

        float padBlock = threeLine ? 12f : 8f;
        var container = BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(padBlock));
        container.children(row);
        var minHeight = new MinHeightFrame(minRowHeight());
        minHeight.children(container);
        return minHeight;
    }

    /// Computes resting or Expressive-morphed corner radii honoring {@link M3ListSegmentPosition}.
    private CornerRadii resolveCornerRadii(Material3Tokens tokens) {
        @Nullable M3ListSegmentPosition pos = M3ListSegmentPosition.of(this);
        if (pos == null) return CornerRadii.ZERO;
        float outer = tokens.shapes().large();
        float inner = tokens.shapes().extraSmall();
        boolean pressed = (pseudoStateMask() & org.glavo.oruto.core.style.PseudoState.PRESSED.mask()) != 0;
        boolean morphed = tokens.motion().expressive() && (selected.peek().peek() || pressed);
        float t = Math.clamp(cornerMorph.animateTo(this, morphed ? 1f : 0f, tokens.motion().fastSpatial()), 0f, 1f);
        return switch (pos) {
            case ONLY -> CornerRadii.all(outer);
            case FIRST -> new CornerRadii(outer, outer, inner + (outer - inner) * t, inner + (outer - inner) * t);
            case MIDDLE -> CornerRadii.all(inner + (outer - inner) * t);
            case LAST -> new CornerRadii(inner + (outer - inner) * t, inner + (outer - inner) * t, outer, outer);
        };
    }

    /// Paints the row background, interactive state layer, and bounded ripple behind children.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        var radii = resolveCornerRadii(tokens);
        var shape = RoundedRect.of(bounds, radii);
        if (radii.equals(CornerRadii.ZERO)) {
            canvas.fillRect(bounds, presented(StyleKey.BACKGROUND));
        } else {
            canvas.fillRoundedRect(shape, presented(StyleKey.BACKGROUND));
        }
        if (interactions.interactive() && !org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
            Color ink = selected.peek().peek() ? colors.onSecondaryContainer() : colors.onSurface();
            interactions.paint(this, canvas, bounds, shape, ink, tokens);
        }
    }

    /// Paints the inner focus indicator and optional bottom divider above children.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var radii = resolveCornerRadii(tokens);
        if (interactions.interactive() && !org.glavo.oruto.widgets.SkinDrawing.isEffectivelyDisabled(this)) {
            M3Typography.innerFocusRing(this, canvas, bounds, radii);
        }
        if (showDivider && M3ListSegmentPosition.of(this) == null) {
            var colors = tokens.colors();
            float inset = insetDivider ? 16f : 0f;
            canvas.fillRect(new Rect(bounds.x() + inset, bounds.maxY() - 1f,
                            Math.max(0f, bounds.width() - inset * 2f), 1f),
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
