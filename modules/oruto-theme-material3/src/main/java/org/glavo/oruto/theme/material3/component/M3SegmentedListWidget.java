package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.M3ListSegmentPosition;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ListItemWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 Expressive segmented list container stacking ordered rows with `2dp` transparent gaps,
/// injecting per-position {@link M3ListSegmentPosition} corner metadata (`16dp` outer / `4dp` inner),
/// and painting `surfaceContainerLow` rounded cards for arbitrary custom row widgets.
@NotNullByDefault
public final class M3SegmentedListWidget extends ContainerWidget implements UnderlayPainter {
    /// Default vertical gap in logical dp between adjacent segments.
    public static final float DEFAULT_GAP = 2f;

    /// Vertical gap in logical dp between adjacent items.
    private float gap = DEFAULT_GAP;
    /// Cached per-child y offsets computed during the most recent layout pass.
    private float[] childY = new float[0];
    /// Cached per-child heights computed during the most recent layout pass.
    private float[] childH = new float[0];

    /// Creates a segmented list container holding {@code items}.
    public M3SegmentedListWidget(List<? extends Widget> items) {
        Objects.requireNonNull(items, "items");
        semanticRole(SemanticRole.LIST);
        focusable(false);
        var array = new Widget[items.size()];
        for (int i = 0; i < items.size(); i++) {
            array[i] = Objects.requireNonNull(items.get(i), "item");
        }
        assignPositions(array);
        children(array);
    }

    /// Creates a segmented list from varargs widgets.
    public static M3SegmentedListWidget of(Widget... items) {
        return new M3SegmentedListWidget(List.of(items));
    }

    /// Creates a segmented list from an ordered list of widgets.
    public static M3SegmentedListWidget of(List<? extends Widget> items) {
        return new M3SegmentedListWidget(items);
    }

    /// Sets the vertical transparent gap in logical dp between adjacent rows (default `2dp`).
    public M3SegmentedListWidget gap(float dp) {
        checkMutation();
        if (!Float.isFinite(dp) || dp < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0: " + dp);
        }
        if (Float.compare(gap, dp) != 0) {
            gap = dp;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the vertical transparent gap between segments in logical dp.
    public float gap() {
        return gap;
    }

    /// Returns the assigned {@link M3ListSegmentPosition} for child at {@code index}.
    public M3ListSegmentPosition positionOf(int index) {
        var list = children();
        if (index < 0 || index >= list.size()) {
            throw new IndexOutOfBoundsException("Index " + index + " out of range for size " + list.size());
        }
        return positionFor(index, list.size());
    }

    /// Computes segment position for {@code index} in a list of length {@code count}.
    private static M3ListSegmentPosition positionFor(int index, int count) {
        if (count <= 1) return M3ListSegmentPosition.ONLY;
        if (index == 0) return M3ListSegmentPosition.FIRST;
        if (index == count - 1) return M3ListSegmentPosition.LAST;
        return M3ListSegmentPosition.MIDDLE;
    }

    /// Stamps {@link M3ListSegmentPosition} onto every child widget.
    private static void assignPositions(Widget[] items) {
        for (int i = 0; i < items.length; i++) {
            M3ListSegmentPosition.set(items[i], positionFor(i, items.length));
        }
    }

    /// Returns an immutable snapshot of ordered child items.
    public @Unmodifiable List<Widget> items() {
        return List.copyOf(new ArrayList<>(children()));
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var list = children();
        int count = list.size();
        if (childY.length != count) {
            childY = new float[count];
            childH = new float[count];
        }
        float maxW = 0f;
        float y = 0f;
        BoxConstraints childLimits = new BoxConstraints(
                limits.minWidth(), limits.maxWidth(), 0f, Float.POSITIVE_INFINITY);
        for (int i = 0; i < count; i++) {
            Widget child = list.get(i);
            M3ListSegmentPosition.set(child, positionFor(i, count));
            LayoutMetrics m = cx.layout(child, childLimits, false);
            childY[i] = y;
            childH[i] = m.height();
            cx.place(child, 0f, y);
            maxW = Math.max(maxW, m.width());
            y += m.height();
            if (i + 1 < count) y += gap;
        }
        Size size = limits.constrain(new Size(maxW, y));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints rounded `surfaceContainerLow` segment cards behind custom row widgets that do not paint their own.
    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var list = children();
        var tokens = Material3Tokens.from(environment());
        var fill = Brush.solid(tokens.colors().surfaceContainerLow());
        float outer = tokens.shapes().large();
        float inner = tokens.shapes().extraSmall();
        for (int i = 0; i < list.size() && i < childY.length; i++) {
            Widget child = list.get(i);
            if (child instanceof ListItemWidget || child instanceof M3ListItemWidget) continue;
            var pos = positionFor(i, list.size());
            CornerRadii radii = switch (pos) {
                case ONLY -> CornerRadii.all(outer);
                case FIRST -> new CornerRadii(outer, outer, inner, inner);
                case MIDDLE -> CornerRadii.all(inner);
                case LAST -> new CornerRadii(inner, inner, outer, outer);
            };
            var cardRect = new Rect(0f, childY[i], bounds.width(), childH[i]);
            if (!cardRect.isEmpty()) {
                canvas.fillRoundedRect(RoundedRect.of(cardRect, radii), fill);
            }
        }
    }
}
