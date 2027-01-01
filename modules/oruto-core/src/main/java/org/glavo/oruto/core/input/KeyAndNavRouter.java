package org.glavo.oruto.core.input;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes keyboard events, IME preedit protection, shortcut overrides, navigation intents, and transient dismissals.
@NotNullByDefault
final class KeyAndNavRouter {
    /// Owning dispatcher providing tree traversal and active pose.
    private final InputDispatcher dispatcher;
    /// UI writer owning focus, access keys, drag manager, and hit snapshots.
    private final UIRuntime runtime;
    /// Consumed composition keys keep ownership of repeats and release after a commit clears preedit.
    private final boolean[] composingKeys = new boolean[PhysicalKey.values().length];
    /// Keyboard cursor shared across synchronous routes.
    private final RoutedEventContext<KeyEvent> keyboard = new RoutedEventContext<>();
    /// Mount-scoped shortcuts for windows without a focused target.
    private final List<Predicate<KeyEvent>> unfocusedKeys = new ArrayList<>();
    /// Mounted non-activating hints that respond to global dismissal.
    private final ArrayList<Runnable> dismissals = new ArrayList<>();
    /// Active direct-manipulation Escape cancellation hooks evaluated in LIFO order.
    private final ArrayList<BooleanSupplier> escapeCancels = new ArrayList<>();
    /// Optional interceptor preceding focus resolution.
    private @Nullable Predicate<KeyEvent> keyFilter;

    /// Creates a router bound to {@code dispatcher}.
    KeyAndNavRouter(InputDispatcher dispatcher, UIRuntime runtime) {
        this.dispatcher = dispatcher;
        this.runtime = runtime;
    }

    /// Registers a fallback handler for keys without a focus route.
    Runnable onUnfocusedKey(Predicate<KeyEvent> handler) {
        unfocusedKeys.add(handler);
        return () -> unfocusedKeys.remove(handler);
    }

    /// Sets or clears the pre-routing shortcut filter.
    void setKeyFilter(@Nullable Predicate<KeyEvent> filter) {
        keyFilter = filter;
    }

    /// Clears tracked IME composition key ownership flags.
    void resetComposingKeys() {
        Arrays.fill(composingKeys, false);
    }

    /// Registers dismissal of non-activating hints without replacing application filters.
    Subscription onTransientDismiss(EffectScope scope, Runnable listener) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(listener, "listener");
        if (scope.isDisposed()) throw new IllegalStateException("EffectScope is disposed");
        Runnable entry = listener::run;
        Subscription cleanup = scope.onDispose(() -> dismissals.remove(entry));
        dismissals.add(entry);
        return cleanup;
    }

    /// Registers an Escape cancellation handler consulted before global drag cancellation.
    Subscription onEscapeCancel(EffectScope scope, BooleanSupplier handler) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(handler, "handler");
        if (scope.isDisposed()) throw new IllegalStateException("EffectScope is disposed");
        BooleanSupplier entry = handler::getAsBoolean;
        Subscription cleanup = scope.onDispose(() -> escapeCancels.remove(entry));
        escapeCancels.add(entry);
        return () -> {
            escapeCancels.remove(entry);
            cleanup.unsubscribe();
        };
    }

    /// Closes transient hints without consuming the triggering event.
    void dismissHints() {
        if (dismissals.isEmpty()) return;
        var snapshot = List.copyOf(dismissals);
        for (int i = snapshot.size() - 1; i >= 0; i--) snapshot.get(i).run();
    }

    /// Routes a key event through access keys, active key sequences, IME composition, shortcuts, controls, accelerators, and traversal.
    boolean keyEvent(KeyEvent event, boolean requireConsumption) {
        if (runtime.accessKeyManager().onKeyEvent(event)) return true;
        if (runtime.hasPendingKeySequence()) {
            @Nullable FocusTarget pendingFocus = runtime.focusManager().currentFocus();
            @Nullable HitTestSnapshot pendingFrame = runtime.lastHitTestSnapshot();
            @Nullable HitTestSnapshot validFrame = pendingFrame != null && pendingFrame.surfaceGeneration() == runtime.surfaceGeneration()
                    ? pendingFrame : null;
            if (runtime.tryContinuePendingKeySequence(event, pendingFocus, validFrame)) return true;
        }
        if (event.action() == KeyAction.DOWN && event.physicalKey() == PhysicalKey.ESCAPE) {
            if (!escapeCancels.isEmpty()) {
                var snapshot = List.copyOf(escapeCancels);
                for (int i = snapshot.size() - 1; i >= 0; i--) {
                    if (snapshot.get(i).getAsBoolean()) return true;
                }
            }
            if (runtime.focusManager().exitEditMode()) return true;
            dismissHints();
            if (runtime.dragManager().cancelOnEscape()) return true;
        }
        if (keyFilter != null && keyFilter.test(event)) return true;
        int key = event.physicalKey().ordinal();
        if (composingKeys[key]) {
            if (event.action() != KeyAction.REPEAT) composingKeys[key] = false;
            if (event.action() != KeyAction.DOWN) return true;
        }
        @Nullable FocusTarget focus = runtime.focusManager().currentFocus();
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        if (focus == null) {
            for (int i = unfocusedKeys.size() - 1; i >= 0; i--) {
                if (unfocusedKeys.get(i).test(event)) return true;
            }
            if (event.action() == KeyAction.DOWN && runtime.tryDispatchAccelerator(event, null, frame)) return true;
            return navigate(event);
        }
        @Nullable var pose = dispatcher.currentActivePose();
        if (frame.isBlocked(focus.widget(), focus.partId(), pose)) return navigate(event);
        Widget target = focus.widget();
        keyboard.begin(event, target, focus.partId());
        try {
            if (target instanceof TextInputClient input && input.hasPreedit() && switch (event.physicalKey()) {
                case ENTER, ESCAPE, SPACE -> true;
                default -> false;
            }) {
                composingKeys[key] = event.action() != KeyAction.UP;
                input.handleKey(keyboard);
                return true;
            }
            if (event.action() == KeyAction.DOWN && !(target instanceof TextInputClient editor && editor.hasPreedit())) {
                for (@Nullable Widget w = target; w != null; w = w.parent()) {
                    var handle = w.focusHandle();
                    int primaryMask = w.environment().get(Environment.PRIMARY_MODIFIER_MASK);
                    if (handle != null && handle.matchesShortcut(event, primaryMask)) {
                        if (w != target && isShortcutOverridden(event, target, w)) break;
                        if (handle.runShortcut(event, primaryMask)) return true;
                    }
                }
            }
            boolean anyObservers = dispatcher.traverse(keyboard, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKey);
            if (frame.isBlocked(target, focus.partId(), pose)) {
                if (anyObservers) dispatcher.observe(keyboard, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKeyObserved);
                return true;
            }
            if (!keyboard.isDefaultPrevented() && target instanceof Control<?, ?> control) {
                keyboard.visit(target, EventPhase.AT_TARGET);
                control.handleKey(keyboard);
            }
            if (!keyboard.isDefaultPrevented() && event.action() == KeyAction.DOWN
                    && runtime.tryDispatchAccelerator(event, focus, frame)) {
                keyboard.preventDefault();
                if (anyObservers) dispatcher.observe(keyboard, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKeyObserved);
                return true;
            }
            if (!keyboard.isDefaultPrevented()) navigate(event);
            if (anyObservers) dispatcher.observe(keyboard, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKeyObserved);
            return !requireConsumption || keyboard.isDefaultPrevented();
        } finally {
            keyboard.end();
        }
    }

    /// Unclaimed physical navigation keys move keyboard focus.
    private boolean navigate(KeyEvent event) {
        if (event.action() == KeyAction.UP) return false;
        int mods = event.modifiersMask();
        if ((mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return false;
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        var focus = runtime.focusManager();
        return switch (event.physicalKey()) {
            case TAB -> !shift ? focus.moveFocusNext() : focus.moveFocusPrevious();
            case LEFT -> !shift && focus.moveFocusDirection(FocusDirection.LEFT);
            case RIGHT -> !shift && focus.moveFocusDirection(FocusDirection.RIGHT);
            case UP -> !shift && focus.moveFocusDirection(FocusDirection.UP);
            case DOWN -> !shift && focus.moveFocusDirection(FocusDirection.DOWN);
            default -> false;
        };
    }

    /// Routes a raw gamepad button transition along the active focus chain before UI navigation synthesis.
    boolean gamepadButton(GamepadButtonEvent event) {
        var manager = runtime.focusManager();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        manager.validateFocus();
        @Nullable var focus = manager.currentFocus();
        @Nullable var target = focus == null ? manager.navigationRoot(frame) : focus.widget();
        @Nullable var part = focus == null ? null : focus.partId();
        if (target == null || frame.isBlocked(target, part, dispatcher.currentActivePose())) return false;
        var context = new RoutedEventContext<GamepadButtonEvent>();
        context.begin(event, target, part);
        try {
            dispatcher.traverse(context, Widget::deliverGamepadButton);
            return context.isDefaultPrevented();
        } finally {
            context.end();
        }
    }

    /// Routes a raw gamepad axis sample along the active focus chain before UI navigation synthesis.
    boolean gamepadAxis(GamepadAxisEvent event) {
        var manager = runtime.focusManager();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        manager.validateFocus();
        @Nullable var focus = manager.currentFocus();
        @Nullable var target = focus == null ? manager.navigationRoot(frame) : focus.widget();
        @Nullable var part = focus == null ? null : focus.partId();
        if (target == null || frame.isBlocked(target, part, dispatcher.currentActivePose())) return false;
        var context = new RoutedEventContext<GamepadAxisEvent>();
        context.begin(event, target, part);
        try {
            dispatcher.traverse(context, Widget::deliverGamepadAxis);
            return context.isDefaultPrevented();
        } finally {
            context.end();
        }
    }

    /// Routes a semantic navigation intent within the current focus scope or bound navigation group.
    boolean navigation(UINavigationEvent event, boolean promoteTextInput) {
        var manager = runtime.focusManager();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        return routeNavigation(event, event.targetGroup(), frame, manager, promoteTextInput);
    }

    /// Shared navigation dispatch covering both primary keyboard focus and bound device navigation groups.
    private boolean routeNavigation(UINavigationEvent event, @Nullable NavigationGroupId group,
                                    HitTestSnapshot frame, FocusManager manager, boolean promoteTextInput) {
        if (group == null) {
            manager.validateFocus();
        } else {
            manager.validateGroupCursors(frame);
        }
        @Nullable FocusTarget focus = group == null ? manager.currentFocus() : manager.groupTarget(group);
        @Nullable Widget target = focus != null ? focus.widget()
                : (group == null ? manager.navigationRoot(frame) : manager.findGroupRoot(frame, group));
        @Nullable PartId part = focus == null ? null : focus.partId();
        if (target == null || (group != null && FocusManager.isInert(target))
                || frame.isBlocked(target, part, dispatcher.currentActivePose())) {
            return false;
        }
        var context = new RoutedEventContext<UINavigationEvent>();
        context.begin(event, target, part);
        try {
            boolean anyObservers = dispatcher.traverse(context, Widget::deliverNavigation);
            if (anyObservers) dispatcher.observe(context, Widget::deliverNavigationObserved);
            if (context.isDefaultPrevented()) return true;
        } finally {
            context.end();
        }
        if (!event.isPressedOrRepeat()) {
            return synthesizeRelease(focus, group, event);
        }
        if (group == null) {
            manager.validateFocus();
            focus = manager.currentFocus();
        } else {
            manager.validateGroupCursors(frame);
            focus = manager.groupTarget(group);
        }
        boolean editing = group == null ? manager.isEditing() : manager.isGroupEditing(group);
        if (editing) {
            @Nullable var editable = focus == null ? null : focus.widget().resolvedFocusEditable();
            if (focus != null && editable != null) {
                return applyEditAction(editable, focus.partId(), event,
                        group == null ? manager::exitEditMode : () -> manager.exitGroupEditMode(group));
            }
            if (group == null) manager.exitEditMode();
            else manager.exitGroupEditMode(group);
        }
        return switch (event.action()) {
            case STEP_NEXT -> stepFocus(manager, group, event.stepCount(), true);
            case STEP_PREV -> stepFocus(manager, group, event.stepCount(), false);
            case UP, DOWN, LEFT, RIGHT -> {
                var dir = FocusDirection.valueOf(event.action().name());
                yield group == null
                        ? manager.moveFocusDirection(dir, FocusOrigin.GAMEPAD)
                        : manager.moveGroupFocusDirection(group, dir, FocusOrigin.GAMEPAD);
            }
            case CONFIRM -> {
                if (focus == null) {
                    yield group == null
                            ? manager.moveFocusNext(FocusOrigin.GAMEPAD)
                            : manager.moveGroupFocusNext(group, FocusOrigin.GAMEPAD);
                }
                if (group != null && promoteTextInput && focus.widget() instanceof TextInputClient) {
                    yield manager.requestFocus(focus, FocusOrigin.GAMEPAD);
                }
                @Nullable var editable = focus.widget().resolvedFocusEditable();
                if (editable != null && shouldEnterEditMode(editable, focus.partId(), event)) {
                    yield group == null ? manager.enterEditMode() : manager.enterGroupEditMode(group);
                }
                yield group == null
                        ? activate(PhysicalKey.ENTER, event)
                        : activateTarget(focus, PhysicalKey.ENTER, event);
            }
            case CANCEL -> group == null
                    ? activate(PhysicalKey.ESCAPE, event)
                    : focus != null && activateTarget(focus, PhysicalKey.ESCAPE, event);
            default -> false;
        };
    }

    /// Synthesizes matching key-up events when a navigation confirm/cancel button is released.
    private boolean synthesizeRelease(@Nullable FocusTarget focus, @Nullable NavigationGroupId group,
                                      UINavigationEvent event) {
        if (focus == null) return false;
        @Nullable PhysicalKey key = switch (event.action()) {
            case CONFIRM -> PhysicalKey.ENTER;
            case CANCEL -> PhysicalKey.ESCAPE;
            default -> null;
        };
        if (key == null) return false;
        var up = new KeyEvent(KeyAction.UP, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos());
        return group == null ? keyEvent(up, true) : deliverSyntheticKey(focus, up);
    }

    /// Steps primary or group focus forward or backward by {@code steps}.
    private static boolean stepFocus(FocusManager manager, @Nullable NavigationGroupId group,
                                     int steps, boolean forward) {
        boolean moved = false;
        for (int i = 0; i < steps; i++) {
            boolean ok = group == null
                    ? (forward ? manager.moveFocusNext(FocusOrigin.ENCODER) : manager.moveFocusPrevious(FocusOrigin.ENCODER))
                    : (forward ? manager.moveGroupFocusNext(group, FocusOrigin.ENCODER) : manager.moveGroupFocusPrevious(group, FocusOrigin.ENCODER));
            if (ok) moved = true;
            else break;
        }
        return moved;
    }

    /// Returns whether {@code CONFIRM} from {@code event} should enter edit mode rather than activate directly.
    private static boolean shouldEnterEditMode(FocusEditable editable, @Nullable PartId part, UINavigationEvent event) {
        if (!editable.supportsEditMode(part)) return false;
        return editable.editModeTrigger(part) == FocusEditable.EditModeTrigger.ALL_NON_POINTER
                || event.sourceKind() == org.glavo.oruto.spi.controller.ControllerKind.ROTARY;
    }

    /// Applies an edit-mode navigation event preferring 2D steps before falling back to 1D stepping.
    private static boolean applyEditAction(FocusEditable editable, @Nullable PartId part,
                                           UINavigationEvent event, java.util.function.BooleanSupplier exit) {
        int steps = event.stepCount();
        return switch (event.action()) {
            case RIGHT -> editable.handleEditStep2D(part, steps, 0) || editable.handleEditStep(part, steps);
            case LEFT -> editable.handleEditStep2D(part, -steps, 0) || editable.handleEditStep(part, -steps);
            case UP -> editable.handleEditStep2D(part, 0, -steps) || editable.handleEditStep(part, steps);
            case DOWN -> editable.handleEditStep2D(part, 0, steps) || editable.handleEditStep(part, -steps);
            case STEP_NEXT -> editable.handleEditStep(part, steps);
            case STEP_PREV -> editable.handleEditStep(part, -steps);
            case CONFIRM, CANCEL -> exit.getAsBoolean();
            default -> false;
        };
    }

    /// Dispatches a synthetic key press/release directly to {@code focus} without altering primary focus.
    private boolean activateTarget(FocusTarget focus, PhysicalKey key, UINavigationEvent event) {
        var down = new KeyEvent(KeyAction.DOWN, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos());
        var up = new KeyEvent(KeyAction.UP, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos());
        boolean consumed = deliverSyntheticKey(focus, down);
        deliverSyntheticKey(focus, up);
        return consumed;
    }

    /// Delivers one synthetic key event strictly to {@code focus} and its ancestor chain.
    private boolean deliverSyntheticKey(FocusTarget focus, KeyEvent keyEvent) {
        var ctx = new RoutedEventContext<KeyEvent>();
        ctx.begin(keyEvent, focus.widget(), focus.partId());
        try {
            boolean anyObservers = dispatcher.traverse(ctx, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKey);
            if (!ctx.isDefaultPrevented() && focus.widget() instanceof Control<?, ?> control) {
                ctx.visit(focus.widget(), EventPhase.AT_TARGET);
                control.handleKey(ctx);
            }
            if (anyObservers) dispatcher.observe(ctx, org.glavo.oruto.core.internal.CoreInternalAccess::deliverKeyObserved);
            return ctx.isDefaultPrevented();
        } finally {
            ctx.end();
        }
    }

    /// Bubbles a {@link ShortcutOverrideEvent} from {@code target} up to (excluding) {@code owner}.
    private static boolean isShortcutOverridden(KeyEvent event, Widget target, Widget owner) {
        var overrideEvent = new ShortcutOverrideEvent(event, target);
        for (@Nullable Widget cur = target; cur != null && cur != owner; cur = cur.parent()) {
            var handler = cur.shortcutOverrideHandler();
            if (handler != null) {
                handler.accept(overrideEvent);
                if (overrideEvent.isOverridden()) return true;
            }
            if (cur instanceof Control<?, ?> control && control.claimsInputMapOverride(event)) {
                return true;
            }
        }
        return false;
    }

    /// Reuses control behavior without changing host input modality.
    private boolean activate(PhysicalKey key, UINavigationEvent event) {
        boolean consumed = keyEvent(new KeyEvent(KeyAction.DOWN, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos()), true);
        keyEvent(new KeyEvent(KeyAction.UP, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos()), false);
        return consumed;
    }
}
