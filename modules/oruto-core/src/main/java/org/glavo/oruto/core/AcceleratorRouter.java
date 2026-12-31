package org.glavo.oruto.core;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AcceleratorConflictPolicy;
import org.glavo.oruto.core.input.AcceleratorScope;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Tracks mounted keyboard accelerator owners and routes unhandled keys with conflict resolution.
@NotNullByDefault
final class AcceleratorRouter {
    /// Mounted widgets owning keyboard accelerators.
    private final IdentityHashMap<Widget, Boolean> owners = new IdentityHashMap<>();
    /// Conflict resolution strategy when multiple accelerators match the same key event.
    private AcceleratorConflictPolicy conflictPolicy = AcceleratorConflictPolicy.NEAREST_FOCUS;
    /// Optional diagnostic listener notified on ambiguous matches.
    private @Nullable BiConsumer<KeyEvent, @Unmodifiable List<Widget>> ambiguousListener;

    /// Updates conflict resolution policy.
    void setConflictPolicy(AcceleratorConflictPolicy policy) {
        conflictPolicy = Objects.requireNonNull(policy, "policy");
    }

    /// Returns the active conflict resolution policy.
    AcceleratorConflictPolicy conflictPolicy() {
        return conflictPolicy;
    }

    /// Installs or clears the ambiguous-match diagnostic listener.
    void setAmbiguousListener(@Nullable BiConsumer<KeyEvent, @Unmodifiable List<Widget>> listener) {
        ambiguousListener = listener;
    }

    /// Synchronizes one widget's accelerator membership.
    void sync(Widget widget) {
        if (widget.isMounted() && widget.hasAccelerators()) {
            owners.put(widget, Boolean.TRUE);
        } else {
            owners.remove(widget);
        }
    }

    /// Removes a widget during unmount teardown.
    void remove(Widget widget) {
        owners.remove(widget);
    }

    /// Clears all registrations on runtime shutdown.
    void clear() {
        owners.clear();
    }

    /// Dispatches an unhandled key-down event against registered widget accelerators.
    boolean tryDispatch(KeyEvent event, @Nullable FocusTarget focus, @Nullable HitTestSnapshot frame,
                        EvaluatedPose pose) {
        if (owners.isEmpty() || frame == null) return false;
        boolean editingText = focus != null && focus.widget() instanceof TextInputClient client && client.acceptsEdits();
        var candidates = List.copyOf(owners.keySet());
        var matchingOwners = new ArrayList<Widget>(2);
        var matchingBindings = new ArrayList<Widget.AcceleratorBinding>(2);
        boolean anyWindowScoped = false;

        for (var owner : candidates) {
            if (!owner.isMounted() || owner.isDisabled()) continue;
            @Nullable var hit = frame.entry(owner, null);
            if (hit == null || frame.isBlocked(owner, null, pose)) continue;
            int primaryMask = owner.environment().get(Environment.PRIMARY_MODIFIER_MASK);
            for (var binding : owner.acceleratorBindings()) {
                var acc = binding.accelerator();
                if (!acc.matches(event, primaryMask)) continue;
                if (editingText && acc.isBarePrintable(primaryMask)) continue;
                if (acc.scope() == AcceleratorScope.FOCUS_SUBTREE) {
                    if (focus == null || !isDescendantOrSelf(focus.widget(), owner)) continue;
                }
                if (binding.enabled() != null && !binding.enabled().getAsBoolean()) continue;
                if (acc.scope() == AcceleratorScope.WINDOW) anyWindowScoped = true;
                matchingOwners.add(owner);
                matchingBindings.add(binding);
            }
        }
        if (matchingBindings.isEmpty()) return false;

        // Bubble ShortcutOverrideEvent before window-scoped accelerators trigger.
        if (anyWindowScoped && focus != null) {
            var overrideEvent = new ShortcutOverrideEvent(event, focus.widget());
            for (@Nullable Widget cur = focus.widget(); cur != null; cur = cur.parent()) {
                var handler = cur.shortcutOverrideHandler();
                if (handler != null) {
                    handler.accept(overrideEvent);
                    if (overrideEvent.isOverridden()) return false;
                }
                if (cur instanceof Control<?, ?> control && control.claimsInputMapOverride(event)) {
                    return false;
                }
            }
        }

        if (matchingBindings.size() > 1) {
            if (ambiguousListener != null) {
                ambiguousListener.accept(event, List.copyOf(matchingOwners));
            }
            if (conflictPolicy == AcceleratorConflictPolicy.DISALLOW_AMBIGUOUS) {
                return false;
            }
            if (conflictPolicy == AcceleratorConflictPolicy.NEAREST_FOCUS && focus != null) {
                int bestIndex = 0;
                int bestDistance = focusDistance(focus.widget(), matchingOwners.getFirst());
                for (int i = 1; i < matchingOwners.size(); i++) {
                    int dist = focusDistance(focus.widget(), matchingOwners.get(i));
                    if (dist < bestDistance) {
                        bestDistance = dist;
                        bestIndex = i;
                    }
                }
                matchingBindings.get(bestIndex).action().run();
                return true;
            }
        }

        matchingBindings.getFirst().action().run();
        return true;
    }

    /// Computes ancestor distance from {@code focused} to {@code candidate}, or {@link Integer#MAX_VALUE} if unrelated.
    private static int focusDistance(Widget focused, Widget candidate) {
        int dist = 0;
        for (@Nullable Widget cur = focused; cur != null; cur = cur.parent(), dist++) {
            if (cur == candidate) return dist;
        }
        return Integer.MAX_VALUE;
    }

    /// Reports whether {@code widget} is {@code ancestor} or lies within its subtree.
    private static boolean isDescendantOrSelf(Widget widget, Widget ancestor) {
        for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }
}
