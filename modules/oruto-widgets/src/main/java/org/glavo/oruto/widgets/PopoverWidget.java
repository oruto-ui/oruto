package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.text.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import java.util.Optional;
import java.util.function.*;
import org.jetbrains.annotations.*;

/// Non-modal floating card. Connect the anchor's action to toggle or a controlled signal.
@NotNullByDefault
public final class PopoverWidget extends ContainerWidget {
    private final Widget anchor;
    private final ShowWidget overlay;
    private final BooleanSignal local = Signal.ofBoolean(false);
    private ReadableBooleanSignal visible = local;
    private Consumer<Boolean> change = local::set;
    private PopoverPlacement placement = PopoverPlacement.BOTTOM_START;
    private float gap = 6, inline = 12, block = 12;
    private float maxWidth = Float.POSITIVE_INFINITY, maxHeight = Float.POSITIVE_INFINITY;
    private boolean outside = true, escape = true, autoFocus = true, restore = true;
    private @Nullable OpticalGlassSpec glass;
    private @Nullable FocusTarget previous;
    private @Nullable MountGuard guard;
    private FocusOrigin origin = FocusOrigin.PROGRAMMATIC;
    private boolean ring, shown, outsideDismiss, firstPlacement;

    private PopoverWidget(Widget anchor, Supplier<Widget> content) {
        this.anchor = anchor;
        overlay = ShowWidget.when(() -> visible.get(), () -> panel(content));
        children(anchor, overlay);
        onKey(EventPhase.BUBBLING, cx -> {
            if (!cx.isDefaultPrevented() && escape && isOpen() && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                // Nested controls process unconsumed keys after bubbling.
                for (@Nullable Widget node = cx.target(); node != null && node != this; node = node.parent()) {
                    if (node.isOverlay()) return;
                }
                close();
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
    }

    public static PopoverWidget of(Widget anchor, Widget content) { return of(anchor, () -> content); }
    public static PopoverWidget of(Widget anchor, Supplier<Widget> content) { return new PopoverWidget(anchor, content); }
    public static PopoverWidget controlled(Widget anchor, ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                     Supplier<Widget> content) {
        var result = of(anchor, content);
        result.visible = open;
        result.change = onOpenChange;
        return result;
    }

    public PopoverWidget placement(PopoverPlacement value) { checkBeforeMount(); placement = value; return this; }
    public PopoverWidget offset(float logicalPx) { checkBeforeMount(); gap = logicalPx; return this; }
    public PopoverWidget maxWidth(float px) { checkBeforeMount(); maxWidth = px; return this; }
    public PopoverWidget maxHeight(float px) { checkBeforeMount(); maxHeight = px; return this; }
    public PopoverWidget padding(float inline, float block) { checkBeforeMount(); this.inline = inline; this.block = block; return this; }
    public PopoverWidget dismissOnOutsidePress(boolean enabled) { checkMutation(); outside = enabled; return this; }
    public PopoverWidget dismissOnEscape(boolean enabled) { checkMutation(); escape = enabled; return this; }
    public PopoverWidget autoFocus(boolean enabled) { checkMutation(); autoFocus = enabled; return this; }
    public PopoverWidget restoreFocusOnClose(boolean enabled) { checkMutation(); restore = enabled; return this; }
    public PopoverWidget opticalGlass(@Nullable OpticalGlassSpec spec) { checkBeforeMount(); glass = spec; return this; }

    public void open() { if (!isOpen()) change.accept(true); }
    public void close() { dismiss(true); }
    public void toggle() { if (isOpen()) close(); else open(); }
    public boolean isOpen() { return visible.peek(); }
    @Override public boolean isOverlay() { return isOpen(); }
    @Override public void onOutsidePress() { if (outside) dismiss(false); }

    private void dismiss(boolean returnFocus) {
        if (!isOpen()) return;
        outsideDismiss = !returnFocus;
        change.accept(false);
        if (isOpen()) outsideDismiss = false;
    }

    private Widget panel(Supplier<Widget> content) {
        var card = BoxWidget.create().child(new Component() {
            @Override protected Widget build(BuildContext cx) { return content.get(); }
        });
        card.focusScope(FocusScopeConfig.DEFAULT.withRememberLastFocus(true));
        card.hitTestPolicy(HitTestPolicy.OPAQUE);
        card.style(s -> {
            s.paddingInline(inline).paddingBlock(block).borderWidth(1)
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().popoverRadius()))
                    .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationMd())
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        var t = Theme.from(environment());
                        return t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? t.palette().border() : t.palette().borderSubtle();
                    });
            if (glass != null) s.set(StyleKey.OPTICAL_GLASS, Optional.of(glass));
            else s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()));
        });
        return card;
    }

    @Override protected void onMount() {
        watchLayout(visible::get);
        var mount = mountGuard();
        mountScope().effect(() -> {
            if (visible.get() == shown) return;
            shown = visible.peek();
            var focus = focusManager();
            if (shown) {
                previous = focus.currentFocus();
                guard = previous == null ? null : previous.widget().mountGuard();
                origin = Objects.requireNonNullElse(focus.currentFocusOrigin(), FocusOrigin.PROGRAMMATIC);
                ring = focus.isFocusVisible();
                runtime().scheduleAfterCommit(() -> {
                    if (!mount.isAlive() || !isOpen()) return;
                    if (firstPlacement) {
                        // The anchor did not yet have published bounds. Focus only after
                        // the panel has been placed against the actual viewport.
                        markDirty(DirtyDomain.LAYOUT);
                        runtime().scheduleAfterCommit(() -> focusPanel(mount));
                    } else focusPanel(mount);
                });
            } else {
                var saved = previous;
                var alive = guard;
                var cause = origin;
                boolean showRing = ring;
                if (restore && !outsideDismiss && saved != null && alive != null) runtime().scheduleAfterCommit(() -> {
                    if (mount.isAlive() && !isOpen() && alive.isAlive()) focus.requestFocus(saved, cause, showRing);
                });
                outsideDismiss = false;
                previous = null;
                guard = null;
            }
        });
    }

    private void focusPanel(MountGuard mount) {
        if (!mount.isAlive() || !isOpen() || !autoFocus) return;
        var focus = focusManager();
        if (!focus.focusInitial(overlay, FocusOrigin.PROGRAMMATIC))
            focus.focusInitial(anchor, FocusOrigin.PROGRAMMATIC);
    }

    @Override protected void onUnmount() {
        shown = outsideDismiss = false;
        previous = null;
        guard = null;
    }

    /// Prefer the requested side unless the other side has more usable room inside `[min, max]`.
    private float adjacent(float start, float extent, float span, float min, float max, boolean before) {
        float near = start - min - 8 - gap, far = max - start - extent - gap - 8;
        if (before ? near < span && far > near : far < span && near > far) before = !before;
        return before ? -span - gap : extent + gap;
    }

    private static float clamp(float world, float offset, float span, float min, float max) {
        float pad = Math.min(8, Math.max(0, (max - min) / 2));
        return Math.clamp(world + offset, min + pad, Math.max(min + pad, max - span - pad)) - world;
    }

    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(anchor);
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var a = cx.layout(anchor, limits, cx.parentUsesBaseline());
        cx.place(anchor, 0, 0);
        var snapshot = runtime().lastHitTestSnapshot();
        var hit = snapshot == null ? null : snapshot.entry(anchor, null);
        var view = snapshot == null ? new Size(a.width(), a.height()) : snapshot.viewportSize();
        float left = hit == null ? 0 : hit.worldBounds().x();
        float top = hit == null ? 0 : hit.worldBounds().y();
        var clip = new Rect(0, 0, view.width(), view.height());
        // Geometry is relative to the nearest scroll boundary, whose offset may have
        // changed since the last committed hit snapshot.
        var geometry = layoutGeometry();
        if (geometry != null) {
            left = geometry.snappedLogicalBounds().x();
            top = geometry.snappedLogicalBounds().y();
            for (var node = parent(); node != null; node = node.parent()) {
                boolean isBoundary = node.isViewportClipBoundary();
                boolean isClipBox = node instanceof BoxWidget box && box.clipContent();
                if (!isBoundary && !isClipBox) continue;
                var parentGeometry = node.layoutGeometry();
                if (parentGeometry == null) continue;
                var pb = parentGeometry.snappedLogicalBounds();
                if (isBoundary) {
                    left += pb.x();
                    top += pb.y();
                    if (node instanceof ScrollViewWidget scroll) {
                        left -= (float) scroll.scrollX();
                        top -= (float) scroll.scrollY();
                    } else if (node instanceof VirtualListWidget<?> list) top -= (float) list.localScrollOffset();
                }
                double cxClip = pb.x(), cyClip = pb.y();
                for (var ancestor = node.parent(); ancestor != null; ancestor = ancestor.parent()) {
                    if (!ancestor.isViewportClipBoundary()) continue;
                    var ag = ancestor.layoutGeometry();
                    if (ag == null) break;
                    var ab = ag.snappedLogicalBounds();
                    cxClip += ab.x();
                    cyClip += ab.y();
                    if (ancestor instanceof ScrollViewWidget scroll) {
                        cxClip -= scroll.scrollX();
                        cyClip -= scroll.scrollY();
                    } else if (ancestor instanceof VirtualListWidget<?> list) cyClip -= list.localScrollOffset();
                }
                clip = clip.intersect(new Rect((float) cxClip, (float) cyClip, pb.width(), pb.height()));
            }
        }
        var panel = cx.layout(overlay, new BoxConstraints(0, Math.max(0, Math.min(maxWidth, clip.width() - 16)),
                0, Math.max(0, Math.min(maxHeight, clip.height() - 16))), false);
        firstPlacement = hit == null;
        boolean vertical = cx.writingMode().isVertical();
        boolean rtl = !vertical && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        boolean reverse = cx.writingMode() == WritingMode.VERTICAL_RL;
        float i = vertical ? top : left, b = vertical ? left : top;
        float ai = a.inlineSize(cx.writingMode()), ab = a.blockSize(cx.writingMode());
        float pi = panel.inlineSize(cx.writingMode()), pb = panel.blockSize(cx.writingMode());
        float x, y;
        if (placement == PopoverPlacement.START || placement == PopoverPlacement.END) {
            x = adjacent(i, ai, pi, vertical ? clip.y() : clip.x(), vertical ? clip.maxY() : clip.maxX(),
                    (placement == PopoverPlacement.START) != rtl);
            y = (ab - pb) / 2;
        } else {
            boolean above = switch (placement) {
                case TOP_START, TOP, TOP_END -> true;
                default -> false;
            };
            x = switch (placement) {
                case TOP, BOTTOM -> (ai - pi) / 2;
                case TOP_START, BOTTOM_START -> rtl ? ai - pi : 0;
                default -> rtl ? 0 : ai - pi;
            };
            y = adjacent(b, ab, pb, vertical ? clip.x() : clip.y(), vertical ? clip.maxX() : clip.maxY(),
                    above != reverse);
        }
        cx.place(overlay, clamp(left, vertical ? y : x, panel.width(), clip.x(), clip.maxX()),
                clamp(top, vertical ? x : y, panel.height(), clip.y(), clip.maxY()));
        return a;
    }
}
