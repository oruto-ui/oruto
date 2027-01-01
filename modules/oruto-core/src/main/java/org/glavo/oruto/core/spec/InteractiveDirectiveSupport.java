package org.glavo.oruto.core.spec;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.LongPressGestureRecognizer;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.SerialTapGestureRecognizer;
import org.glavo.oruto.core.interaction.FocusInteraction;
import org.glavo.oruto.core.interaction.HoverInteraction;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Internal helper wiring unified pointer, keyboard, gamepad, semantic, optional {@link MutableInteractionSource},
/// and slot-recycle behavior for interactive zero-wrapper directives in {@link WidgetDirectives}.
@NotNullByDefault
final class InteractiveDirectiveSupport {
    /// Static helper holder.
    private InteractiveDirectiveSupport() {}

    /// Attaches unified click, optional long-click, optional double-click, and optional state flag behavior.
    static WidgetDirective attachInteractive(
            @Nullable MutableInteractionSource source,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            @Nullable String clickLabel,
            Runnable onClick,
            @Nullable Runnable onLongClick,
            @Nullable Runnable onDoubleClick,
            @Nullable ReadableSignal<ToggleState> toggleState,
            @Nullable ReadableBooleanSignal selectedState
    ) {
        Objects.requireNonNull(onClick, "onClick");
        return widget -> {
            // Apply initial enabled state before mount without violating commit phase checks.
            if (enabled != null) {
                widget.disabled(!enabled.peek());
            }
            widget.focusable(true);
            if (role != null) {
                widget.semanticRole(role);
            }
            if (widget.semanticProperties().mergePolicy() == SemanticMergePolicy.NONE
                    && (widget.semanticName() == null || widget.semanticName().isEmpty())) {
                widget.mergeSemantics();
            }
            if (clickLabel != null && !clickLabel.isBlank()) {
                widget.semanticDescription(clickLabel);
            }

            // Mutable transient gesture state confined to the UI writer thread.
            int[] activePointer = {-1};
            boolean[] pressedInside = {false};
            boolean[] longPressConsumed = {false};
            int[] downClickCount = {0};
            @Nullable PressInteraction.Press[] activePress = new PressInteraction.Press[1];
            @Nullable PressInteraction.Press[] activePadPress = new PressInteraction.Press[1];
            @Nullable HoverInteraction.Enter[] activeHover = new HoverInteraction.Enter[1];
            @Nullable FocusInteraction.Focus[] activeFocus = new FocusInteraction.Focus[1];

            Runnable cancelActiveInteractions = () -> {
                if (source == null) return;
                if (activePress[0] != null) {
                    var p = activePress[0];
                    activePress[0] = null;
                    source.emit(new PressInteraction.Cancel(p));
                }
                if (activePadPress[0] != null) {
                    var p = activePadPress[0];
                    activePadPress[0] = null;
                    source.emit(new PressInteraction.Cancel(p));
                }
                if (activeHover[0] != null) {
                    var h = activeHover[0];
                    activeHover[0] = null;
                    source.emit(new HoverInteraction.Exit(h));
                }
                if (activeFocus[0] != null) {
                    var f = activeFocus[0];
                    activeFocus[0] = null;
                    source.emit(new FocusInteraction.Unfocus(f));
                }
            };

            Runnable releaseCaptureIfOwned = () -> {
                int pid = activePointer[0];
                if (pid == -1 || !widget.isMounted()) return;
                var dispatcher = widget.runtime().inputDispatcher();
                @Nullable var captured = dispatcher.capturedTarget(pid);
                if (captured != null && captured.widget() == widget) {
                    dispatcher.releasePointerCapture(pid);
                }
            };

            Runnable resetTransientState = () -> {
                releaseCaptureIfOwned.run();
                activePointer[0] = -1;
                pressedInside[0] = false;
                longPressConsumed[0] = false;
                downClickCount[0] = 0;
                cancelActiveInteractions.run();
                clearPseudoStateSafe(widget, PseudoState.PRESSED);
                clearPseudoStateSafe(widget, PseudoState.HOVERED);
            };

            widget.onSlotRecycle(resetTransientState);

            // Release any active pointer capture and open interactions whenever the widget deactivates or unmounts.
            widget.whenActive(activeScope -> activeScope.onDispose(() -> {
                releaseCaptureIfOwned.run();
                activePointer[0] = -1;
                pressedInside[0] = false;
                longPressConsumed[0] = false;
                cancelActiveInteractions.run();
            }));
            if (source != null) {
                widget.onFocusIn(event -> {
                    if (event.target().widget() != widget) return;
                    if (activeFocus[0] != null) {
                        var prev = activeFocus[0];
                        activeFocus[0] = null;
                        source.emit(new FocusInteraction.Unfocus(prev));
                    }
                    boolean visible = (widget.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0
                            || event.origin().showsFocusRing();
                    var next = new FocusInteraction.Focus(event.target().partId(), visible);
                    activeFocus[0] = next;
                    source.emit(next);
                });
                widget.onFocusOut(event -> {
                    if (event.target().widget() != widget || activeFocus[0] == null) return;
                    var prev = activeFocus[0];
                    activeFocus[0] = null;
                    source.emit(new FocusInteraction.Unfocus(prev));
                });
            }

            // Dynamic enablement tracking while active.
            if (enabled != null) {
                widget.whenActive(activeScope -> activeScope.watch(enabled::get, (_, isEnabled) ->
                        applyUIUpdate(widget, () -> {
                            widget.disabled(!isEnabled);
                            if (!isEnabled) {
                                releaseCaptureIfOwned.run();
                                activePointer[0] = -1;
                                pressedInside[0] = false;
                                longPressConsumed[0] = false;
                                cancelActiveInteractions.run();
                                widget.setPseudoState(PseudoState.PRESSED, false);
                                widget.setPseudoState(PseudoState.HOVERED, false);
                            }
                            widget.markDirty(DirtyDomain.SEMANTICS);
                        }), WatchOptions.IMMEDIATE));
            }

            // Reactive semantic flag synchronization within the same commit.
            if (toggleState != null) {
                widget.semanticFlagsSupplier(() -> switch (toggleState.peek()) {
                    case ON -> SemanticFlag.CHECKED.mask();
                    case INDETERMINATE -> SemanticFlag.MIXED.mask();
                    case OFF -> 0;
                });
                widget.whenActive(activeScope -> widget.watchSemantics(activeScope, toggleState::get));
            } else if (selectedState != null) {
                widget.semanticFlagsSupplier(() -> selectedState.peek() ? SemanticFlag.SELECTED.mask() : 0);
                widget.whenActive(activeScope -> widget.watchSemantics(activeScope, selectedState::get));
            }

            widget.onHoverInteraction((part, entered) -> {
                if (entered) {
                    if (isEnabled(widget, enabled) && source != null && activeHover[0] == null) {
                        var enter = new HoverInteraction.Enter(part);
                        activeHover[0] = enter;
                        source.emit(enter);
                    }
                } else {
                    if (source != null && activeHover[0] != null) {
                        var enter = activeHover[0];
                        activeHover[0] = null;
                        source.emit(new HoverInteraction.Exit(enter));
                    }
                    if (activePointer[0] != -1) {
                        int pid = activePointer[0];
                        @Nullable var captured = widget.isMounted()
                                ? widget.runtime().inputDispatcher().capturedTarget(pid) : null;
                        if (captured == null || captured.widget() != widget) {
                            activePointer[0] = -1;
                            pressedInside[0] = false;
                            longPressConsumed[0] = false;
                            widget.setPseudoState(PseudoState.PRESSED, false);
                            if (source != null && activePress[0] != null) {
                                var press = activePress[0];
                                activePress[0] = null;
                                source.emit(new PressInteraction.Cancel(press));
                            }
                        }
                    }
                }
            });

            // Pointer handling with bounds-exit and cancel cleanup.
            widget.onPointer(EventPhase.AT_TARGET, cx -> {
                var event = cx.event();
                switch (event.action()) {
                    case ENTER -> {
                        if (isEnabled(widget, enabled)) {
                            widget.setPseudoState(PseudoState.HOVERED, true);
                            if (source != null && activeHover[0] == null) {
                                var enter = new HoverInteraction.Enter(cx.targetPartId());
                                activeHover[0] = enter;
                                source.emit(enter);
                            }
                        }
                    }
                    case LEAVE -> {
                        widget.setPseudoState(PseudoState.HOVERED, false);
                        if (source != null && activeHover[0] != null) {
                            var enter = activeHover[0];
                            activeHover[0] = null;
                            source.emit(new HoverInteraction.Exit(enter));
                        }
                        if (activePointer[0] != -1) {
                            int pid = activePointer[0];
                            @Nullable var captured = widget.isMounted()
                                    ? widget.runtime().inputDispatcher().capturedTarget(pid) : null;
                            if (captured == null || captured.widget() != widget) {
                                activePointer[0] = -1;
                                pressedInside[0] = false;
                                longPressConsumed[0] = false;
                                widget.setPseudoState(PseudoState.PRESSED, false);
                                if (source != null && activePress[0] != null) {
                                    var press = activePress[0];
                                    activePress[0] = null;
                                    source.emit(new PressInteraction.Cancel(press));
                                }
                            }
                        }
                    }
                    case CANCEL -> {
                        if (activePointer[0] == event.pointerId() || activePointer[0] != -1) {
                            releaseCaptureIfOwned.run();
                            activePointer[0] = -1;
                            pressedInside[0] = false;
                            longPressConsumed[0] = false;
                            widget.setPseudoState(PseudoState.PRESSED, false);
                            if (source != null && activePress[0] != null) {
                                var press = activePress[0];
                                activePress[0] = null;
                                source.emit(new PressInteraction.Cancel(press));
                            }
                        }
                    }
                    case DOWN -> {
                        if (!isEnabled(widget, enabled) || event.button() > 1) return;
                        activePointer[0] = event.pointerId();
                        pressedInside[0] = true;
                        longPressConsumed[0] = false;
                        downClickCount[0] = cx.clickCount();
                        if (onDoubleClick == null && widget.isMounted()) {
                            widget.runtime().inputDispatcher().setPointerCapture(
                                    event.pointerId(), widget, cx.targetPartId(), PointerCaptureMode.INTERRUPTIBLE);
                        }
                        widget.setPseudoState(PseudoState.PRESSED, true);
                        if (source != null) {
                            if (activePress[0] != null) {
                                var prev = activePress[0];
                                activePress[0] = null;
                                source.emit(new PressInteraction.Cancel(prev));
                            }
                            var press = new PressInteraction.Press(cx.localX(), cx.localY(), cx.targetPartId(), false);
                            activePress[0] = press;
                            source.emit(press);
                        }
                        cx.stopPropagation();
                    }
                    case MOVE -> {
                        if (activePointer[0] == event.pointerId() && !isInsideLocalBounds(widget, cx.localX(), cx.localY())) {
                            releaseCaptureIfOwned.run();
                            pressedInside[0] = false;
                            activePointer[0] = -1;
                            widget.setPseudoState(PseudoState.PRESSED, false);
                            if (source != null && activePress[0] != null) {
                                var press = activePress[0];
                                activePress[0] = null;
                                source.emit(new PressInteraction.Cancel(press));
                            }
                        }
                    }
                    case UP -> {
                        if (activePointer[0] != event.pointerId() || event.button() > 1) return;
                        boolean inside = pressedInside[0] && isInsideLocalBounds(widget, cx.localX(), cx.localY());
                        boolean consumed = longPressConsumed[0];
                        int taps = downClickCount[0];
                        @Nullable var press = activePress[0];
                        activePress[0] = null;
                        releaseCaptureIfOwned.run();
                        activePointer[0] = -1;
                        pressedInside[0] = false;
                        longPressConsumed[0] = false;
                        downClickCount[0] = 0;
                        widget.setPseudoState(PseudoState.PRESSED, false);
                        boolean activates = inside && !consumed && isEnabled(widget, enabled);
                        if (source != null && press != null) {
                            source.emit(activates
                                    ? new PressInteraction.Release(press)
                                    : new PressInteraction.Cancel(press));
                        }
                        if (!activates) return;
                        if (onDoubleClick == null || taps < 2) {
                            onClick.run();
                        }
                        cx.stopPropagation();
                    }
                    default -> {}
                }
            });

            // Optional long-press recognizer inheriting platform delay from Environment.INTERACTION_HINTS.
            if (onLongClick != null) {
                widget.addGestureRecognizer(LongPressGestureRecognizer.builder()
                        .onLongPressStart(_ -> {
                            if (!isEnabled(widget, enabled)) return;
                            longPressConsumed[0] = true;
                            activePointer[0] = -1;
                            pressedInside[0] = false;
                            widget.setPseudoState(PseudoState.PRESSED, false);
                            if (source != null && activePress[0] != null) {
                                var press = activePress[0];
                                activePress[0] = null;
                                source.emit(new PressInteraction.Cancel(press));
                            }
                            onLongClick.run();
                        })
                        .build());
            }

            // Optional double-click recognizer inheriting platform tap timeout and slop.
            if (onDoubleClick != null) {
                widget.addGestureRecognizer(SerialTapGestureRecognizer.builder()
                        .onDoubleTap(_ -> {
                            if (!isEnabled(widget, enabled) || longPressConsumed[0]) return;
                            onDoubleClick.run();
                        })
                        .build());
            }

            // Keyboard activation matching Button.java (Enter/Space DOWN) with paired centered press+release.
            widget.onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.isDefaultPrevented() || !isEnabled(widget, enabled)) return;
                var event = cx.event();
                if (event.action() == KeyAction.DOWN
                        && (event.physicalKey() == PhysicalKey.ENTER || event.physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    if (source != null) {
                        var press = new PressInteraction.Press(0f, 0f, null, true);
                        source.emit(press);
                        source.emit(new PressInteraction.Release(press));
                    }
                    onClick.run();
                }
            });

            // Gamepad/remote confirmation activation.
            widget.onNavigation(EventPhase.AT_TARGET, cx -> {
                if (cx.isDefaultPrevented() || !isEnabled(widget, enabled)) return;
                var event = cx.event();
                if (event.action() != UINavigationAction.CONFIRM) return;
                if (event.isPressedOrRepeat() && !event.repeat()) {
                    widget.setPseudoState(PseudoState.PRESSED, true);
                    if (source != null) {
                        var press = new PressInteraction.Press(0f, 0f, null, true);
                        activePadPress[0] = press;
                        source.emit(press);
                    }
                    cx.preventDefault();
                    cx.stopPropagation();
                    onClick.run();
                } else if (!event.isPressedOrRepeat()) {
                    widget.setPseudoState(PseudoState.PRESSED, false);
                    if (source != null && activePadPress[0] != null) {
                        var press = activePadPress[0];
                        activePadPress[0] = null;
                        source.emit(new PressInteraction.Release(press));
                    }
                }
            });

            // Universal semantic action registration.
            widget.onSemanticAction(SemanticAction.CLICK, (_, _) -> {
                if (!isEnabled(widget, enabled)) return false;
                if (source != null) {
                    var press = new PressInteraction.Press(0f, 0f, null, true);
                    source.emit(press);
                    source.emit(new PressInteraction.Release(press));
                }
                onClick.run();
                return true;
            });
            if (onLongClick != null) {
                widget.onSemanticAction(SemanticAction.LONG_CLICK, (_, _) -> {
                    if (!isEnabled(widget, enabled)) return false;
                    onLongClick.run();
                    return true;
                });
            }
        };
    }

    /// Creates a toggleable directive wired to a boolean signal and change listener.
    static WidgetDirective toggleable(
            @Nullable MutableInteractionSource source,
            ReadableBooleanSignal checked,
            @Nullable ReadableBooleanSignal enabled,
            @Nullable SemanticRole role,
            Consumer<Boolean> onCheckedChange
    ) {
        Objects.requireNonNull(checked, "checked");
        Objects.requireNonNull(onCheckedChange, "onCheckedChange");
        ReadableSignal<ToggleState> tri = new ReadableSignal<>() {
            @Override public ToggleState get() { return checked.get() ? ToggleState.ON : ToggleState.OFF; }
            @Override public ToggleState peek() { return checked.peek() ? ToggleState.ON : ToggleState.OFF; }
        };
        return attachInteractive(
                source,
                enabled,
                role == null ? SemanticRole.CHECKBOX : role,
                null,
                () -> onCheckedChange.accept(!checked.peek()),
                null,
                null,
                tri,
                null);
    }

    /// Evaluates dynamic and widget-level enabled state.
    private static boolean isEnabled(Widget widget, @Nullable ReadableBooleanSignal enabled) {
        return !widget.isDisabled() && (enabled == null || enabled.peek());
    }

    /// Tests whether local pointer coordinates stay within laid-out bounds when available.
    private static boolean isInsideLocalBounds(Widget widget, float localX, float localY) {
        @Nullable LayoutGeometry geo = widget.layoutGeometry();
        if (geo == null) return true;
        Rect lb = geo.logicalBounds();
        return localX >= 0f && localY >= 0f && localX <= lb.width() && localY <= lb.height();
    }

    /// Clears a pseudo-state without throwing if invoked inside a layout recycle phase.
    private static void clearPseudoStateSafe(Widget widget, PseudoState state) {
        applyUIUpdate(widget, () -> widget.setPseudoState(state, false));
    }

    /// Runs a widget mutation immediately in interactive phases, or defers it until after commit.
    private static void applyUIUpdate(Widget target, Runnable action) {
        if (!target.isMounted()) {
            action.run();
            return;
        }
        var phase = target.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            action.run();
        } else {
            target.runtime().scheduleAfterCommit(() -> {
                if (target.isMounted()) action.run();
            });
        }
    }
}
