package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.text.TextDirection;
import java.util.function.Supplier;

/// Viewport-local chrome shared by ordinary and virtual scroll hosts.
@NotNullByDefault
public final class OverlayBars {
    /// Prebuilt paints for resting, hot and high-contrast thumbs.
    private static final Brush LIGHT = Brush.solid(Color.argb8(0x461a2438)),
            LIGHT_HOT = Brush.solid(Color.argb8(0x881a2438)),
            DARK = Brush.solid(Color.argb8(0x52e6eefc)), DARK_HOT = Brush.solid(Color.argb8(0x96e6eefc)),
            WHITE = Brush.solid(Color.WHITE), BLACK = Brush.solid(Color.argb8(0xff000000));
    /// Optional track insets reserving fixed headers or pinned column zones.
    @FunctionalInterface
    @NotNullByDefault
    public interface TrackInsets {
        /// Supplies the top, left, and right track insets for the current viewport layout.
        Insets insets();
    }
    /// Immutable pixel insets restricting overlay scrollbar tracks inside a viewport.
    @NotNullByDefault
    public record Insets(float top, float left, float right) {
        /// Zero insets spanning the full viewport bounds.
        public static final Insets ZERO = new Insets(0f, 0f, 0f);
    }
    /// Pointer capture owner.
    private final Widget owner;
    /// Supported axes for track layout and thumb dragging.
    private final ScrollableViewport viewport;
    /// Runtime is available only while mounted.
    private final Supplier<UIRuntime> ui;
    /// Supplies track insets for fixed headers or pinned columns.
    private final TrackInsets insets;
    /// Physical tracks.
    private final Track vertical = new Track(), horizontal = new Track();
    /// Shared visibility policy field for single-policy scroll hosts.
    ScrollBarPolicy policy = ScrollBarPolicy.AUTO;
    /// Visibility policy for the vertical axis.
    ScrollBarPolicy verticalPolicy = ScrollBarPolicy.AUTO;
    /// Visibility policy for the horizontal axis.
    ScrollBarPolicy horizontalPolicy = ScrollBarPolicy.AUTO;
    /// Active pointer and grab distance from the thumb start.
    private int pointer = -1;
    /// Local grab offset.
    private float grab;
    /// Hover and capture are independent.
    private @Nullable Track hover, drag;

    /// Binds a single scroll host with full-viewport tracks.
    public <V extends Widget & ScrollableViewport> OverlayBars(V owner, Supplier<UIRuntime> ui) {
        this(owner, ui, () -> Insets.ZERO);
    }

    /// Binds a single scroll host with dynamic track insets for headers or pinned columns.
    public <V extends Widget & ScrollableViewport> OverlayBars(V owner, Supplier<UIRuntime> ui, TrackInsets insets) {
        this.viewport = owner;
        this.owner = owner;
        this.ui = ui;
        this.insets = java.util.Objects.requireNonNull(insets, "insets");
    }

    /// Whether this contact controls a thumb.
    public boolean isDragging(int pointerId) { return drag != null && pointer == pointerId; }

    /// Whether either thumb is captured.
    public boolean isDragging() { return drag != null; }

    /// Clears transient interaction state.
    public void reset() { pointer = -1; hover = drag = null; }

    /// Whether direct dirty-state mutations are allowed in the current commit phase.
    private boolean interactivePhase() {
        var phase = ui.get().currentPhase();
        return phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS;
    }

    /// Boundary transitions can arrive without a local MOVE.
    public void leave() {
        if (hover == null) return;
        hover = null;
        if (drag == null && interactivePhase()) {
            owner.markDirty(DirtyDomain.PAINT);
        }
    }

    /// Applies the visibility policy to both axes and releases any active thumb capture.
    public void policy(ScrollBarPolicy next) {
        var value = java.util.Objects.requireNonNull(next);
        policy = value;
        verticalPolicy = value;
        horizontalPolicy = value;
        if (pointer >= 0) ui.get().inputDispatcher().releasePointerCapture(pointer);
        reset();
        owner.markDirty(DirtyDomain.PAINT);
    }

    /// Applies the visibility policy to the vertical axis only.
    public void verticalPolicy(ScrollBarPolicy next) {
        verticalPolicy = java.util.Objects.requireNonNull(next);
        if (verticalPolicy == ScrollBarPolicy.NEVER && drag == vertical && pointer >= 0) {
            ui.get().inputDispatcher().releasePointerCapture(pointer);
            reset();
        }
        owner.markDirty(DirtyDomain.PAINT);
    }

    /// Applies the visibility policy to the horizontal axis only.
    public void horizontalPolicy(ScrollBarPolicy next) {
        horizontalPolicy = java.util.Objects.requireNonNull(next);
        if (horizontalPolicy == ScrollBarPolicy.NEVER && drag == horizontal && pointer >= 0) {
            ui.get().inputDispatcher().releasePointerCapture(pointer);
            reset();
        }
        owner.markDirty(DirtyDomain.PAINT);
    }

    /// Mutable geometry reused by hit testing and painting.
    @NotNullByDefault
    private static final class Track {
        /// Track origin, thumb position, size and available travel.
        float start, pos, size, travel;
        /// Maximum scroll offset.
        double max;
        /// Whether the track participates in the current layout.
        boolean visible;
        /// Last painted geometry for unchanged frames.
        RoundedRect pill = RoundedRect.of(0, 0, 0, 0, 0);

        /// Resolves fractional scroll offsets without rounding the content length.
        void layout(float origin, float viewport, double content, double offset, boolean corner, boolean reverseCorner) {
            max = Math.max(0, content - viewport);
            start = origin + (reverseCorner ? 12 : 2);
            float span = Math.max(1, viewport - 4 - (corner ? 10 : 0));
            size = Math.clamp((float) (span * (viewport / Math.max(content, viewport))), Math.min(24, span), span);
            travel = span - size;
            pos = start + (max == 0 ? 0 : (float) Math.clamp(offset / max, 0, 1) * travel);
        }

        /// Retains the immutable shape between paints.
        void paint(Canvas canvas, float x, float y, float w, float h, Brush ink, boolean contrast) {
            var r = pill.bounds();
            if (x != r.x() || y != r.y() || w != r.width() || h != r.height())
                pill = RoundedRect.of(x, y, w, h, Math.min(w, h) / 2);
            canvas.fillRoundedRect(pill, ink);
            if (contrast) canvas.strokeRoundedRect(pill, 1, BLACK);
        }
    }

    /// Resolves the physical side of the vertical strip.
    private boolean left() {
        var env = owner.environment();
        return !env.get(Environment.WRITING_MODE).isVertical() && env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Accounts for the shared corner when both axes overflow.
    private Insets layout(Rect b) {
        var ins = insets.insets();
        float top = Math.max(0f, ins.top());
        float left = Math.max(0f, ins.left());
        float right = Math.max(0f, ins.right());
        float h = Math.max(0f, b.height() - top);
        float w = Math.max(0f, b.width() - left - right);
        @Nullable var hx = viewport.horizontalScrollPosition();
        @Nullable var vy = viewport.verticalScrollPosition();
        vertical.visible = vy != null && switch (verticalPolicy) {
            case NEVER -> false;
            case ALWAYS -> h > 0f && b.width() > 10f;
            case AUTO -> vy.contentExtent() > h + .5 && h > 0f && b.width() > 10f;
        };
        horizontal.visible = hx != null && switch (horizontalPolicy) {
            case NEVER -> false;
            case ALWAYS -> w > 10f && h > 10f;
            case AUTO -> hx.contentExtent() > w + .5 && w > 10f && h > 10f;
        };
        if (vy != null && vertical.visible) {
            vertical.layout(top, h, vy.contentExtent(), vy.offset(), horizontal.visible, false);
        }
        if (hx != null && horizontal.visible) {
            horizontal.layout(left, w, hx.contentExtent(), hx.offset(), vertical.visible, vertical.visible && left());
        }
        return new Insets(top, left, right);
    }

    /// Paints only visible tracks, honoring dynamic scrollbar auto-hide when enabled.
    public void paint(Canvas canvas, Rect b) {
        if ((verticalPolicy == ScrollBarPolicy.NEVER && horizontalPolicy == ScrollBarPolicy.NEVER) || b.isEmpty()) {
            return;
        }
        layout(b);
        boolean dynamic = owner.environment().get(Environment.DYNAMIC_SCROLLBARS);
        if (vertical.visible && (verticalPolicy != ScrollBarPolicy.AUTO || !dynamic || hover == vertical || drag == vertical)) {
            paint(canvas, b, vertical);
        }
        if (horizontal.visible && (horizontalPolicy != ScrollBarPolicy.AUTO || !dynamic || hover == horizontal || drag == horizontal)) {
            paint(canvas, b, horizontal);
        }
    }

    /// Selects cached colors for the host appearance.
    private void paint(Canvas canvas, Rect b, Track t) {
        var appearance = owner.environment().get(Environment.SYSTEM_APPEARANCE);
        boolean hc = appearance.highContrast() || owner.environment().get(Environment.HIGH_CONTRAST);
        boolean hot = t == drag || t == hover;
        var ink = hc ? WHITE : appearance.colorScheme() == ColorScheme.DARK ? hot ? DARK_HOT : DARK : hot ? LIGHT_HOT : LIGHT;
        float width = hot ? 6 : 4;
        if (t == vertical) t.paint(canvas, left() ? 2 : b.width() - width - 2, t.pos, width, t.size, ink, hc);
        else t.paint(canvas, t.pos, b.height() - width - 2, t.size, width, ink, hc);
    }

    /// Captures the thumb before children handle the press. Track presses center it immediately.
    public void pointer(RoutedEventContext<PointerEvent> cx) {
        tryHandlePointer(cx);
    }

    /// Handles overlay scrollbar interaction, returning {@code true} when the event was consumed.
    public boolean tryHandlePointer(RoutedEventContext<PointerEvent> cx) {
        var e = cx.event();
        if (e.action() == PointerAction.CANCEL && !interactivePhase()) {
            reset();
            return false;
        }
        if ((verticalPolicy == ScrollBarPolicy.NEVER && horizontalPolicy == ScrollBarPolicy.NEVER)
                || e.action() == PointerAction.SCROLL
                || drag != null && pointer != e.pointerId()) {
            return false;
        }
        @Nullable var hits = ui.get().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(owner, null);
        if (entry == null) return false;
        var b = entry.worldBounds();
        var ins = layout(b);
        float x = cx.logicalX() - b.x(), y = cx.logicalY() - b.y();
        boolean edge = left() ? x < 10 : x >= b.width() - 10;
        boolean bottom = y >= b.height() - 10;
        boolean inV = vertical.visible && y >= ins.top() && edge && !(horizontal.visible && bottom);
        boolean inH = horizontal.visible && x >= ins.left() && x <= b.width() - ins.right()
                && bottom && !(vertical.visible && edge);
        @Nullable Track hit = inV ? vertical : inH ? horizontal : null;
        if (e.action() == PointerAction.LEAVE || x < 0 || y < 0 || x >= b.width() || y >= b.height()) hit = null;
        if (drag == null && hover != hit) {
            hover = hit;
            if (interactivePhase()) owner.markDirty(DirtyDomain.PAINT);
        }
        var dispatcher = ui.get().inputDispatcher();
        if (drag == null) {
            if (hit == null || hit.max == 0 || e.action() != PointerAction.DOWN || e.button() > 1) return false;
            pointer = e.pointerId();
            dispatcher.setPointerCapture(pointer, owner, null);
            drag = hit;
            grab = (hit == vertical ? y : x) - hit.pos;
            owner.markDirty(DirtyDomain.PAINT);
            if (grab >= 0 && grab <= hit.size) {
                cx.preventDefault();
                cx.stopPropagation();
                return true;
            }
            grab = hit.size / 2;
        } else if (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL) {
            dispatcher.releasePointerCapture(pointer);
            reset();
            hover = hit;
            if (interactivePhase()) owner.markDirty(DirtyDomain.PAINT);
        } else if (e.action() != PointerAction.MOVE) return false;
        if (drag != null && drag.visible && drag.travel > 0) {
            float coord = drag == vertical ? y : x;
            double value = drag.max * Math.clamp((coord - drag.start - grab) / drag.travel, 0, 1);
            @Nullable var position = drag == horizontal ? viewport.horizontalScrollPosition() : viewport.verticalScrollPosition();
            if (position != null) position.jumpTo(value);
        }
        cx.preventDefault();
        cx.stopPropagation();
        return true;
    }
}
