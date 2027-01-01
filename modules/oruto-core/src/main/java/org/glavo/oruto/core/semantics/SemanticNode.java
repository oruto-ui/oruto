package org.glavo.oruto.core.semantics;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.control.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// An immutable view of one mounted widget or part. Private content is erased on construction.
@NotNullByDefault
public record SemanticNode(long semanticId, long widgetNodeId, MountId mountId, @Nullable PartId partId,
                           SemanticRole role, String name, @Nullable String testTag, @Nullable String value,
                           Rect bounds, int flags, @Unmodifiable Set<SemanticAction> actions,
                           @Unmodifiable List<Long> childIds, @Nullable Double valueMin,
                           @Nullable Double valueMax, @Nullable Double valueNow,
                           @Nullable String acceleratorKey, @Nullable String description,
                           @Unmodifiable List<SemanticCustomAction> customActions) {
    /// Takes independent snapshots and strips private values before storage.
    public SemanticNode {
        Objects.requireNonNull(mountId);
        Objects.requireNonNull(role);
        Objects.requireNonNull(name);
        Objects.requireNonNull(bounds);
        actions = Set.copyOf(actions);
        childIds = List.copyOf(childIds);
        customActions = List.copyOf(customActions);
        if ((flags & (SemanticFlag.PASSWORD.mask() | SemanticFlag.SENSITIVE.mask())) != 0) {
            value = null;
            valueNow = null;
            description = null;
        }
    }

    /// Backward-compatible constructor omitting secondary description and custom actions.
    public SemanticNode(long semanticId, long widgetNodeId, MountId mountId, @Nullable PartId partId,
                        SemanticRole role, String name, @Nullable String testTag, @Nullable String value,
                        Rect bounds, int flags, @Unmodifiable Set<SemanticAction> actions,
                        @Unmodifiable List<Long> childIds, @Nullable Double valueMin,
                        @Nullable Double valueMax, @Nullable Double valueNow,
                        @Nullable String acceleratorKey) {
        this(semanticId, widgetNodeId, mountId, partId, role, name, testTag, value, bounds, flags,
                actions, childIds, valueMin, valueMax, valueNow, acceleratorKey, null, List.of());
    }

    /// Tests one semantic flag.
    public boolean hasFlag(SemanticFlag flag) {
        return (flags & flag.mask()) != 0;
    }
}
