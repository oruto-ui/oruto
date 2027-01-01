package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionHandler;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticProperties;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Sparse-slot helper storing widget-level semantic overrides, actions, and virtual-slot recycle hooks.
@NotNullByDefault
final class WidgetSemanticsSupport {
    /// Optional widget-level semantic configuration snapshot.
    static final PropertyKey<SemanticProperties> SEMANTICS = new PropertyKey<>();
    /// Optional recycle callbacks invoked when a virtualized viewport rebinds a retained slot.
    static final PropertyKey<List<Runnable>> RECYCLE_HOOKS = new PropertyKey<>();

    /// Static helper holder.
    private WidgetSemanticsSupport() {}

    /// Returns the widget's semantic configuration or {@link SemanticProperties#EMPTY}.
    static SemanticProperties get(Widget widget) {
        @Nullable SemanticProperties props = widget.property(SEMANTICS);
        return props == null ? SemanticProperties.EMPTY : props;
    }

    /// Replaces the widget's semantic configuration snapshot and invalidates semantics.
    private static Widget set(Widget widget, SemanticProperties next) {
        widget.checkMutation();
        @Nullable SemanticProperties prev = widget.property(SEMANTICS);
        if (prev == next) return widget;
        widget.store(SEMANTICS, next == SemanticProperties.EMPTY ? null : next);
        widget.markDirty(DirtyDomain.SEMANTICS);
        return widget;
    }

    /// Overrides the widget's semantic role without requiring subclassing.
    static Widget role(Widget widget, @Nullable SemanticRole role) {
        return set(widget, get(widget).withRole(role));
    }

    /// Sets or clears the secondary accessible description.
    static Widget description(Widget widget, @Nullable String description) {
        return set(widget, get(widget).withDescription(description));
    }

    /// Sets or clears static semantic flag overrides.
    static Widget flagsOverride(Widget widget, int setFlags, int clearFlags) {
        return set(widget, get(widget).withFlags(setFlags, clearFlags));
    }

    /// Sets or clears a reactive supplier contributing semantic flag bits.
    static Widget flagsSupplier(Widget widget, @Nullable IntSupplier supplier) {
        return set(widget, get(widget).withFlagsSupplier(supplier));
    }

    /// Configures how descendants participate in semantic tree merging.
    static Widget mergePolicy(Widget widget, SemanticMergePolicy policy) {
        return set(widget, get(widget).withMergePolicy(policy));
    }

    /// Toggles whether this subtree is hidden from the merged accessibility tree.
    static Widget invisible(Widget widget, boolean hidden) {
        return set(widget, get(widget).withInvisibleToUser(hidden));
    }

    /// Registers or replaces a widget-level standard semantic action handler.
    static Widget onAction(Widget widget, SemanticAction action, SemanticActionHandler handler) {
        return set(widget, get(widget).withAction(action, handler));
    }

    /// Suppresses a standard semantic action on this widget.
    static Widget clearAction(Widget widget, SemanticAction action) {
        return set(widget, get(widget).withoutAction(action));
    }

    /// Registers or replaces a custom semantic action on this widget.
    static Widget customAction(Widget widget, String id, String label,
                               @Nullable BooleanSupplier enabled, Runnable action) {
        return set(widget, get(widget).withCustomAction(id, label, enabled, action));
    }

    /// Removes a previously registered custom semantic action, if present.
    static Widget removeCustomAction(Widget widget, String id) {
        return set(widget, get(widget).withoutCustomAction(id));
    }

    /// Tracks reactive semantic dependencies within {@code scope}, invalidating semantics in the same commit.
    static void watchSemantics(Widget widget, EffectScope scope, Runnable reader) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(reader, "reader");
        scope.effect(() -> {
            reader.run();
            if (widget.isMounted()) {
                widget.host().markDirtyInternal(widget, DirtyDomain.SEMANTICS.mask());
            }
        });
    }

    /// Appends a sparse recycle hook invoked when a virtualized viewport rebinds this node's slot.
    static Widget onSlotRecycle(Widget widget, Runnable resetAction) {
        Objects.requireNonNull(resetAction, "resetAction");
        @Nullable List<Runnable> hooks = widget.property(RECYCLE_HOOKS);
        if (hooks == null) {
            hooks = new ArrayList<>(2);
            widget.store(RECYCLE_HOOKS, hooks);
        }
        hooks.add(resetAction);
        return widget;
    }

    /// Invokes every recycle hook registered on {@code widget}.
    static void invokeSlotRecycleHooks(Widget widget) {
        @Nullable List<Runnable> hooks = widget.property(RECYCLE_HOOKS);
        if (hooks == null) return;
        for (int i = 0; i < hooks.size(); i++) {
            hooks.get(i).run();
        }
    }
}
