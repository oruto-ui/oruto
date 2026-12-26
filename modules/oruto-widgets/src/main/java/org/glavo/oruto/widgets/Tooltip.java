package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.*;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.widgets.theme.*;
import java.util.Objects;
import java.util.function.*;

/// Non-activating hover and focus hint. Delays use the owning runtime clock.
@NotNullByDefault
@SuppressWarnings("exports")
public final class Tooltip extends ContainerWidget implements FrameTicker, HoverBoundary {
    /// Last dismissal time per runtime, without extending the window lifetime.
    private static final java.util.Map<UiRuntime, Long> CLOSED =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /// Current hint for direct pointer handoff between adjacent anchors.
    private static final java.util.Map<UiRuntime, java.lang.ref.WeakReference<Tooltip>> ACTIVE =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /// Content that retains its own layout and focus behavior.
    private final Widget target;
    /// Accessible description and label source.
    private final Supplier<String> text;
    /// Visibility shared with the lazy overlay.
    private final Signal<Boolean> open = Signal.of(false);
    /// Mounted hint content only while visible.
    private final Show overlay;
    /// Sets the preferred side.
    private TooltipPlacement placement = TooltipPlacement.AUTO;
    /// Supplies the optional keyboard hint.
    private @Nullable String shortcut;
    /// Delay in milliseconds for a cold hover.
    private long openDelay = 450;
    /// Grace period for pointer or focus exit.
    private long closeDelay = 120;
    /// Logical frame time at the pending transition.
    private long deadline;
    /// Whether the next frame must advance a delay.
    private boolean pending;
    /// Whether the pointer is inside the anchor.
    private boolean hovered;
    /// Whether focus-visible is active inside the anchor.
    private boolean focused;

    /// Couples the anchor to a lazy, non-interactive label.
    private Tooltip(Widget target, Supplier<String> text) {
        this.target = target;
        this.text = text;
        overlay = Show.when(open::get, () -> {
            if (!environment().containsLocal(TextWidget.FONTS) && environment().get(Environment.FONT_MANAGER) == null)
                return Box.create().size(text.get().length() * 8 + 20, 28);
            var row = Flex.create(FlexDirection.INLINE).gap(12);
            var label = TextWidget.bind(text);
            if (shortcut == null) row.children(label);
            else row.children(label, TextWidget.of(shortcut).style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Theme.from(environment()).palette().borderStrong())));
            return Box.create().child(row).style(s -> s.paddingInline(10).paddingBlock(6)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().textPrimary()))
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().canvas())
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().fieldRadius()))
                    .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationMd()));
        });
        children(target, overlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onFocusIn(e -> {
            focused = focusManager().isFocusVisible();
            if (focused) schedule(true, 0);
        });
        onFocusOut(e -> {
            focused = false;
            if (!hovered && isMounted()) schedule(false, closeDelay);
        });
    }

    /// Wraps an anchor with a hint.
    public static Tooltip of(Widget target, String text) { return of(target, () -> text); }
    /// Wraps an anchor with a hint.
    public static Tooltip of(Widget target, Supplier<String> text) { return new Tooltip(target, text); }
    /// Sets the preferred side.
    public Tooltip placement(TooltipPlacement value) { placement = Objects.requireNonNull(value); return this; }
    /// Supplies the optional keyboard hint.
    public Tooltip shortcut(@Nullable String value) { shortcut = value; return this; }
    /// Sets the cold hover delay in milliseconds.
    public Tooltip openDelayMillis(long value) { openDelay = delay(value); return this; }
    /// Sets the exit delay in milliseconds.
    public Tooltip closeDelayMillis(long value) { closeDelay = delay(value); return this; }
    /// Requires a nonnegative delay representable in nanoseconds.
    private static long delay(long value) {
        if (value < 0 || value > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return value;
    }
    /// Reports current visibility, excluding the opening delay.
    public boolean isOpen() { return open.peek(); }
    @Override public @Nullable String semanticName() { return isOpen() ? text.get() : null; }
    @Override public boolean isOverlay() { return isOpen(); }
    @Override public @Nullable SemanticRole semanticRole() { return isOpen() ? SemanticRole.TOOLTIP : null; }

    @Override protected void onMount() {
        runtime().addTicker(mountScope(), this);
        runtime().inputDispatcher().onTransientDismiss(mountScope(), () -> schedule(false, 0));
    }

    @Override protected void onUnmount() {
        pending = hovered = focused = false;
        if (isOpen() && !runtime().isClosed()) {
            runtime().scheduleAfterCommit(() -> {
                if (!isMounted()) open.set(false);
            });
        }
    }

    @Override public void onHoverWithin(boolean inside) {
        hovered = inside;
        if (!inside && focused) return;
        var reference = ACTIVE.get(runtime());
        @Nullable var previous = reference == null ? null : reference.get();
        if (inside && previous != null && previous != this && previous.isMounted() && !previous.focused) {
            previous.schedule(false, 0);
        }
        @Nullable Long last = CLOSED.get(runtime());
        long age = last == null ? Long.MAX_VALUE : runtime().frameTimeNanos() - last;
        schedule(inside, inside ? age >= 0 && age <= 300_000_000 ? 0 : openDelay : closeDelay);
    }

    /// Replaces the pending transition or settles it immediately.
    private void schedule(boolean show, long millis) {
        pending = false;
        if (show == isOpen()) return;
        if (millis == 0) {
            open.set(show);
            if (show) ACTIVE.put(runtime(), new java.lang.ref.WeakReference<>(this));
            else CLOSED.put(runtime(), runtime().frameTimeNanos());
        } else {
            deadline = runtime().frameTimeNanos() + millis * 1_000_000;
            pending = true;
            runtime().requestCommit(DirtyDomain.PAINT);
        }
    }

    @Override public boolean isActive() { return pending; }
    @Override public void tick(long now) {
        if (pending && now - deadline >= 0) {
            pending = false;
            var guard = mountGuard();
            boolean show = !isOpen();
            runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive() && show == (hovered || focused)) schedule(show, 0);
            });
        }
    }

    /// Delegates intrinsic sizing to the wrapped anchor widget.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(target);
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var anchor = cx.layout(target, limits, cx.parentUsesBaseline());
        cx.place(target, 0, 0);
        var snapshot = runtime().lastHitTestSnapshot();
        var entry = snapshot == null ? null : snapshot.entry(target, null);
        float left = entry == null ? 0 : entry.worldBounds().x();
        float top = entry == null ? 0 : entry.worldBounds().y();
        var viewport = snapshot == null ? new Size(anchor.width(), anchor.height()) : snapshot.viewportSize();
        var tip = cx.layout(overlay, BoxConstraints.loose(viewport), false);
        float w = tip.width(), h = tip.height();
        float x = (anchor.width() - w) / 2, y = (anchor.height() - h) / 2;
        if (placement == TooltipPlacement.LEFT || placement == TooltipPlacement.RIGHT) {
            boolean before = placement == TooltipPlacement.LEFT;
            if (before ? left < w + 6 : left + anchor.width() + w + 6 > viewport.width()) before = !before;
            x = before ? -w - 6 : anchor.width() + 6;
        } else {
            boolean above = placement != TooltipPlacement.BOTTOM;
            if (above ? top < h + 6 : top + anchor.height() + h + 6 > viewport.height()) above = !above;
            y = above ? -h - 6 : anchor.height() + 6;
        }
        cx.place(overlay, Math.clamp(left + x, 0f, Math.max(0f, viewport.width() - w)) - left,
                Math.clamp(top + y, 0f, Math.max(0f, viewport.height() - h)) - top);
        return anchor;
    }
}
