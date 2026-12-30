package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Overlapping horizontal (or vertical-axis) stack of {@link AvatarWidget} instances with a trailing `+N` overflow chip.
@NotNullByDefault
public final class AvatarGroupWidget extends ContainerWidget {
    /// Source avatars in logical display order.
    private final @Unmodifiable List<AvatarWidget> avatars;
    /// Maximum number of individual avatars displayed before summarizing remaining entries.
    private int maxVisible = 5;
    /// Uniform diameter propagated to every displayed avatar and overflow chip.
    private float size = 32f;
    /// Explicit negative spacing overlap, or NaN to use `size * 0.28f`.
    private float overlap = Float.NaN;
    /// Optional separator ring color supplier painted around each avatar.
    private @Nullable Supplier<Color> ringColor;

    /// Initializes the group with immutable avatar references.
    private AvatarGroupWidget(List<AvatarWidget> avatars) {
        this.avatars = List.copyOf(Objects.requireNonNull(avatars));
        rebuildChildren();
    }

    /// Creates an avatar group from a list.
    public static AvatarGroupWidget of(List<AvatarWidget> avatars) {
        return new AvatarGroupWidget(avatars);
    }

    /// Creates an avatar group from varargs.
    public static AvatarGroupWidget of(AvatarWidget... avatars) {
        return new AvatarGroupWidget(List.of(avatars));
    }

    /// Sets the maximum visible avatar count before showing a `+N` overflow chip.
    public AvatarGroupWidget maxVisible(int count) {
        checkMutation();
        if (count < 1) throw new IllegalArgumentException("maxVisible must be >= 1");
        if (maxVisible != count) {
            maxVisible = count;
            rebuildChildren();
        }
        return this;
    }

    /// Sets uniform diameter for all visible avatars and the overflow chip.
    public AvatarGroupWidget size(float logicalPx) {
        checkMutation();
        if (!(logicalPx > 0f) || !Float.isFinite(logicalPx)) {
            throw new IllegalArgumentException("AvatarGroup size must be finite and positive");
        }
        size = logicalPx;
        rebuildChildren();
        return this;
    }

    /// Sets the overlap distance in dp, clamped to `[0, size * 0.6f]`.
    public AvatarGroupWidget overlap(float logicalPx) {
        checkMutation();
        if (!Float.isFinite(logicalPx)) throw new IllegalArgumentException("Invalid overlap");
        overlap = logicalPx;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Overrides the separator ring color around each avatar.
    public AvatarGroupWidget ringColor(@Nullable Color color) {
        checkMutation();
        ringColor = color == null ? null : () -> color;
        rebuildChildren();
        return this;
    }

    /// Dynamically resolves the separator ring color around each avatar.
    public AvatarGroupWidget ringColor(Supplier<Color> color) {
        checkMutation();
        ringColor = Objects.requireNonNull(color);
        rebuildChildren();
        return this;
    }

    /// Number of overflow avatars hidden behind the `+N` chip.
    public int overflowCount() {
        return Math.max(0, avatars.size() - maxVisible);
    }

    /// Reconciles child avatars and optional overflow chip.
    private void rebuildChildren() {
        int visible = Math.min(avatars.size(), maxVisible);
        int overflow = avatars.size() - visible;
        var list = new ArrayList<Widget>(visible + (overflow > 0 ? 1 : 0));
        for (int i = 0; i < visible; i++) {
            var avatar = avatars.get(i);
            avatar.size(size);
            if (ringColor != null) avatar.ringColor(ringColor);
            else avatar.ring(true);
            list.add(avatar);
        }
        if (overflow > 0) {
            list.add(new OverflowChip(overflow, size, ringColor));
        }
        children(list.toArray(Widget[]::new));
        markDirty(DirtyDomain.LAYOUT);
    }

    /// Resolves the clamped overlap offset for the current size.
    private float resolvedOverlap() {
        float raw = Float.isNaN(overlap) ? size * 0.28f : overlap;
        return Math.clamp(raw, 0f, size * 0.6f);
    }

    /// Places visible avatars and overflow chip along the inline axis with overlap and RTL mirroring.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var mode = cx.writingMode();
        boolean vertical = mode.isVertical();
        boolean rtl = !vertical && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var kids = children();
        if (kids.isEmpty()) return LayoutMetrics.of(0f, 0f);
        float step = Math.max(1f, size - resolvedOverlap());
        var tight = BoxConstraints.tight(new Size(size, size));
        for (var kid : kids) cx.layout(kid, tight, false);
        float totalInline = size + step * (kids.size() - 1);
        float width = vertical ? size : totalInline;
        float height = vertical ? totalInline : size;
        var constrained = limits.constrain(new Size(width, height));
        for (int i = 0; i < kids.size(); i++) {
            float offset = i * step;
            if (vertical) {
                cx.place(kids.get(i), 0f, offset);
            } else {
                cx.place(kids.get(i), rtl ? constrained.width() - size - offset : offset, 0f);
            }
        }
        return LayoutMetrics.of(constrained.width(), constrained.height());
    }

    /// Trailing circular `+N` chip matching the stacked avatar geometry.
    @NotNullByDefault
    private static final class OverflowChip extends ThemedControl<OverflowChip> {
        /// Hidden avatar count rendered as `+<count>`.
        private final int count;
        /// Uniform diameter matching sibling avatars.
        private final float size;
        /// Optional separator ring color supplier.
        private final @Nullable Supplier<Color> ringColor;

        /// Creates an overflow chip.
        OverflowChip(int count, float size, @Nullable Supplier<Color> ringColor) {
            super(new Passive(), new ChipSkin());
            this.count = count;
            this.size = size;
            this.ringColor = ringColor;
            focusable(false);
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            semanticName("+" + count + " more");
        }

        /// Exposes group semantics for the summary chip.
        @Override public SemanticRole semanticRole() { return SemanticRole.GROUP; }

        /// Shapes the overflow label using the inherited font chain.
        private @Nullable org.glavo.oruto.text.TextLayoutResult shapeText(String text, float fontSize, float weight) {
            return shape(text, 0L, WritingMode.HORIZONTAL_TB, fontSize, Float.POSITIVE_INFINITY, weight);
        }

        /// Passive behavior.
        @NotNullByDefault
        private static final class Passive implements ControlBehavior<OverflowChip> {}

        /// Paints the neutral circle, separator ring, and `+N` counter label.
        @NotNullByDefault
        private static final class ChipSkin implements ControlSkin<OverflowChip> {
            /// Cached count label avoiding per-paint shaping.
            private @Nullable String cachedText;
            /// Cached font size for {@link #cachedLayout}.
            private float cachedSize;
            /// Cached shaped label.
            private @Nullable org.glavo.oruto.text.TextLayoutResult cachedLayout;

            /// Reserves exact square bounds.
            @Override public LayoutMetrics measure(OverflowChip c, LayoutContext cx, BoxConstraints limits) {
                var s = limits.constrain(new Size(c.size, c.size));
                return LayoutMetrics.of(s.width(), s.height());
            }

            /// Draws the neutral chip circle and centered count text.
            @Override public void paint(OverflowChip c, Canvas canvas, Rect box, float scale) {
                var p = c.theme().palette();
                float r = Math.min(box.width(), box.height()) * 0.5f - 1f;
                canvas.fillCircle(box.centerX(), box.centerY(), r, Brush.solid(p.surfaceSubtle()));
                Color ring = c.ringColor != null ? c.ringColor.get() : p.surface();
                canvas.strokeCircle(box.centerX(), box.centerY(), r, 2f, Brush.solid(ring));
                String text = "+" + c.count;
                float fontSize = Math.max(8f, c.size * 0.34f);
                if (!text.equals(cachedText) || fontSize != cachedSize) {
                    cachedLayout = c.shapeText(text, fontSize, 600f);
                    cachedText = text;
                    cachedSize = fontSize;
                }
                var label = cachedLayout;
                if (label != null) {
                    canvas.drawGlyphRuns(label.glyphRuns(),
                            box.centerX() - label.extent().width() * 0.5f,
                            box.centerY() - label.extent().height() * 0.5f,
                            Brush.solid(p.textPrimary()));
                }
            }
        }
    }
}
