package org.glavo.oruto.widgets;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Non-activating plain or rich hover/focus hint supporting optional subhead, interactive actions,
/// hover-bridge persistence, persistent mode, Escape dismissal, and shared {@link TooltipRegistry} handoff.
@NotNullByDefault
public final class TooltipWidget extends ContainerWidget implements HoverBoundary {
    /// Optional custom surface factory allowing themed presets to render native tooltip chrome
    /// while reusing all timer, hover-bridge, focus, Escape, and registry handoff logic.
    @FunctionalInterface
    @NotNullByDefault
    public interface SurfaceFactory {
        /// Builds the tooltip overlay widget; invoke {@code onSurfaceHover} for hover-bridge tracking
        /// and {@code dismiss} when an interactive action closes the tooltip.
        Widget build(TooltipWidget owner, Consumer<Boolean> onSurfaceHover, Runnable dismiss);
    }

    /// Content that retains its own layout and focus behavior.
    private final Widget target;
    /// Accessible description and body/label text source.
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
    /// Optional subhead elevating the tooltip into rich presentation mode.
    private @Nullable String subhead;
    /// Optional interactive actions displayed inside a rich tooltip (up to 2).
    private @Unmodifiable List<TooltipAction> actions = List.of();
    /// Whether this tooltip uses rich presentation (explicitly requested or implied by subhead/actions).
    private boolean rich;
    /// Keeps a rich tooltip open until explicitly dismissed via action, Escape, or {@link #dismiss()}.
    private boolean persistent;
    /// Optional custom surface factory provided by theme presets (e.g. {@code M3Tooltip}).
    private @Nullable SurfaceFactory surfaceFactory;
    /// Delay in milliseconds for a cold hover.
    private long openDelay = 450;
    /// Grace period for pointer or focus exit.
    private long closeDelay = 120;
    /// Active one-shot transition alarm, or null when no delay is pending.
    private @Nullable DeadlineHandle pendingAlarm;
    /// Whether the pointer is inside the anchor.
    private boolean hovered;
    /// Whether the pointer is inside an interactive rich tooltip surface (hover bridge).
    private boolean surfaceHovered;
    /// Whether focus-visible is active inside the anchor.
    private boolean focused;
    /// Whether focus is currently inside an interactive rich tooltip surface.
    private boolean surfaceFocused;
    /// Keyboard focus keeps this hint visible during pointer movement.
    private final TooltipRegistry.Handle hint = new TooltipRegistry.Handle(
            () -> focused || surfaceFocused || persistent,
            () -> schedule(false, 0));

    /// Couples the anchor to a lazy plain or rich tooltip overlay.
    private TooltipWidget(Widget target, Supplier<String> text) {
        this.target = target;
        this.text = text;
        overlay = ShowWidget.when(open::get, this::buildOverlaySurface);
        children(target, overlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onFocusIn(e -> {
            if (e.target().widget() == target || isDescendantOf(e.target().widget(), target)) {
                focused = focusManager().isFocusVisible();
                if (focused) schedule(true, 0);
            } else {
                surfaceFocused = true;
                cancelAlarm();
            }
        });
        onFocusOut(e -> {
            if (e.target().widget() == target || isDescendantOf(e.target().widget(), target)) {
                focused = false;
            } else {
                surfaceFocused = false;
            }
            if (!wantOpen() && !persistent && isMounted()) {
                schedule(false, closeDelay);
            }
        });
        onKey(EventPhase.BUBBLING, cx -> {
            if (isOpen() && !cx.isDefaultPrevented()
                    && cx.event().action() == KeyAction.DOWN
                    && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                cx.preventDefault();
                cx.stopPropagation();
                dismiss();
            }
        });
    }

    private static boolean isDescendantOf(Widget node, Widget ancestor) {
        for (@Nullable Widget w = node; w != null; w = w.parent()) {
            if (w == ancestor) return true;
        }
        return false;
    }

    /// Wraps an anchor with a hint.
    public static TooltipWidget of(Widget target, String text) { return of(target, () -> text); }

    /// Wraps an anchor with a hint.
    public static TooltipWidget of(Widget target, Supplier<String> text) { return new TooltipWidget(target, text); }

    /// Wraps an anchor with a rich tooltip supporting subhead, interactive actions, and hover bridge.
    public static TooltipWidget rich(Widget target, String body) {
        return of(target, body).rich(true);
    }

    /// Wraps an anchor with a rich tooltip bound to a reactive body supplier.
    public static TooltipWidget rich(Widget target, Supplier<String> body) {
        return of(target, body).rich(true);
    }

    /// Returns the wrapped anchor widget.
    public Widget target() { return target; }

    /// Returns the tooltip body/label text supplier.
    public Supplier<String> textSupplier() { return text; }

    /// Returns the optional rich tooltip subhead.
    public @Nullable String subhead() { return subhead; }

    /// Returns the configured interactive actions.
    public @Unmodifiable List<TooltipAction> actions() { return actions; }

    /// Returns whether rich mode is enabled.
    public boolean isRich() { return rich || (subhead != null && !subhead.isEmpty()) || !actions.isEmpty(); }

    /// Enables or disables rich tooltip presentation.
    public TooltipWidget rich(boolean value) {
        checkMutation();
        rich = value;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets an optional subhead elevating this tooltip to rich mode.
    public TooltipWidget subhead(@Nullable String value) {
        checkMutation();
        subhead = value;
        if (value != null && !value.isEmpty()) rich = true;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Configures interactive action buttons rendered inside a rich tooltip (capped at 2).
    public TooltipWidget actions(List<TooltipAction> values) {
        checkMutation();
        actions = List.copyOf(Objects.requireNonNull(values, "values"));
        if (!actions.isEmpty()) rich = true;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Keeps a rich tooltip visible until explicitly dismissed via action, Escape, or {@link #dismiss()}.
    public TooltipWidget persistent(boolean value) {
        checkMutation();
        persistent = value;
        return this;
    }

    /// Installs a custom surface factory used by themed presets while preserving shared tooltip behavior.
    public TooltipWidget surfaceFactory(@Nullable SurfaceFactory factory) {
        checkMutation();
        surfaceFactory = factory;
        return this;
    }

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
        var env = environment();
        return accels.getFirst().formatDisplay(
                env.get(Environment.PRIMARY_MODIFIER_MASK),
                env.get(Environment.USE_MAC_SHORTCUT_SYMBOLS));
    }

    /// Sets the cold hover delay in milliseconds.
    public TooltipWidget openDelayMillis(long value) { checkMutation(); openDelay = delay(value); return this; }

    /// Sets the exit delay in milliseconds.
    public TooltipWidget closeDelayMillis(long value) { checkMutation(); closeDelay = delay(value); return this; }

    /// Programmatically opens the tooltip immediately.
    public void show() {
        checkMutation();
        schedule(true, 0L);
    }

    /// Programmatically dismisses the tooltip immediately.
    public void dismiss() {
        checkMutation();
        hovered = false;
        surfaceHovered = false;
        focused = false;
        surfaceFocused = false;
        schedule(false, 0L);
    }

    /// Requires a nonnegative delay representable in nanoseconds.
    private static long delay(long value) {
        if (value < 0 || value > Long.MAX_VALUE / 1_000_000) throw new IllegalArgumentException("Invalid delay");
        return value;
    }

    /// Reports current visibility, excluding the opening delay.
    public boolean isOpen() { return open.peek(); }

    private boolean wantOpen() { return hovered || surfaceHovered || focused || surfaceFocused; }

    @Override public @Nullable String semanticName() {
        if (!isOpen()) return null;
        return subhead != null && !subhead.isEmpty() ? subhead + ": " + text.get() : text.get();
    }
    @Override public boolean isOverlay() { return isOpen(); }
    @Override public int overlayPriority() { return 1; }
    @Override public @Nullable SemanticRole semanticRole() { return isOpen() ? SemanticRole.TOOLTIP : null; }

    @Override protected void onMount() {
    super.onMount();
        runtime().inputDispatcher().subscribeTransientDismiss(mountScope(), () -> {
            if (!isRich() && !persistent) dismiss();
        });
    }

    @Override protected void onUnmount() {
        cancelAlarm();
        hovered = surfaceHovered = focused = surfaceFocused = false;
        if (isOpen() && !runtime().isClosed()) {
            TooltipRegistry.dismissed(runtime(), hint);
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
        if (!inside && (surfaceHovered || focused || surfaceFocused || persistent)) return;
        schedule(inside, inside ? TooltipRegistry.hoverDelayMillis(runtime(), hint, openDelay) : closeDelay);
    }

    private void onSurfaceHover(boolean inside) {
        surfaceHovered = inside;
        if (inside) {
            cancelAlarm();
        } else if (!hovered && !focused && !surfaceFocused && !persistent) {
            schedule(false, closeDelay);
        }
    }

    /// Replaces the pending transition or settles it immediately.
    private void schedule(boolean show, long millis) {
        cancelAlarm();
        if (show == isOpen()) return;
        if (millis <= 0) {
            if (show && !TooltipRegistry.activate(runtime(), hint)) return;
            open.set(show);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
            if (!show) TooltipRegistry.dismissed(runtime(), hint);
        } else {
            long due = DeadlineScheduler.deadlineAfter(
                    runtime().deadlines().nowNanos(), Duration.ofMillis(millis));
            var guard = mountGuard();
            pendingAlarm = runtime().deadlines().scheduleAt(mountScope(), due, () -> {
                pendingAlarm = null;
                boolean wanted = wantOpen();
                if (guard.isAlive() && (show ? wanted : (!wanted && !persistent))) schedule(show, 0);
            });
        }
    }

    private Widget buildOverlaySurface() {
        if (surfaceFactory != null) {
            return surfaceFactory.build(this, this::onSurfaceHover, this::dismiss);
        }
        if (!environment().containsLocal(TextWidget.FONTS) && environment().get(Environment.FONT_MANAGER) == null) {
            return BoxWidget.create().size(text.get().length() * 8 + 20, isRich() ? 48 : 28);
        }
        if (!isRich()) {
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
        }
        var col = ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START);
        var parts = new ArrayList<Widget>(3);
        if (subhead != null && !subhead.isEmpty()) {
            var heading = TextWidget.of(subhead).style(s -> s.fontWeight(600f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textPrimary()));
            parts.add(heading);
        }
        var bodyText = TextWidget.bind(text).maxLines(6)
                .style(s -> s.bind(StyleKey.FOREGROUND, () -> Theme.from(environment()).palette().textSecondary()));
        parts.add(bodyText);
        if (!actions.isEmpty()) {
            var row = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            int limit = Math.min(2, actions.size());
            var buttons = new Widget[limit];
            for (int i = 0; i < limit; i++) {
                var act = actions.get(i);
                buttons[i] = ActionButtonWidget.of(act.label(), () -> {
                    act.onClick().run();
                    dismiss();
                }).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
            }
            row.children(buttons);
            parts.add(BoxWidget.create().child(row).style(s -> s.paddingBlock(4f)));
        }
        col.children(parts.toArray(Widget[]::new));
        return new RichBridge(col, this::onSurfaceHover);
    }

    /// Hover-bridged interactive surface wrapper for rich tooltips.
    @NotNullByDefault
    private static final class RichBridge extends ContainerWidget implements HoverBoundary {
        private final Consumer<Boolean> onHover;

        RichBridge(Widget content, Consumer<Boolean> onHover) {
            this.onHover = onHover;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
            style(s -> s.paddingInline(16f).paddingBlock(12f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surfaceElevated()))
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Theme.from(environment()).metrics().radiusMd()))
                    .bind(StyleKey.SHADOW, () -> Theme.from(environment()).metrics().elevationMd()));
        }

        @Override public void onHoverWithin(boolean inside) {
            onHover.accept(inside);
        }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var m = cx.layout(children().getFirst(), limits, false);
            cx.place(children().getFirst(), 0f, 0f);
            return m;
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
        var maxExtent = new BoxConstraints(0, Math.min(isRich() ? 320 : 280, Math.max(0, clip.width())),
                0, Math.max(0, clip.height()));
        var hintMetrics = cx.layout(overlay, maxExtent, false);
        boolean rtl = !cx.writingMode().isVertical()
                && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var pos = AnchoredOverlayLayout.placeRelative(
                ac.anchor(), clip, hintMetrics.width(), hintMetrics.height(),
                AnchoredOverlayLayout.fromTooltip(placement),
                cx.writingMode(), rtl, isRich() ? 8 : 6, 4);
        cx.place(overlay, pos.x(), pos.y());
        return anchor;
    }
}
