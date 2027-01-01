package org.glavo.oruto.theme.material3.component;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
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
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.AnchoredOverlayLayout;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 tooltip supporting Plain (`inverseSurface`, `4dp`) and Rich (`surfaceContainer`, Level 2, actions).
@NotNullByDefault
public final class M3TooltipWidget extends ContainerWidget implements HoverBoundary {
    /// Last dismissal timestamp per runtime for immediate adjacent tooltip handoff.
    private static final Map<UIRuntime, Long> CLOSED =
            Collections.synchronizedMap(new WeakHashMap<>());
    /// Active tooltip per runtime so hovering a new anchor dismisses the prior tooltip promptly.
    private static final Map<UIRuntime, WeakReference<M3TooltipWidget>> ACTIVE =
            Collections.synchronizedMap(new WeakHashMap<>());

    /// Visual tooltip style.
    @NotNullByDefault
    public enum Style {
        /// Compact single-line/short label in `inverseSurface`.
        PLAIN,
        /// Elevated `surfaceContainer` card with optional subhead, wrapped body, and 1–2 interactive actions.
        RICH
    }

    /// Anchor widget that preserves its own layout and focus behavior.
    private final Widget anchor;
    /// Visual style (`PLAIN` or `RICH`).
    private final Style style;
    /// Reactive body/label text supplier.
    private final Supplier<String> body;
    /// Optional subhead displayed in Rich tooltips.
    private @Nullable String subhead;
    /// Optional interactive actions displayed in Rich tooltips (up to 2).
    private @Unmodifiable List<M3TooltipAction> actions = List.of();
    /// Optional shortcut hint appended in Plain tooltips.
    private @Nullable String shortcut;
    /// Preferred anchor edge placement.
    private TooltipPlacement placement = TooltipPlacement.AUTO;
    /// Cold hover open delay in milliseconds.
    private long openDelayMillis = 450L;
    /// Hover/focus exit grace delay in milliseconds.
    private long closeDelayMillis = 150L;
    /// When true on a Rich tooltip, keeps the surface open until Escape, outside press, or action click.
    private boolean persistent;
    /// Reactive open state shared with the lazy overlay.
    private final Signal<Boolean> open = Signal.of(false);
    /// Lazily mounted overlay node.
    private final ShowWidget overlay;
    /// Active pending open/close alarm.
    private @Nullable DeadlineHandle pendingAlarm;
    /// Pointer is hovering the anchor.
    private boolean anchorHovered;
    /// Pointer is hovering the rich tooltip surface itself (hover bridge).
    private boolean surfaceHovered;
    /// Keyboard focus-visible is inside the anchor.
    private boolean anchorFocused;
    /// Keyboard focus is inside the rich tooltip actions.
    private boolean surfaceFocused;
    /// Suppresses immediate reopening when Escape restores keyboard focus to the anchor.
    private boolean suppressNextFocusOpen;

    /// Constructs a tooltip wrapping {@code anchor}.
    public M3TooltipWidget(Widget anchor, Style style, Supplier<String> body) {
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.style = Objects.requireNonNull(style, "style");
        this.body = Objects.requireNonNull(body, "body");
        this.overlay = ShowWidget.when(open::get, this::buildSurface);
        children(anchor, overlay);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        onFocusIn(e -> {
            if (isFocusInsideSurface()) {
                surfaceFocused = true;
                cancelAlarm();
            } else {
                anchorFocused = focusManager().isFocusVisible();
                if (suppressNextFocusOpen) {
                    suppressNextFocusOpen = false;
                } else if (anchorFocused) {
                    schedule(true, 0L);
                }
            }
        });
        onFocusOut(e -> {
            boolean wasInSurface = surfaceFocused;
            anchorFocused = false;
            surfaceFocused = false;
            if (!anchorHovered && !surfaceHovered && !persistent && isMounted()) {
                schedule(false, wasInSurface ? closeDelayMillis : closeDelayMillis);
            }
        });
        onKey(EventPhase.BUBBLING, this::handleEscape);
        onKey(EventPhase.AT_TARGET, this::handleEscape);
    }

    /// Dismisses an open tooltip on unhandled Escape and restores focus to the anchor without reopening.
    private void handleEscape(org.glavo.oruto.core.input.RoutedEventContext<org.glavo.oruto.core.input.KeyEvent> cx) {
        if (isOpen() && !cx.isDefaultPrevented()
                && cx.event().action() == KeyAction.DOWN
                && cx.event().physicalKey() == PhysicalKey.ESCAPE) {
            cx.preventDefault();
            cx.stopPropagation();
            boolean restore = surfaceFocused;
            dismissImmediately();
            if (restore && anchor.isMounted()) {
                suppressNextFocusOpen = true;
                try {
                    focusManager().requestFocus(new FocusTarget(anchor), FocusOrigin.KEYBOARD);
                } finally {
                    suppressNextFocusOpen = false;
                }
            }
        }
    }

    /// Creates a plain MD3 tooltip.
    public static M3TooltipWidget plain(Widget anchor, String text) {
        return plain(anchor, () -> text);
    }

    /// Creates a plain MD3 tooltip reading reactive text.
    public static M3TooltipWidget plain(Widget anchor, Supplier<String> text) {
        return new M3TooltipWidget(anchor, Style.PLAIN, text);
    }

    /// Creates a rich MD3 tooltip.
    public static M3TooltipWidget rich(Widget anchor, String body) {
        return rich(anchor, () -> body);
    }

    /// Creates a rich MD3 tooltip reading reactive body text.
    public static M3TooltipWidget rich(Widget anchor, Supplier<String> body) {
        return new M3TooltipWidget(anchor, Style.RICH, body);
    }

    /// Sets the optional subhead shown in Rich tooltips.
    public M3TooltipWidget subhead(@Nullable String value) {
        checkMutation();
        subhead = value;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets interactive actions shown in Rich tooltips (at most 2 recommended).
    public M3TooltipWidget actions(List<M3TooltipAction> values) {
        checkMutation();
        actions = List.copyOf(Objects.requireNonNull(values, "values"));
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets the optional keyboard shortcut hint shown in Plain tooltips.
    public M3TooltipWidget shortcut(@Nullable String value) {
        checkMutation();
        shortcut = value;
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets preferred anchor edge placement.
    public M3TooltipWidget placement(TooltipPlacement value) {
        checkMutation();
        placement = Objects.requireNonNull(value, "value");
        if (isOpen()) {
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets cold hover open delay in milliseconds.
    public M3TooltipWidget openDelayMillis(long value) {
        checkMutation();
        openDelayMillis = validateDelay(value);
        return this;
    }

    /// Sets exit close delay in milliseconds.
    public M3TooltipWidget closeDelayMillis(long value) {
        checkMutation();
        closeDelayMillis = validateDelay(value);
        return this;
    }

    /// Keeps a Rich tooltip open until Escape, outside press, or an action button closes it.
    public M3TooltipWidget persistent(boolean value) {
        checkMutation();
        persistent = value;
        return this;
    }

    /// Reports whether the tooltip overlay is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Returns the tooltip style (`PLAIN` or `RICH`).
    public Style tooltipStyle() {
        return style;
    }

    /// Programmatically opens the tooltip immediately.
    public void show() {
        checkMutation();
        schedule(true, 0L);
    }

    /// Programmatically dismisses the tooltip immediately.
    public void dismiss() {
        checkMutation();
        dismissImmediately();
    }

    /// Dismisses on outside press (including persistent rich tooltips).
    @Override
    public void onOutsidePress() {
        if (isOpen()) dismissImmediately();
    }

    @Override public @Nullable SemanticRole semanticRole() { return isOpen() ? SemanticRole.TOOLTIP : null; }
    @Override public @Nullable String semanticName() {
        if (!isOpen()) return null;
        return subhead != null && !subhead.isEmpty() ? subhead + ": " + body.get() : body.get();
    }
    @Override public boolean isOverlay() { return isOpen(); }
    @Override public int overlayPriority() { return 1; }

    /// Registers global transient dismissal on mount (plain hints dismiss on any pointer down;
    /// rich interactive tooltips dismiss via {@link #onOutsidePress()}, Escape, or hover/focus exit).
    @Override
    protected void onMount() {
        if (style == Style.PLAIN) {
            runtime().inputDispatcher().onTransientDismiss(mountScope(), () -> {
                if (isOpen()) dismissImmediately();
            });
        }
    }

    /// Cancels pending alarms and clears hover flags on unmount.
    @Override
    protected void onUnmount() {
        cancelAlarm();
        anchorHovered = false;
        surfaceHovered = false;
        anchorFocused = false;
        surfaceFocused = false;
        suppressNextFocusOpen = false;
        if (isOpen() && !runtime().isClosed()) {
            runtime().scheduleAfterCommit(() -> {
                if (!isMounted()) open.set(false);
            });
        }
    }

    /// Tracks pointer hover on the anchor; rich tooltips bridge hover onto the overlay surface.
    @Override
    public void onHoverWithin(boolean inside) {
        anchorHovered = inside;
        if (!inside && (surfaceHovered || anchorFocused || surfaceFocused || persistent)) return;
        if (inside) {
            var ref = ACTIVE.get(runtime());
            @Nullable var previous = ref == null ? null : ref.get();
            if (previous != null && previous != this && previous.isMounted()
                    && !previous.anchorFocused && !previous.surfaceFocused && !previous.persistent) {
                previous.dismissImmediately();
            }
            @Nullable Long last = CLOSED.get(runtime());
            long age = last == null ? Long.MAX_VALUE : runtime().deadlines().nowNanos() - last;
            schedule(true, age >= 0L && age <= 300_000_000L ? 0L : openDelayMillis);
        } else {
            schedule(false, style == Style.RICH ? Math.max(closeDelayMillis, 180L) : closeDelayMillis);
        }
    }

    /// Handles hover entering or leaving the rich tooltip surface itself.
    private void onSurfaceHover(boolean inside) {
        surfaceHovered = inside;
        if (inside) {
            cancelAlarm();
        } else if (!anchorHovered && !anchorFocused && !surfaceFocused && !persistent) {
            schedule(false, closeDelayMillis);
        }
    }

    /// Reports whether current keyboard focus resides within the open tooltip overlay.
    private boolean isFocusInsideSurface() {
        @Nullable var current = focusManager().currentFocus();
        if (current == null || overlay.children().isEmpty()) return false;
        @Nullable Widget node = current.widget();
        Widget root = overlay.children().getFirst();
        while (node != null) {
            if (node == root) return true;
            node = node.parent();
        }
        return false;
    }

    /// Cancels any scheduled alarm.
    private void cancelAlarm() {
        if (pendingAlarm != null) {
            pendingAlarm.cancel();
            pendingAlarm = null;
        }
    }

    /// Immediately closes the tooltip and records dismissal time.
    private void dismissImmediately() {
        cancelAlarm();
        surfaceHovered = false;
        surfaceFocused = false;
        if (!isOpen()) return;
        open.set(false);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        if (isMounted()) CLOSED.put(runtime(), runtime().deadlines().nowNanos());
    }

    /// Schedules an open or close transition via the runtime {@link DeadlineScheduler}.
    private void schedule(boolean show, long millis) {
        cancelAlarm();
        if (show == isOpen()) return;
        if (millis <= 0L) {
            open.set(show);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
            markDirty(DirtyDomain.SEMANTICS);
            if (show) ACTIVE.put(runtime(), new WeakReference<>(this));
            else CLOSED.put(runtime(), runtime().deadlines().nowNanos());
        } else {
            long due = DeadlineScheduler.deadlineAfter(
                    runtime().deadlines().nowNanos(), Duration.ofMillis(millis));
            var guard = mountGuard();
            pendingAlarm = runtime().deadlines().scheduleAt(mountScope(), due, () -> {
                pendingAlarm = null;
                boolean wantOpen = anchorHovered || surfaceHovered || anchorFocused || surfaceFocused;
                if (guard.isAlive() && (show ? wantOpen : (!wantOpen && !persistent))) {
                    schedule(show, 0L);
                }
            });
        }
    }

    /// Builds the Plain or Rich MD3 tooltip surface lazily when opened.
    private Widget buildSurface() {
        var transition = PresenceTransition.fade()
                .combinedWith(PresenceTransition.scale(0.94f))
                .withTransition(new TweenTransition(150_000_000L, Material3MotionScheme.EASING_DEFAULT_EFFECTS));
        if (style == Style.PLAIN) {
            var label = TextWidget.bind(body);
            M3Typography.apply(label, t -> t.bodySmall());
            label.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().inverseOnSurface()));
            Widget content;
            @Nullable String resolvedShortcut = effectiveShortcut();
            if (resolvedShortcut == null || resolvedShortcut.isEmpty()) {
                content = label;
            } else {
                var keyText = TextWidget.of(resolvedShortcut);
                M3Typography.apply(keyText, t -> t.bodySmall());
                keyText.style(s -> s.bind(StyleKey.FOREGROUND, () -> M3DrawingProxy.inverseMuted(environment())));
                content = FlexWidget.create(FlexDirection.INLINE)
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(label, keyText);
            }
            var plainBox = BoxWidget.create().child(content);
            plainBox.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            plainBox.style(s -> s.paddingInline(8f).paddingBlock(4f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().inverseSurface()))
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(Material3Tokens.from(environment()).shapes().extraSmall())));
            plainBox.transition(transition, transition);
            return plainBox;
        }
        var col = ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START);
        var children = new java.util.ArrayList<Widget>(3);
        if (subhead != null && !subhead.isEmpty()) {
            var heading = TextWidget.of(subhead);
            M3Typography.apply(heading, t -> t.titleSmall());
            heading.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            children.add(heading);
        }
        var bodyText = TextWidget.bind(body).maxLines(6);
        M3Typography.apply(bodyText, t -> t.bodyMedium());
        bodyText.style(s -> s.bind(StyleKey.FOREGROUND,
                () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
        children.add(bodyText);
        if (!actions.isEmpty()) {
            var row = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            int limit = Math.min(2, actions.size());
            var buttons = new Widget[limit];
            for (int i = 0; i < limit; i++) {
                var act = actions.get(i);
                var btn = ActionButtonWidget.of(act.label(), () -> {
                    act.onClick().run();
                    dismissImmediately();
                }).controlStyle(ControlStyle.QUIET).size(ControlSize.S);
                btn.style(s -> s.bind(StyleKey.FOREGROUND,
                        () -> Material3Tokens.from(environment()).colors().primary()));
                buttons[i] = btn;
            }
            row.children(buttons);
            children.add(BoxWidget.create().child(row).style(s -> s.paddingBlock(4f)));
        }
        col.children(children.toArray(Widget[]::new));
        var surface = new RichSurface(col, this::onSurfaceHover);
        surface.transition(transition, transition);
        return surface;
    }

    /// Resolves the explicit shortcut string or formats the anchor's first registered accelerator.
    private @Nullable String effectiveShortcut() {
        if (shortcut != null) return shortcut;
        var accels = anchor.accelerators();
        if (accels.isEmpty()) return null;
        var env = environment();
        return accels.getFirst().formatDisplay(
                env.get(Environment.PRIMARY_MODIFIER_MASK),
                env.get(Environment.USE_MAC_SHORTCUT_SYMBOLS));
    }

    /// Validates a nonnegative delay representable in nanoseconds.
    private static long validateDelay(long value) {
        if (value < 0L || value > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("Invalid tooltip delay: " + value);
        }
        return value;
    }

    /// Delegates intrinsic sizing directly to the wrapped anchor widget.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return cx.intrinsic(anchor);
    }

    /// Measures the anchor and positions the active tooltip overlay with edge flipping and clamping.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var anchorMetrics = cx.layout(anchor, limits, cx.parentUsesBaseline());
        cx.place(anchor, 0f, 0f);
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(
                this, runtime().lastHitTestSnapshot(), anchorMetrics.width(), anchorMetrics.height());
        var clip = ac.clip();
        float maxW = Math.min(style == Style.PLAIN ? 200f : 312f, Math.max(48f, clip.width()));
        var tipMetrics = cx.layout(overlay, BoxConstraints.loose(new Size(maxW, Math.max(24f, clip.height()))), false);
        boolean rtl = !cx.writingMode().isVertical()
                && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float gap = style == Style.PLAIN ? 4f : 8f;
        var pos = AnchoredOverlayLayout.placeRelative(
                ac.anchor(), clip, tipMetrics.width(), tipMetrics.height(),
                AnchoredOverlayLayout.fromTooltip(placement),
                cx.writingMode(), rtl, gap, 4f);
        cx.place(overlay, pos.x(), pos.y());
        return anchorMetrics;
    }

    /// Helper computing muted text color over `inverseSurface` without exposing package-private `M3Drawing`.
    @NotNullByDefault
    private static final class M3DrawingProxy {
        /// Static helper only.
        private M3DrawingProxy() {}

        /// Returns `inverseOnSurface` softened to 72% opacity for shortcut hints.
        static org.glavo.oruto.base.color.Color inverseMuted(Environment env) {
            var base = Material3Tokens.from(env).colors().inverseOnSurface();
            return org.glavo.oruto.theme.ThemeContrast.withAlpha(base, 0.72f);
        }
    }

    /// Elevated hover-bridged container for MD3 Rich tooltips (`surfaceContainer`, Level 2, `12dp` radius).
    @NotNullByDefault
    private static final class RichSurface extends ContainerWidget implements UnderlayPainter, HoverBoundary {
        /// Hover bridge callback back to the owning tooltip.
        private final java.util.function.Consumer<Boolean> onHover;

        /// Wraps the rich tooltip column content.
        RichSurface(Widget content, java.util.function.Consumer<Boolean> onHover) {
            this.onHover = onHover;
            children(content);
            hitTestPolicy(HitTestPolicy.OPAQUE);
        }

        @Override
        public void onHoverWithin(boolean inside) {
            onHover.accept(inside);
        }

        @Override
        public void paintUnderlay(Canvas canvas, Rect bounds) {
            if (bounds.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var shape = RoundedRect.of(bounds, CornerRadii.all(tokens.shapes().medium()));
            Material3Elevation.drawElevation(canvas, shape, tokens.colors(), Material3Elevation.LEVEL_2, 1f);
            canvas.fillRoundedRect(shape, Brush.solid(tokens.colors().surfaceContainer()));
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float px = 16f;
            float py = 12f;
            var m = cx.layout(children().getFirst(), limits.deflate(px * 2f, py * 2f), false);
            cx.place(children().getFirst(), px, py);
            var size = limits.constrain(new Size(m.width() + px * 2f, m.height() + py * 2f));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }
}
