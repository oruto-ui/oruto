package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Anchors a badge overlay to a target widget without expanding the target's layout footprint
/// or clipping overflow past tight icon/avatar bounds.
@NotNullByDefault
public final class BadgedBoxWidget extends ContainerWidget {
    /// Primary content widget whose exact size defines this container's layout box.
    private final Widget content;
    /// Anchored badge overlay widget.
    private final Widget badge;
    /// Anchor corner/edge alignment (horizontally mirrored in RTL).
    private Alignment alignment = Alignment.TOP_RIGHT;
    /// Offset from the anchored corner/edge in logical dp (`offsetX` mirrors in RTL).
    private float offsetX;
    private float offsetY;
    /// Reactive visibility gate controlling whether {@link #badge} is included in {@link #activeChildren()}.
    private ReadableBooleanSignal badgeVisible = Signal.ofBoolean(true);
    /// Cached visibility flag synced on mount and reactive updates.
    private boolean visible = true;
    /// Cached active child list to avoid allocations.
    private @Unmodifiable List<Widget> activeList;

    /// Creates a badged box anchoring {@code badge} over {@code content}.
    private BadgedBoxWidget(WidgetSource content, WidgetSource badge) {
        this.content = Objects.requireNonNull(content, "content").materialize();
        this.badge = Objects.requireNonNull(badge, "badge").materialize();
        super.children(this.content, this.badge);
        this.activeList = List.of(this.content, this.badge);
    }

    /// Creates a badged box anchoring {@code badge} to {@code content}.
    public static BadgedBoxWidget of(WidgetSource content, WidgetSource badge) {
        return new BadgedBoxWidget(content, badge);
    }

    /// Sets the corner/edge anchor alignment (defaults to {@link Alignment#TOP_RIGHT}, mirrored in RTL).
    public BadgedBoxWidget alignment(Alignment value) {
        checkMutation();
        alignment = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the logical dp offset from the anchored point (`x` mirrors sign in RTL).
    public BadgedBoxWidget offset(float x, float y) {
        checkMutation();
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("Offset must be finite");
        }
        offsetX = x;
        offsetY = y;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets static visibility of the badge overlay.
    public BadgedBoxWidget badgeVisible(boolean value) {
        checkMutation();
        badgeVisible = Signal.ofBoolean(value);
        applyVisibility(value);
        return this;
    }

    /// Binds badge overlay visibility to a reactive boolean signal.
    public BadgedBoxWidget badgeVisible(ReadableBooleanSignal signal) {
        checkMutation();
        badgeVisible = Objects.requireNonNull(signal, "signal");
        applyVisibility(signal.peek());
        return this;
    }

    /// Returns the anchor alignment.
    public Alignment alignment() {
        return alignment;
    }

    /// Reports whether the badge overlay is currently visible.
    public boolean isBadgeVisible() {
        return visible;
    }

    /// Returns the wrapped content widget.
    public Widget content() {
        return content;
    }

    /// Returns the anchored badge widget.
    public Widget badge() {
        return badge;
    }

    private void applyVisibility(boolean next) {
        visible = next;
        activeList = next ? List.of(content, badge) : List.of(content);
        if (isMounted()) {
            var guard = mountGuard();
            runtime().scheduleAfterCommit(() -> {
                if (!guard.isAlive()) return;
                markDirty(DirtyDomain.PAINT);
                markDirty(DirtyDomain.SEMANTICS);
                syncSemanticDescription();
            });
        } else {
            syncSemanticDescription();
        }
    }

    private void syncSemanticDescription() {
        if (visible && badge instanceof BadgeWidget bw) {
            String label = bw.label();
            if (!label.isEmpty()) {
                semanticDescription(label);
                return;
            }
        }
        semanticDescription(null);
    }

    @Override
    protected void onMount() {
        super.onMount();
        visible = badgeVisible.peek();
        activeList = visible ? List.of(content, badge) : List.of(content);
        watchLayoutChange(() -> {
            boolean next = badgeVisible.get();
            if (next == visible) return false;
            applyVisibility(next);
            return true;
        });
    }

    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return activeList;
    }

    private static float anchorX(Alignment a) {
        return switch (a) {
            case TOP_LEFT, CENTER_LEFT, BOTTOM_LEFT -> 0f;
            case TOP_CENTER, CENTER, BOTTOM_CENTER -> 0.5f;
            case TOP_RIGHT, CENTER_RIGHT, BOTTOM_RIGHT -> 1f;
        };
    }

    private static float anchorY(Alignment a) {
        return switch (a) {
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> 0f;
            case CENTER_LEFT, CENTER, CENTER_RIGHT -> 0.5f;
            case BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT -> 1f;
        };
    }

    /// Measures {@code content} as this widget's exact footprint and centers {@code badge} on the anchor.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var cm = cx.layout(content, limits, cx.parentUsesBaseline());
        cx.place(content, 0f, 0f);
        var bm = cx.layout(badge, BoxConstraints.unbounded(), false);
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float ax = anchorX(alignment);
        float ay = anchorY(alignment);
        if (rtl) ax = 1f - ax;
        float dx = rtl ? -offsetX : offsetX;
        float bx = cm.width() * ax - bm.width() * 0.5f + dx;
        float by = cm.height() * ay - bm.height() * 0.5f + offsetY;
        cx.place(badge, bx, by);
        return cm;
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(content);
    }
}
