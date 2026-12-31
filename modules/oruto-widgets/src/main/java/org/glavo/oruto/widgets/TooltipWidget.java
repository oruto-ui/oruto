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
import org.glavo.oruto.theme.*;
import java.util.Objects;
import java.util.function.*;

/// Non-activating hover and focus hint. Delays use the owning runtime clock.
@NotNullByDefault
public final class TooltipWidget extends ContainerWidget implements HoverBoundary {
    /// Last dismissal time per runtime, without extending the window lifetime.
    private static final java.util.Map<UIRuntime, Long> CLOSED =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /// Current hint for direct pointer handoff between adjacent anchors.
    private static final java.util.Map<UIRuntime, java.lang.ref.WeakReference<TooltipWidget>> ACTIVE =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /// Content that retains its own layout and focus behavior.
    private final Widget target;
    /// Accessible description and label source.
    private final Supplier<String> text;
    /// Visibility shared with the lazy overlay.
    private final Signal<Boolean> open = Signal.of(false);
    /// Mounted hint content only while visible.
    private final ShowWidget overlay;
    /// Sets the preferred side.
    private TooltipPlacement placement = TooltipPlacement.AUTO;
    /// Supplies the optional keyboard hint.
    private @Nullable String shortcut;
    /// Automatically appends the anchor widget's first registered accelerator when no explicit shortcut is set.
    private boolean showAccelerator = true;
    /// Delay in milliseconds for a cold hover.
    private long openDelay = 450;
    /// Grace period for pointer or focus exit.
    private long closeDelay = 120;
    /// Active one-shot transition alarm, or null when no delay is pending.
    private @Nullable DeadlineHandle pendingAlarm;
    /// Whether the pointer is inside the anchor.
    private boolean hovered;
    /// Whether focus-visible is active inside the anchor.
    private boolean focused;

    /// Couples the anchor to a lazy, non-interactive label.
    private TooltipWidget(Widget target, Supplier<String> text) {
        this.target = target;
        this.text = text;
        overlay = ShowWidget.when(open::get, () -> {
            if (!environment().containsLocal(TextWidget.FONTS) && environment().get(Environment.FONT_MANAGER) == null)
                return BoxWidget.create().size(text.get().length() * 8 + 20, 28);
            var row = FlexWidget.create(FlexDirection.INLINE).gap(12);
            var label = TextWidget.bind(text);
            @Nullable String resolvedShortcut = effectiveShortcut();
            if (resolvedShortcut == null) row.children(label);
            else row.children(label, TextWidget.of(resolvedShortcut).style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Theme.from(environment()).palette().borderStrong())));
            return BoxWidget.create().child(row).style(s -> s.paddingInline(10).paddingBlock(6)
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
    public static TooltipWidget of(Widget target, String text) { return of(target, () -> text); }
    /// Wraps an anchor with a hint.
    public static TooltipWidget of(Widget target, Supplier<String> text) { return new TooltipWidget(target, text); }
    /// Sets the preferred side.
    public TooltipWidget placement(TooltipPlacement value) {
        checkMutation();
        placement = Objects.requireNonNull(value);
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }
    /// Supplies the optional keyboard hint.
    public TooltipWidget shortcut(@Nullable String value) {
        checkMutation();
        shortcut = value;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }
    /// Controls whether the anchor's registered {@link KeyboardAccelerator} is appended automatically.
    public TooltipWidget showAccelerator(boolean enabled) {
        checkMutation();
        showAccelerator = enabled;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }
    /// Resolves the explicit shortcut string or formats the anchor's first accelerator for the active platform.
    public @Nullable String effectiveShortcut() {
        if (shortcut != null) return shortcut;
        if (!showAccelerator) return null;
        var accels = target.accelerators();
        if (accels.isEmpty()) return null;
        var etiquette = environment().get(PlatformEtiquette.KEY);
        return accels.getFirst().formatDisplay(
                etiquette.primaryModifierMask(),
                etiquette.primaryModifierMask() == KeyEvent.META);
    }
    /// Sets the cold hover delay in milliseconds.
    public TooltipWidget openDelayMillis(long value) { checkMutation(); openDelay = delay(value); return this; }
    /// Sets the exit delay in milliseconds.
    public TooltipWidget closeDelayMillis(long value) { checkMutation(); closeDelay = delay(value); return this; }
    /// Requires a nonnegative delay representable in nanoseconds.
    private static long delay(long value) {
        if (value < 0 || value > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return value;
    }
    /// Reports current visibility, excluding the opening delay.
    public boolean isOpen() { return open.peek(); }
    @Override public @Nullable String semanticName() { return isOpen() ? text.get() : null; }
    @Override public boolean isOverlay() { return isOpen(); }
    @Override public int overlayPriority() { return 1; }
    @Override public @Nullable SemanticRole semanticRole() { return isOpen() ? SemanticRole.TOOLTIP : null; }

    @Override protected void onMount() {
        runtime().inputDispatcher().onTransientDismiss(mountScope(), () -> schedule(false, 0));
    }

    @Override protected void onUnmount() {
        cancelAlarm();
        hovered = focused = false;
        if (isOpen() && !runtime().isClosed()) {
            runtime().scheduleAfterCommit(() -> {
                if (!isMounted()) open.set(false);
            });
        }
    }

    /// Cancels any pending open or close deadline.
    private void cancelAlarm() {
        if (pendingAlarm != null) {
            pendingAlarm.cancel();
            pendingAlarm = null;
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
        long age = last == null ? Long.MAX_VALUE : runtime().deadlines().nowNanos() - last;
        schedule(inside, inside ? age >= 0 && age <= 300_000_000 ? 0 : openDelay : closeDelay);
    }

    /// Replaces the pending transition or settles it immediately.
    private void schedule(boolean show, long millis) {
        cancelAlarm();
        if (show == isOpen()) return;
        if (millis <= 0) {
            open.set(show);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
            if (show) ACTIVE.put(runtime(), new java.lang.ref.WeakReference<>(this));
            else CLOSED.put(runtime(), runtime().deadlines().nowNanos());
        } else {
            long due = DeadlineScheduler.deadlineAfter(
                    runtime().deadlines().nowNanos(), java.time.Duration.ofMillis(millis));
            var guard = mountGuard();
            pendingAlarm = runtime().deadlines().scheduleAt(mountScope(), due, () -> {
                pendingAlarm = null;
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
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(
                this, runtime().lastHitTestSnapshot(), anchor.width(), anchor.height());
        var clip = ac.clip();
        var tip = cx.layout(overlay, BoxConstraints.loose(new Size(clip.width(), clip.height())), false);
        boolean rtl = !cx.writingMode().isVertical()
                && environment().get(Environment.TEXT_DIRECTION) == org.glavo.oruto.text.TextDirection.RTL;
        var pos = AnchoredOverlayLayout.placeRelative(
                ac.anchor(), clip, tip.width(), tip.height(),
                AnchoredOverlayLayout.fromTooltip(placement),
                cx.writingMode(), rtl, 6f, 0f);
        cx.place(overlay, pos.x(), pos.y());
        return anchor;
    }
}
