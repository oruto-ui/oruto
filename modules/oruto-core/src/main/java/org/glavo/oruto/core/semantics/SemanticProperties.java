package org.glavo.oruto.core.semantics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable widget-level semantic overrides and action handlers stored lazily in a sparse widget slot.
@NotNullByDefault
public final class SemanticProperties {
    /// Shared empty configuration representing no widget-level overrides.
    public static final SemanticProperties EMPTY = new SemanticProperties(
            null, null, 0, 0, null, SemanticMergePolicy.NONE, false, Map.of(), Set.of(), Map.of());

    /// Immutable registration record for a single custom semantic action.
    @NotNullByDefault
    public record CustomActionEntry(
            SemanticCustomAction descriptor,
            @Nullable BooleanSupplier enabled,
            Runnable handler
    ) {
        /// Validates non-null descriptor and handler.
        public CustomActionEntry {
            Objects.requireNonNull(descriptor, "descriptor");
            Objects.requireNonNull(handler, "handler");
        }

        /// Evaluates whether this custom action is currently enabled.
        public boolean isEnabled() {
            return enabled == null || enabled.getAsBoolean();
        }
    }

    /// Optional explicit role override superseding automatic or subclass role resolution.
    private final @Nullable SemanticRole role;
    /// Optional secondary accessible description or state description.
    private final @Nullable String description;
    /// Additional static semantic flag bits forced on.
    private final int extraFlags;
    /// Static semantic flag bits explicitly cleared.
    private final int clearedFlags;
    /// Optional reactive supplier contributing additional semantic flag bits.
    private final @Nullable IntSupplier flagsSupplier;
    /// Merging or clearing policy applied during semantic tree projection.
    private final SemanticMergePolicy mergePolicy;
    /// Whether this subtree is hidden as decorative in the merged accessibility tree.
    private final boolean invisibleToUser;
    /// Widget-level standard semantic action handlers.
    private final @Unmodifiable Map<SemanticAction, SemanticActionHandler> actions;
    /// Standard semantic actions explicitly suppressed on this widget.
    private final @Unmodifiable Set<SemanticAction> clearedActions;
    /// Ordered custom semantic action registrations keyed by identifier.
    private final @Unmodifiable Map<String, CustomActionEntry> customActions;

    /// Constructs an immutable semantic configuration snapshot.
    private SemanticProperties(
            @Nullable SemanticRole role,
            @Nullable String description,
            int extraFlags,
            int clearedFlags,
            @Nullable IntSupplier flagsSupplier,
            SemanticMergePolicy mergePolicy,
            boolean invisibleToUser,
            @Unmodifiable Map<SemanticAction, SemanticActionHandler> actions,
            @Unmodifiable Set<SemanticAction> clearedActions,
            @Unmodifiable Map<String, CustomActionEntry> customActions
    ) {
        this.role = role;
        this.description = description;
        this.extraFlags = extraFlags;
        this.clearedFlags = clearedFlags;
        this.flagsSupplier = flagsSupplier;
        this.mergePolicy = Objects.requireNonNull(mergePolicy, "mergePolicy");
        this.invisibleToUser = invisibleToUser;
        this.actions = actions;
        this.clearedActions = clearedActions;
        this.customActions = customActions;
    }

    /// Returns the explicit role override, or {@code null}.
    public @Nullable SemanticRole role() { return role; }

    /// Returns the optional secondary accessible description, or {@code null}.
    public @Nullable String description() { return description; }

    /// Returns static semantic flag bits forced on.
    public int extraFlags() { return extraFlags; }

    /// Returns static semantic flag bits explicitly cleared.
    public int clearedFlags() { return clearedFlags; }

    /// Returns the optional dynamic flag supplier, or {@code null}.
    public @Nullable IntSupplier flagsSupplier() { return flagsSupplier; }

    /// Returns the effective merge policy.
    public SemanticMergePolicy mergePolicy() { return mergePolicy; }

    /// Reports whether this subtree is hidden from assistive technologies in the merged tree.
    public boolean invisibleToUser() { return invisibleToUser; }

    /// Returns widget-level standard semantic action handlers.
    public @Unmodifiable Map<SemanticAction, SemanticActionHandler> actions() { return actions; }

    /// Returns standard semantic actions explicitly cleared on this widget.
    public @Unmodifiable Set<SemanticAction> clearedActions() { return clearedActions; }

    /// Returns insertion-ordered custom action entries keyed by action ID.
    public @Unmodifiable Map<String, CustomActionEntry> customActions() { return customActions; }

    /// Reports whether this widget defines any interactive semantic actions or custom actions.
    public boolean hasInteractiveActions() {
        for (SemanticAction action : actions.keySet()) {
            if (isInteractiveAction(action)) return true;
        }
        return !customActions.isEmpty();
    }

    /// Evaluates merged flag overrides over {@code baseFlags}.
    public int applyFlags(int baseFlags) {
        int result = (baseFlags | extraFlags) & ~clearedFlags;
        if (flagsSupplier != null) {
            result |= flagsSupplier.getAsInt();
        }
        return result;
    }

    /// Returns descriptors for all currently enabled custom actions in insertion order.
    public @Unmodifiable List<SemanticCustomAction> enabledCustomActions() {
        if (customActions.isEmpty()) return List.of();
        var list = new ArrayList<SemanticCustomAction>(customActions.size());
        for (CustomActionEntry entry : customActions.values()) {
            if (entry.isEnabled()) {
                list.add(entry.descriptor());
            }
        }
        return list.isEmpty() ? List.of() : List.copyOf(list);
    }

    /// Returns whether {@code action} represents user interaction rather than focus/scroll/virtualization plumbing.
    public static boolean isInteractiveAction(SemanticAction action) {
        return switch (action) {
            case CLICK, LONG_CLICK, SET_TEXT, SET_VALUE, INCREMENT, DECREMENT, CUSTOM -> true;
            case FOCUS, SCROLL_INTO_VIEW, REALIZE_ITEM -> false;
        };
    }

    /// Returns a copy with an explicit role override.
    public SemanticProperties withRole(@Nullable SemanticRole nextRole) {
        return new SemanticProperties(nextRole, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, actions, clearedActions, customActions);
    }

    /// Returns a copy with an explicit description.
    public SemanticProperties withDescription(@Nullable String nextDescription) {
        return new SemanticProperties(role, nextDescription, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, actions, clearedActions, customActions);
    }

    /// Returns a copy with explicit static flag masks to set and clear.
    public SemanticProperties withFlags(int nextExtraFlags, int nextClearedFlags) {
        return new SemanticProperties(role, description, nextExtraFlags, nextClearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, actions, clearedActions, customActions);
    }

    /// Returns a copy with a reactive flag bit supplier.
    public SemanticProperties withFlagsSupplier(@Nullable IntSupplier supplier) {
        return new SemanticProperties(role, description, extraFlags, clearedFlags, supplier,
                mergePolicy, invisibleToUser, actions, clearedActions, customActions);
    }

    /// Returns a copy with an updated merge policy.
    public SemanticProperties withMergePolicy(SemanticMergePolicy nextPolicy) {
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                Objects.requireNonNull(nextPolicy, "mergePolicy"), invisibleToUser, actions, clearedActions, customActions);
    }

    /// Returns a copy toggling visibility in the merged accessibility tree.
    public SemanticProperties withInvisibleToUser(boolean hidden) {
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, hidden, actions, clearedActions, customActions);
    }

    /// Returns a copy registering {@code handler} for {@code action} and removing any matching clear marker.
    public SemanticProperties withAction(SemanticAction action, SemanticActionHandler handler) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(handler, "handler");
        var nextActions = new LinkedHashMap<>(actions);
        nextActions.put(action, handler);
        var nextCleared = clearedActions;
        if (clearedActions.contains(action)) {
            var copy = new LinkedHashSet<>(clearedActions);
            copy.remove(action);
            nextCleared = Collections.unmodifiableSet(copy);
        }
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, Collections.unmodifiableMap(nextActions), nextCleared, customActions);
    }

    /// Returns a copy suppressing {@code action} and removing any widget-level handler for it.
    public SemanticProperties withoutAction(SemanticAction action) {
        Objects.requireNonNull(action, "action");
        var nextActions = actions;
        if (actions.containsKey(action)) {
            var copy = new LinkedHashMap<>(actions);
            copy.remove(action);
            nextActions = Collections.unmodifiableMap(copy);
        }
        var nextCleared = new LinkedHashSet<>(clearedActions);
        nextCleared.add(action);
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, nextActions, Collections.unmodifiableSet(nextCleared), customActions);
    }

    /// Returns a copy registering or replacing a custom semantic action preserving insertion order.
    public SemanticProperties withCustomAction(String id, String label,
                                               @Nullable BooleanSupplier enabled, Runnable handler) {
        var entry = new CustomActionEntry(new SemanticCustomAction(id, label), enabled, handler);
        var nextCustom = new LinkedHashMap<>(customActions);
        nextCustom.put(id, entry);
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, actions, clearedActions, Collections.unmodifiableMap(nextCustom));
    }

    /// Returns a copy removing the custom semantic action with {@code id}, if present.
    public SemanticProperties withoutCustomAction(String id) {
        if (!customActions.containsKey(id)) return this;
        var nextCustom = new LinkedHashMap<>(customActions);
        nextCustom.remove(id);
        return new SemanticProperties(role, description, extraFlags, clearedFlags, flagsSupplier,
                mergePolicy, invisibleToUser, actions, clearedActions, Collections.unmodifiableMap(nextCustom));
    }
}
