package org.glavo.oruto.core.spec;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.adorner.AdornerGeometry;
import org.glavo.oruto.core.adorner.AdornerVisibility;
import org.glavo.oruto.core.adorner.PaintAdorner;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.DirectionalDragGestureRecognizer;
import org.glavo.oruto.core.input.DragDeltaEvent;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.LongPressEvent;
import org.glavo.oruto.core.input.LongPressGestureRecognizer;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.interaction.DragInteraction;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.core.interaction.InteractionSource;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scroll.AnchoredDragState;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Standard reusable zero-wrapper {@link WidgetDirective} implementations.
@NotNullByDefault
public final class WidgetDirectives {
    /// Utility holder.
    private WidgetDirectives() {}

    /// Requests focus after commit on initial activation using {@link FocusOrigin#PROGRAMMATIC}.
    public static WidgetDirective autoFocus() {
        return autoFocus(FocusOrigin.PROGRAMMATIC, false);
    }

    /// Requests focus after commit using {@code origin}, optionally re-focusing on reactivation.
    public static WidgetDirective autoFocus(FocusOrigin origin, boolean onReactivate) {
        Objects.requireNonNull(origin, "origin");
        return widget -> {
            boolean[] focusedOnce = new boolean[1];
            widget.whenActive(_ -> {
                if (!onReactivate && focusedOnce[0]) return;
                focusedOnce[0] = true;
                requestFocusAfterCommit(widget, origin);
            });
        };
    }

    /// Requests focus after commit whenever {@code enabled} is {@code true} while active.
    public static WidgetDirective autoFocus(ReadableBooleanSignal enabled, FocusOrigin origin) {
        Objects.requireNonNull(enabled, "enabled");
        Objects.requireNonNull(origin, "origin");
        return widget -> widget.whenActive(activeScope ->
                activeScope.watch(enabled::get, (_, isEnabled) -> {
                    if (isEnabled) requestFocusAfterCommit(widget, origin);
                }, WatchOptions.IMMEDIATE));
    }

    /// Schedules a guarded post-commit focus request for {@code widget}.
    private static void requestFocusAfterCommit(Widget widget, FocusOrigin origin) {
        var guard = widget.mountGuard();
        widget.runtime().scheduleAfterCommit(() -> {
            if (guard.isAlive() && widget.isSubtreeActive()) {
                widget.runtime().focusManager().requestFocus(new FocusTarget(widget), origin);
            }
        });
    }

    /// Invokes {@code action} on unblocked pointer presses outside the widget subtree while active.
    public static WidgetDirective clickOutside(Runnable action) {
        Objects.requireNonNull(action, "action");
        return clickOutside(_ -> action.run());
    }

    /// Invokes {@code listener} on unblocked pointer presses outside the widget subtree while active.
    public static WidgetDirective clickOutside(Consumer<PointerEvent> listener) {
        Objects.requireNonNull(listener, "listener");
        return widget -> widget.whenActive(activeScope ->
                widget.runtime().onOutsidePointerPress(activeScope, widget, listener));
    }

    /// Invokes {@code action} on unblocked outside pointer presses only while {@code enabled} is {@code true}.
    public static WidgetDirective clickOutside(ReadableBooleanSignal enabled, Runnable action) {
        Objects.requireNonNull(enabled, "enabled");
        Objects.requireNonNull(action, "action");
        return widget -> widget.whenActive(activeScope ->
                widget.runtime().onOutsidePointerPress(activeScope, widget, _ -> {
                    if (enabled.peek()) action.run();
                }));
    }

    /// Attaches a {@link LongPressGestureRecognizer} inheriting platform delay from {@code Environment.INTERACTION_HINTS}.
    public static WidgetDirective longPress(Consumer<LongPressEvent> onLongPress) {
        Objects.requireNonNull(onLongPress, "onLongPress");
        return widget -> widget.addGestureRecognizer(
                LongPressGestureRecognizer.builder().onLongPressStart(onLongPress).build());
    }

    /// Attaches a {@link LongPressGestureRecognizer} using an explicit positive hold {@code duration}.
    public static WidgetDirective longPress(Duration duration, Consumer<LongPressEvent> onLongPress) {
        Objects.requireNonNull(duration, "duration");
        Objects.requireNonNull(onLongPress, "onLongPress");
        return widget -> widget.addGestureRecognizer(
                LongPressGestureRecognizer.builder().duration(duration).onLongPressStart(onLongPress).build());
    }

    /// Attaches a {@link LongPressGestureRecognizer} invoking {@code action} with platform default delay.
    public static WidgetDirective longPress(Runnable action) {
        Objects.requireNonNull(action, "action");
        return longPress(_ -> action.run());
    }

    /// Observes laid-out size changes additively via {@link Widget#effectiveViewportSignal()}.
    public static WidgetDirective observeSize(Consumer<Size> onSizeChanged) {
        Objects.requireNonNull(onSizeChanged, "onSizeChanged");
        return widget -> {
            var signal = widget.effectiveViewportSignal();
            widget.whenActive(activeScope -> {
                @Nullable Size[] last = new Size[1];
                activeScope.watch(() -> {
                    Rect lb = signal.get().localBounds();
                    return new Size(lb.width(), lb.height());
                }, (_, next) -> {
                    if (last[0] != null && sizeApproxEquals(last[0], next)) return;
                    last[0] = next;
                    onSizeChanged.accept(next);
                }, WatchOptions.IMMEDIATE);
            });
        };
    }

    /// Observes effective-viewport changes additively via {@link Widget#effectiveViewportSignal()}.
    public static WidgetDirective observeViewport(Consumer<EffectiveViewport> onViewportChanged) {
        Objects.requireNonNull(onViewportChanged, "onViewportChanged");
        return widget -> {
            var signal = widget.effectiveViewportSignal();
            widget.whenActive(activeScope -> {
                @Nullable EffectiveViewport[] last = new EffectiveViewport[1];
                activeScope.watch(signal, (_, next) -> {
                    if (last[0] != null && last[0].approximatelyEquals(next)) return;
                    last[0] = next;
                    onViewportChanged.accept(next);
                }, WatchOptions.IMMEDIATE);
            });
        };
    }

    /// Attaches a zero-wrapper clickable interaction with pointer, keyboard, gamepad, and semantic support.
    public static WidgetDirective clickable(Runnable onClick) {
        return clickable(null, null, null, null, onClick);
    }

    /// Attaches a clickable interaction emitting paired events into {@code source}.
    public static WidgetDirective clickable(MutableInteractionSource source, Runnable onClick) {
        return clickable(Objects.requireNonNull(source, "source"), null, null, null, onClick);
    }

    /// Attaches a zero-wrapper clickable interaction with optional enablement, semantic role, and click label.
    public static WidgetDirective clickable(
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            @Nullable String clickLabel,
            Runnable onClick
    ) {
        return clickable(null, enabled, role, clickLabel, onClick);
    }

    /// Attaches a zero-wrapper clickable interaction with optional {@link MutableInteractionSource},
    /// enablement, semantic role, and click label.
    public static WidgetDirective clickable(
            @Nullable MutableInteractionSource source,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            @Nullable String clickLabel,
            Runnable onClick
    ) {
        return InteractiveDirectiveSupport.attachInteractive(
                source, enabled, role, clickLabel, onClick, null, null, null, null);
    }

    /// Attaches combined click, optional long-click, and optional double-click interactions without wrappers.
    public static WidgetDirective combinedClickable(
            Runnable onClick,
            @Nullable Runnable onLongClick,
            @Nullable Runnable onDoubleClick
    ) {
        return combinedClickable(null, onClick, onLongClick, onDoubleClick);
    }

    /// Attaches combined click, optional long-click, and optional double-click interactions emitting into {@code source}.
    public static WidgetDirective combinedClickable(
            @Nullable MutableInteractionSource source,
            Runnable onClick,
            @Nullable Runnable onLongClick,
            @Nullable Runnable onDoubleClick
    ) {
        return InteractiveDirectiveSupport.attachInteractive(
                source, null, null, null, onClick, onLongClick, onDoubleClick, null, null);
    }

    /// Attaches a boolean toggle interaction defaulting to {@link SemanticRole#CHECKBOX}.
    public static WidgetDirective toggleable(ReadableBooleanSignal checked, Consumer<Boolean> onCheckedChange) {
        return toggleable(null, checked, null, null, onCheckedChange);
    }

    /// Attaches a boolean toggle interaction emitting paired events into {@code source}.
    public static WidgetDirective toggleable(
            MutableInteractionSource source,
            ReadableBooleanSignal checked,
            Consumer<Boolean> onCheckedChange
    ) {
        return toggleable(Objects.requireNonNull(source, "source"), checked, null, null, onCheckedChange);
    }

    /// Attaches a boolean toggle interaction with optional enablement and role override.
    public static WidgetDirective toggleable(
            ReadableBooleanSignal checked,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            Consumer<Boolean> onCheckedChange
    ) {
        return toggleable(null, checked, enabled, role, onCheckedChange);
    }

    /// Attaches a boolean toggle interaction with optional {@link MutableInteractionSource},
    /// enablement, and role override.
    public static WidgetDirective toggleable(
            @Nullable MutableInteractionSource source,
            ReadableBooleanSignal checked,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            Consumer<Boolean> onCheckedChange
    ) {
        return InteractiveDirectiveSupport.toggleable(source, checked, enabled, role, onCheckedChange);
    }

    /// Attaches a tri-state toggle interaction publishing {@code CHECKED} and {@code MIXED} semantic flags.
    public static WidgetDirective triStateToggleable(ReadableSignal<ToggleState> state, Runnable onToggle) {
        return InteractiveDirectiveSupport.attachInteractive(
                null, null, SemanticRole.CHECKBOX, null, onToggle, null, null,
                Objects.requireNonNull(state, "state"), null);
    }

    /// Attaches a selectable interaction publishing {@code SemanticFlag.SELECTED}.
    public static WidgetDirective selectable(ReadableBooleanSignal selected, Runnable onSelect) {
        return selectable(null, selected, null, null, onSelect);
    }

    /// Attaches a selectable interaction emitting paired events into {@code source}.
    public static WidgetDirective selectable(
            MutableInteractionSource source,
            ReadableBooleanSignal selected,
            Runnable onSelect
    ) {
        return selectable(Objects.requireNonNull(source, "source"), selected, null, null, onSelect);
    }

    /// Attaches a selectable interaction with optional enablement and semantic role override.
    public static WidgetDirective selectable(
            ReadableBooleanSignal selected,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            Runnable onSelect
    ) {
        return selectable(null, selected, enabled, role, onSelect);
    }

    /// Attaches a selectable interaction with optional {@link MutableInteractionSource},
    /// enablement, and role override.
    public static WidgetDirective selectable(
            @Nullable MutableInteractionSource source,
            ReadableBooleanSignal selected,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            Runnable onSelect
    ) {
        return InteractiveDirectiveSupport.attachInteractive(
                source, enabled, role, null, onSelect, null, null, null,
                Objects.requireNonNull(selected, "selected"));
    }

    /// Attaches a dynamic {@link Environment#INDICATION} visual feedback overlay driven by {@code source}.
    public static WidgetDirective indication(InteractionSource source) {
        return indication(source, null, null, null);
    }

    /// Attaches visual feedback driven by {@code source}, resolving {@link Environment#INDICATION} when
    /// {@code indication} is {@code null}.
    public static WidgetDirective indication(InteractionSource source, @Nullable Indication indication) {
        return indication(source, indication, null, null);
    }

    /// Attaches visual feedback driven by {@code source} with optional explicit {@link Indication},
    /// ink color supplier, and corner radii supplier.
    public static WidgetDirective indication(
            InteractionSource source,
            @Nullable Indication explicitIndication,
            @Nullable Supplier<Color> inkSupplier,
            @Nullable Supplier<CornerRadii> radiiSupplier
    ) {
        Objects.requireNonNull(source, "source");
        return widget -> {
            @Nullable Indication[] activeIndication = new Indication[1];
            IndicationInstance[] activeInstance = {IndicationInstance.NOOP};

            Runnable detach = () -> {
                activeInstance[0].detach();
                activeInstance[0] = IndicationInstance.NOOP;
                activeIndication[0] = null;
            };

            Runnable ensureAttached = () -> {
                Indication target = explicitIndication != null
                        ? explicitIndication
                        : widget.environment().get(Environment.INDICATION);
                if (target != activeIndication[0]) {
                    activeInstance[0].detach();
                    activeIndication[0] = target;
                    activeInstance[0] = target.attach(widget, source);
                }
            };

            widget.onSlotRecycle(() -> {
                detach.run();
                if (widget.isSubtreeActive()) ensureAttached.run();
            });

            widget.whenActive(activeScope -> {
                ensureAttached.run();
                var painterSub = widget.addOverlayPainter((canvas, area) -> {
                    if (area.isEmpty()) return;
                    ensureAttached.run();
                    Color ink = inkSupplier != null
                            ? inkSupplier.get()
                            : widget.presented(StyleKey.FOREGROUND);
                    CornerRadii radii = radiiSupplier != null
                            ? radiiSupplier.get()
                            : widget.resolvedCornerRadii(widget.environment().get(Environment.RENDER_SCALE));
                    activeInstance[0].paint(canvas, area, RoundedRect.of(area, radii), ink, null);
                });
                activeScope.onDispose(() -> {
                    painterSub.unsubscribe();
                    detach.run();
                });
            });
        };
    }

    /// Installs a four-phase {@link NestedScrollConnection} on the widget for descendant scroll coordination.
    public static WidgetDirective nestedScroll(NestedScrollConnection connection) {
        Objects.requireNonNull(connection, "connection");
        return widget -> widget.nestedScrollConnection(connection);
    }

    /// Attaches a multi-anchor drag gesture recognizer driving {@code state} along {@code axis}.
    public static WidgetDirective anchoredDraggable(AnchoredDragState<?> state, ScrollAxis axis) {
        return anchoredDraggable(state, axis, 1f, null, null);
    }

    /// Attaches a multi-anchor drag gesture recognizer with custom direction polarity, optional enablement,
    /// and optional {@link MutableInteractionSource} emitting paired {@link DragInteraction} events.
    public static WidgetDirective anchoredDraggable(
            AnchoredDragState<?> state,
            ScrollAxis axis,
            float directionSign,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable MutableInteractionSource interactionSource
    ) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(axis, "axis");
        if (!Float.isFinite(directionSign) || directionSign == 0f) {
            throw new IllegalArgumentException("directionSign must be finite and non-zero: " + directionSign);
        }
        return widget -> {
            @Nullable DragInteraction.Start[] activeDrag = new DragInteraction.Start[1];
            Runnable cancelDragInteraction = () -> {
                if (interactionSource != null && activeDrag[0] != null) {
                    var start = activeDrag[0];
                    activeDrag[0] = null;
                    interactionSource.emit(new DragInteraction.Cancel(start));
                }
            };
            var builder = axis == ScrollAxis.HORIZONTAL
                    ? DirectionalDragGestureRecognizer.horizontal()
                    : DirectionalDragGestureRecognizer.vertical();
            widget.addGestureRecognizer(builder
                    .canStart(_ -> !widget.isDisabled() && (enabled == null || enabled.peek()))
                    .onStart(start -> {
                        state.dragStart();
                        if (interactionSource != null) {
                            cancelDragInteraction.run();
                            var dragStart = new DragInteraction.Start(start.x(), start.y(), null);
                            activeDrag[0] = dragStart;
                            interactionSource.emit(dragStart);
                        }
                    })
                    .onUpdate(update -> {
                        float delta = (axis == ScrollAxis.HORIZONTAL ? update.deltaX() : update.deltaY()) * directionSign;
                        state.dispatchRawDelta(delta);
                    })
                    .onEnd(end -> {
                        if (interactionSource != null && activeDrag[0] != null) {
                            var start = activeDrag[0];
                            activeDrag[0] = null;
                            interactionSource.emit(end.cancelled()
                                    ? new DragInteraction.Cancel(start)
                                    : new DragInteraction.Stop(start));
                        }
                        if (end.cancelled()) {
                            state.cancelDrag();
                        } else {
                            float velocity = (axis == ScrollAxis.HORIZONTAL ? end.velocityX() : end.velocityY()) * directionSign;
                            state.settle(velocity);
                        }
                    })
                    .build());
            widget.onSlotRecycle(() -> {
                cancelDragInteraction.run();
                state.cancelDrag();
            });
            widget.whenActive(activeScope -> {
                state.attach(widget, DirtyDomain.LAYOUT);
                activeScope.onDispose(() -> {
                    cancelDragInteraction.run();
                    state.detach();
                });
            });
        };
    }

    /// Attaches exclusive pointer-capture drag-delta tracking with incremental and cumulative displacements.
    public static WidgetDirective dragDelta(Consumer<DragDeltaEvent> onDragDelta) {
        return dragDelta(onDragDelta, null, null, null, null);
    }

    /// Attaches exclusive pointer-capture drag-delta tracking with start/end hooks, {@code Escape} cancel-and-rollback,
    /// optional enablement gating, and optional {@link MutableInteractionSource} emitting paired {@link DragInteraction} events.
    public static WidgetDirective dragDelta(
            Consumer<DragDeltaEvent> onDragDelta,
            @Nullable Runnable onDragStart,
            @Nullable Consumer<DragDeltaEvent> onDragEnd,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable MutableInteractionSource interactionSource
    ) {
        Objects.requireNonNull(onDragDelta, "onDragDelta");
        return widget -> {
            final class DragState {
                boolean active;
                int pointerId = -1;
                float startX, startY;
                float lastX, lastY;
                float totalX, totalY;
                @Nullable DragInteraction.Start interaction;
                @Nullable Subscription escapeSub;

                void clearEscape() {
                    if (escapeSub != null) {
                        var sub = escapeSub;
                        escapeSub = null;
                        sub.unsubscribe();
                    }
                }

                void emitCancelInteraction() {
                    if (interactionSource != null && interaction != null) {
                        var start = interaction;
                        interaction = null;
                        interactionSource.emit(new DragInteraction.Cancel(start));
                    }
                }

                void emitStopInteraction() {
                    if (interactionSource != null && interaction != null) {
                        var start = interaction;
                        interaction = null;
                        interactionSource.emit(new DragInteraction.Stop(start));
                    }
                }

                boolean cancel(boolean notifyEnd, boolean releaseCapture) {
                    if (!active) return false;
                    int pid = pointerId;
                    float finalTotalX = totalX;
                    float finalTotalY = totalY;
                    active = false;
                    pointerId = -1;
                    totalX = 0f;
                    totalY = 0f;
                    clearEscape();
                    if (releaseCapture && widget.isMounted()) {
                        widget.runtime().inputDispatcher().releasePointerCapture(pid);
                    }
                    emitCancelInteraction();
                    if (notifyEnd && onDragEnd != null) {
                        onDragEnd.accept(new DragDeltaEvent(0f, 0f, finalTotalX, finalTotalY, pid, true));
                    }
                    return true;
                }
            }

            var state = new DragState();
            widget.onPointer(EventPhase.AT_TARGET, (RoutedEventContext<PointerEvent> cx) -> {
                var event = cx.event();
                switch (event.action()) {
                    case DOWN -> {
                        if (state.active || event.button() > 1 || widget.isDisabled()
                                || (enabled != null && !enabled.peek())) {
                            return;
                        }
                        var dispatcher = widget.runtime().inputDispatcher();
                        dispatcher.setPointerCapture(event.pointerId(), widget, cx.targetPartId(),
                                PointerCaptureMode.EXCLUSIVE);
                        state.active = true;
                        state.pointerId = event.pointerId();
                        state.startX = event.x();
                        state.startY = event.y();
                        state.lastX = event.x();
                        state.lastY = event.y();
                        state.totalX = 0f;
                        state.totalY = 0f;
                        if (widget.isSubtreeActive()) {
                            var scope = widget.activeScope();
                            state.clearEscape();
                            state.escapeSub = dispatcher.subscribeEscapeCancel(scope,
                                    () -> state.cancel(true, true));
                        }
                        cx.preventDefault();
                        if (interactionSource != null) {
                            var start = new DragInteraction.Start(cx.localX(), cx.localY(), cx.targetPartId());
                            state.interaction = start;
                            interactionSource.emit(start);
                        }
                        if (onDragStart != null) onDragStart.run();
                    }
                    case MOVE -> {
                        if (!state.active || event.pointerId() != state.pointerId) return;
                        float dx = event.x() - state.lastX;
                        float dy = event.y() - state.lastY;
                        state.lastX = event.x();
                        state.lastY = event.y();
                        state.totalX = state.lastX - state.startX;
                        state.totalY = state.lastY - state.startY;
                        cx.preventDefault();
                        onDragDelta.accept(new DragDeltaEvent(dx, dy, state.totalX, state.totalY,
                                state.pointerId, false));
                    }
                    case UP -> {
                        if (!state.active || event.pointerId() != state.pointerId) return;
                        int pid = state.pointerId;
                        float dx = event.x() - state.lastX;
                        float dy = event.y() - state.lastY;
                        float finalTotalX = event.x() - state.startX;
                        float finalTotalY = event.y() - state.startY;
                        state.active = false;
                        state.pointerId = -1;
                        state.totalX = 0f;
                        state.totalY = 0f;
                        state.clearEscape();
                        cx.preventDefault();
                        state.emitStopInteraction();
                        if (onDragEnd != null) {
                            onDragEnd.accept(new DragDeltaEvent(dx, dy, finalTotalX, finalTotalY, pid, false));
                        }
                    }
                    case CANCEL -> {
                        if (!state.active || event.pointerId() != state.pointerId) return;
                        cx.preventDefault();
                        state.cancel(true, false);
                    }
                    default -> {}
                }
            });
            widget.onSlotRecycle(() -> state.cancel(false, true));
            widget.whenActive(activeScope -> activeScope.onDispose(() -> state.cancel(false, true)));
        };
    }

    /// Attaches a zero-node non-interactive {@link PaintAdorner} active while the widget is foregrounded.
    public static WidgetDirective paintAdorner(PaintAdorner painter) {
        return paintAdorner(null, 0, AdornerVisibility.WHEN_TARGET_VISIBLE, painter);
    }

    /// Attaches a zero-node {@link PaintAdorner} bound to an optional {@code part}, z-priority, and visibility rule.
    public static WidgetDirective paintAdorner(@Nullable PartId part, int priority,
                                               AdornerVisibility visibility, PaintAdorner painter) {
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(painter, "painter");
        return widget -> widget.whenActive(activeScope -> {
            var handle = widget.runtime().adorners().attachPaint(widget, part, priority, visibility, activeScope, painter);
            activeScope.onDispose(handle::close);
        });
    }

    /// Attaches an interactive hit-testable adorner into the nearest enclosing {@link Environment#ADORNER_HOST}.
    public static WidgetDirective widgetAdorner(Function<ReadableSignal<AdornerGeometry>, WidgetSource> builder) {
        return widgetAdorner(null, AdornerVisibility.WHEN_TARGET_VISIBLE, builder);
    }

    /// Attaches an interactive adorner bound to an optional {@code part} and visibility rule inside
    /// the nearest enclosing {@link Environment#ADORNER_HOST}.
    public static WidgetDirective widgetAdorner(@Nullable PartId part, AdornerVisibility visibility,
                                                Function<ReadableSignal<AdornerGeometry>, WidgetSource> builder) {
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(builder, "builder");
        return widget -> widget.whenActive(activeScope -> {
            @Nullable var host = widget.environment().get(Environment.ADORNER_HOST);
            if (host == null) return;
            var handle = host.attachWidget(widget, part, visibility, builder);
            activeScope.onDispose(handle::close);
        });
    }

    /// Compares two sizes using a {@code 1e-2} logical pixel tolerance to suppress float jitter.
    private static boolean sizeApproxEquals(Size a, Size b) {
        return Math.abs(a.width() - b.width()) <= 1e-2f
                && Math.abs(a.height() - b.height()) <= 1e-2f;
    }

    /// Opts a widget into automatic input-pane (soft keyboard) avoidance.
    ///
    /// When the widget gains focus while {@link Environment#INPUT_PANE_RECT} occludes it,
    /// a {@link org.glavo.oruto.core.scroll.BringIntoViewEvent} with the unobscured viewport
    /// is dispatched so enclosing scroll containers keep the widget visible above the keyboard.
    public static WidgetDirective avoidInputPane() {
        return widget -> {
            widget.avoidInputPane(true);
            widget.onFocusIn(_ -> {
                if (!widget.isMounted()) return;
                Rect pane = widget.environment().get(Environment.INPUT_PANE_RECT);
                if (pane.isEmpty()) return;
                @Nullable Rect bounds = widget.boundsInRoot();
                if (bounds == null || !bounds.intersects(pane)) return;
                Rect ime = widget.environment().get(Environment.IME_INSETS);
                @Nullable Widget root = widget.runtime().root();
                if (root == null || root.layoutGeometry() == null) return;
                var size = root.layoutGeometry().snappedLogicalBounds();
                float left = ime.x();
                float top = ime.y();
                float right = ime.width();
                float bottom = ime.height();
                Rect unobscured = new Rect(left, top,
                        Math.max(0f, size.width() - left - right),
                        Math.max(0f, size.height() - top - bottom));
                widget.bringIntoView(org.glavo.oruto.core.scroll.BringIntoViewOptions.MINIMAL_INSTANT, unobscured);
            });
        };
    }
}
